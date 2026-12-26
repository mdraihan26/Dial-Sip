package com.example.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.sip.AudioRoute
import com.example.sip.SipLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages real voice-call AudioManager routing (Earpiece, Speaker, Bluetooth),
 * incoming ringtone/vibration playback, and proximity sensor screen-off behavior.
 */
class CallAudioController(private val context: Context) : SensorEventListener {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val proximitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var ringtone: Ringtone? = null
    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var isAutoSpeakerEnabled = false
    private var currentRoute = AudioRoute.EARPIECE

    private val _availableRoutes = MutableStateFlow(listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER))
    val availableRoutes: StateFlow<List<AudioRoute>> = _availableRoutes.asStateFlow()

    private val _isNearEar = MutableStateFlow(false)
    val isNearEar: StateFlow<Boolean> = _isNearEar.asStateFlow()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun startRinging(customUri: String, vibrate: Boolean) {
        stopRinging()
        runCatching {
            val uri = customUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                play()
            }
        }.onFailure { SipLogger.warn("AUDIO", "Ringtone start failed: ${it.message}") }

        if (vibrate) {
            runCatching {
                val pattern = longArrayOf(0, 600, 400, 600, 1000)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            }
        }
    }

    fun stopRinging() {
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
    }

    fun refreshAvailableRoutes() {
        val routes = mutableListOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER)
        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.availableCommunicationDevices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoAvailableOffCall || audioManager.isBluetoothA2dpOn
        }
        if (hasBt) routes.add(AudioRoute.BLUETOOTH)
        _availableRoutes.value = routes
    }

    fun enterInCallMode(
        proximityEnabled: Boolean,
        autoSpeaker: Boolean,
        onAutoRouteChanged: (AudioRoute) -> Unit = {}
    ) {
        stopRinging()
        isAutoSpeakerEnabled = autoSpeaker
        refreshAvailableRoutes()
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        }
        if (proximityEnabled && proximitySensor != null) {
            runCatching {
                sensorManager.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL)
                if (powerManager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                    proximityWakeLock = powerManager.newWakeLock(
                        PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                        "DialSip:Proximity"
                    ).apply { acquire(60 * 60 * 1000L) }
                }
            }
        }
        if (autoSpeaker && accelSensor != null) {
            runCatching {
                sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        setAudioRoute(currentRoute)
        onAutoRouteChanged(currentRoute)
    }

    fun setAudioRoute(route: AudioRoute) {
        currentRoute = route
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val target = when (route) {
                    AudioRoute.SPEAKER -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    AudioRoute.BLUETOOTH -> devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    }
                    AudioRoute.EARPIECE -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                } else if (route == AudioRoute.EARPIECE) {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                when (route) {
                    AudioRoute.SPEAKER -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = true
                    }
                    AudioRoute.BLUETOOTH -> {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                    AudioRoute.EARPIECE -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = false
                    }
                }
            }
        }.onFailure { SipLogger.warn("AUDIO", "Failed setting route $route: ${it.message}") }
    }

    fun exitInCallMode() {
        stopRinging()
        runCatching { sensorManager.unregisterListener(this) }
        _isNearEar.value = false
        runCatching {
            if (proximityWakeLock?.isHeld == true) proximityWakeLock?.release()
        }
        proximityWakeLock = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        }
        currentRoute = AudioRoute.EARPIECE
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> {
                val maxRange = event.sensor.maximumRange
                val near = event.values.firstOrNull()?.let { it < maxRange && it < 5f } ?: false
                _isNearEar.value = near
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (isAutoSpeakerEnabled && currentRoute != AudioRoute.BLUETOOTH) {
                    val z = kotlin.math.abs(event.values.getOrNull(2) ?: 0f)
                    val flat = z > 8.7f
                    if (flat && currentRoute == AudioRoute.EARPIECE && !_isNearEar.value) {
                        setAudioRoute(AudioRoute.SPEAKER)
                    } else if (!flat && _isNearEar.value && currentRoute == AudioRoute.SPEAKER) {
                        setAudioRoute(AudioRoute.EARPIECE)
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
