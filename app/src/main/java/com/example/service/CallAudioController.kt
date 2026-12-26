package com.example.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.data.CallerIdAnnouncementMode
import com.example.sip.AudioRoute
import com.example.sip.CarrierAnnouncement
import com.example.sip.SipLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Manages voice-call AudioManager routing (Earpiece, Speaker, Bluetooth),
 * Hearing Aid Compatibility (HAC), dialpad DTMF keytones, incoming ringtone/vibration,
 * Flip-to-Silence sensor silencing, TTS Caller ID announcement, and proximity sensor.
 */
class CallAudioController(private val context: Context) : SensorEventListener {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val proximitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var ringtone: Ringtone? = null
    private var toneGenerator: ToneGenerator? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingAnnouncement: String? = null
    private var pendingCarrierAnnouncement: CarrierAnnouncement? = null
    private var activeCarrierEnglishText: String? = null
    private var proximityWakeLock: PowerManager.WakeLock? = null

    private val ringLock = Any()
    @Volatile
    private var ringGeneration = 0L
    private var isAutoSpeakerEnabled = false
    @Volatile
    private var isRingingActive = false
    private var flipToSilenceArmed = false
    private var seenNonFaceDownReading = false
    private var inCallActive = false
    private var deviceCallbackRegistered = false
    private var onRouteAutoChanged: ((AudioRoute) -> Unit)? = null
    private var currentRoute = AudioRoute.EARPIECE

    private val _availableRoutes = MutableStateFlow(listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER))
    val availableRoutes: StateFlow<List<AudioRoute>> = _availableRoutes.asStateFlow()

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshAvailableRoutes()
            if (!inCallActive) return
            val hasAddedBt = addedDevices.any { isBluetoothCallDevice(it.type) }
            val hasAddedWired = addedDevices.any { isWiredHeadsetDevice(it.type) }
            when {
                hasAddedBt -> {
                    setAudioRoute(AudioRoute.BLUETOOTH)
                    onRouteAutoChanged?.invoke(AudioRoute.BLUETOOTH)
                }
                hasAddedWired && !hasConnectedBluetoothHeadset() -> {
                    setAudioRoute(AudioRoute.WIRED_HEADSET)
                    onRouteAutoChanged?.invoke(AudioRoute.WIRED_HEADSET)
                }
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshAvailableRoutes()
            if (!inCallActive) return
            val removedBt = removedDevices.any { isBluetoothCallDevice(it.type) }
            val removedWired = removedDevices.any { isWiredHeadsetDevice(it.type) }
            if ((removedBt && currentRoute == AudioRoute.BLUETOOTH) ||
                (removedWired && currentRoute == AudioRoute.WIRED_HEADSET)
            ) {
                val fallback = defaultNonSpeakerRoute()
                setAudioRoute(fallback)
                onRouteAutoChanged?.invoke(fallback)
            }
        }
    }

    private val _isNearEar = MutableStateFlow(false)
    val isNearEar: StateFlow<Boolean> = _isNearEar.asStateFlow()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun playDialpadTone(digit: Char, enabled: Boolean) {
        if (!enabled) return
        if (audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val toneType = when (digit) {
            '0' -> ToneGenerator.TONE_DTMF_0
            '1' -> ToneGenerator.TONE_DTMF_1
            '2' -> ToneGenerator.TONE_DTMF_2
            '3' -> ToneGenerator.TONE_DTMF_3
            '4' -> ToneGenerator.TONE_DTMF_4
            '5' -> ToneGenerator.TONE_DTMF_5
            '6' -> ToneGenerator.TONE_DTMF_6
            '7' -> ToneGenerator.TONE_DTMF_7
            '8' -> ToneGenerator.TONE_DTMF_8
            '9' -> ToneGenerator.TONE_DTMF_9
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            'A', 'a' -> ToneGenerator.TONE_DTMF_A
            'B', 'b' -> ToneGenerator.TONE_DTMF_B
            'C', 'c' -> ToneGenerator.TONE_DTMF_C
            'D', 'd' -> ToneGenerator.TONE_DTMF_D
            else -> return
        }
        runCatching {
            val gen = toneGenerator ?: ToneGenerator(AudioManager.STREAM_DTMF, 72).also { toneGenerator = it }
            gen.startTone(toneType, 95)
        }.onFailure {
            runCatching { toneGenerator?.release() }
            toneGenerator = null
        }
    }

    fun applyHearingAidCompatibility(enabled: Boolean) {
        runCatching {
            audioManager.setParameters(if (enabled) "HACSetting=ON" else "HACSetting=OFF")
        }
    }

    fun isHeadsetConnected(): Boolean {
        return runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        }.getOrDefault(false)
    }

    fun startRinging(
        customUri: String,
        vibrate: Boolean,
        flipToSilenceEnabled: Boolean = false,
        callerAnnouncementName: String = "",
        announceMode: CallerIdAnnouncementMode = CallerIdAnnouncementMode.NEVER
    ) {
        val gen: Long
        synchronized(ringLock) {
            stopRingingLocked()
            gen = ++ringGeneration
            isRingingActive = true
            flipToSilenceArmed = flipToSilenceEnabled && accelSensor != null
            seenNonFaceDownReading = false

            runCatching {
                val uri = customUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                val loaded = RingtoneManager.getRingtone(context, uri)
                if (ringGeneration != gen || !isRingingActive) {
                    runCatching { loaded?.stop() }
                    return
                }
                ringtone = loaded?.apply {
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

            if (ringGeneration != gen || !isRingingActive) return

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

            if (flipToSilenceArmed && accelSensor != null) {
                runCatching {
                    sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI)
                }
            }
        }

        val shouldAnnounce = when (announceMode) {
            CallerIdAnnouncementMode.ALWAYS -> true
            CallerIdAnnouncementMode.HEADSET_ONLY -> isHeadsetConnected()
            CallerIdAnnouncementMode.NEVER -> false
        }
        if (shouldAnnounce && callerAnnouncementName.isNotBlank() && ringGeneration == gen && isRingingActive) {
            speakCallerAnnouncement("Incoming call from $callerAnnouncementName")
        }
    }

    private fun ensureTtsInitialized(onReady: () -> Unit) {
        if (tts != null) {
            if (ttsReady) onReady()
            return
        }
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == UTTERANCE_CARRIER_BN) {
                                val en = activeCarrierEnglishText
                                activeCarrierEnglishText = null
                                if (!en.isNullOrBlank()) {
                                    speakEnglishFollowUp(en)
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId == UTTERANCE_CARRIER_BN) {
                                val en = activeCarrierEnglishText
                                activeCarrierEnglishText = null
                                if (!en.isNullOrBlank()) {
                                    speakEnglishFollowUp(en)
                                }
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId == UTTERANCE_CARRIER_BN) {
                                val en = activeCarrierEnglishText
                                activeCarrierEnglishText = null
                                if (!en.isNullOrBlank()) {
                                    speakEnglishFollowUp(en)
                                }
                            }
                        }
                    })
                    onReady()
                }
            }
        }
    }

    private fun speakCallerAnnouncement(phrase: String) {
        pendingAnnouncement = phrase
        ensureTtsInitialized {
            val pending = pendingAnnouncement
            pendingAnnouncement = null
            if (isRingingActive && !pending.isNullOrBlank()) {
                runCatching {
                    tts?.language = Locale.getDefault()
                    tts?.speak(pending, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_CALLER_ID)
                }
            }
        }
        if (ttsReady && isRingingActive) {
            pendingAnnouncement = null
            runCatching {
                tts?.language = Locale.getDefault()
                tts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_CALLER_ID)
            }
        }
    }

    fun speakCarrierAnnouncement(announcement: CarrierAnnouncement) {
        stopCarrierAnnouncement()
        pendingCarrierAnnouncement = announcement
        ensureTtsInitialized {
            val queued = pendingCarrierAnnouncement
            pendingCarrierAnnouncement = null
            if (queued != null) {
                startCarrierSpeechSequence(queued)
            }
        }
        if (ttsReady) {
            pendingCarrierAnnouncement = null
            startCarrierSpeechSequence(announcement)
        }
    }

    private fun startCarrierSpeechSequence(announcement: CarrierAnnouncement) {
        val engine = tts ?: return
        runCatching {
            val bnLocale = selectBestLocale(
                engine,
                Locale("bn", "BD"),
                Locale("bn", "IN"),
                Locale("bn"),
                Locale.getDefault()
            )
            engine.language = bnLocale
            engine.setSpeechRate(0.95f)
            activeCarrierEnglishText = announcement.enText
            val code = engine.speak(announcement.bnText, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_CARRIER_BN)
            if (code != TextToSpeech.SUCCESS) {
                activeCarrierEnglishText = null
                speakEnglishFollowUp(announcement.enText)
            }
        }.onFailure {
            activeCarrierEnglishText = null
        }
    }

    private fun speakEnglishFollowUp(enText: String) {
        val engine = tts ?: return
        runCatching {
            val enLocale = selectBestLocale(engine, Locale.US, Locale.UK, Locale.ENGLISH, Locale.getDefault())
            engine.language = enLocale
            engine.setSpeechRate(0.96f)
            engine.playSilentUtterance(180L, TextToSpeech.QUEUE_ADD, UTTERANCE_CARRIER_PAUSE)
            engine.speak(enText, TextToSpeech.QUEUE_ADD, null, UTTERANCE_CARRIER_EN)
        }
    }

    private fun selectBestLocale(engine: TextToSpeech, vararg candidates: Locale): Locale {
        for (loc in candidates) {
            val avail = runCatching { engine.isLanguageAvailable(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (avail >= TextToSpeech.LANG_AVAILABLE) {
                return loc
            }
        }
        return Locale.getDefault()
    }

    fun stopCarrierAnnouncement() {
        pendingCarrierAnnouncement = null
        activeCarrierEnglishText = null
        runCatching { tts?.stop() }
    }

    fun stopRinging() {
        synchronized(ringLock) {
            stopRingingLocked()
        }
    }

    private fun stopRingingLocked() {
        ringGeneration++
        isRingingActive = false
        flipToSilenceArmed = false
        seenNonFaceDownReading = false
        pendingAnnouncement = null
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        runCatching { tts?.stop() }
        if (!isAutoSpeakerEnabled) {
            runCatching { accelSensor?.let { sensorManager.unregisterListener(this, it) } }
        }
    }

    private fun isBluetoothCallDevice(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            type == AudioDeviceInfo.TYPE_HEARING_AID
    }

    private fun isWiredHeadsetDevice(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET
    }

    fun hasConnectedBluetoothHeadset(): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.availableCommunicationDevices.any { isBluetoothCallDevice(it.type) }
            } else {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                    isBluetoothCallDevice(it.type) || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                }
            }
        }.getOrDefault(false)
    }

    fun hasConnectedWiredHeadset(): Boolean {
        return runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isWiredHeadsetDevice(it.type) }
        }.getOrDefault(false)
    }

    fun defaultNonSpeakerRoute(): AudioRoute {
        return when {
            hasConnectedBluetoothHeadset() -> AudioRoute.BLUETOOTH
            hasConnectedWiredHeadset() -> AudioRoute.WIRED_HEADSET
            else -> AudioRoute.EARPIECE
        }
    }

    fun refreshAvailableRoutes() {
        val routes = mutableListOf(
            if (hasConnectedWiredHeadset()) AudioRoute.WIRED_HEADSET else AudioRoute.EARPIECE,
            AudioRoute.SPEAKER
        )
        if (hasConnectedBluetoothHeadset()) {
            routes.add(AudioRoute.BLUETOOTH)
        }
        _availableRoutes.value = routes
    }

    fun enterInCallMode(
        proximityEnabled: Boolean,
        autoSpeaker: Boolean,
        onAutoRouteChanged: (AudioRoute) -> Unit = {}
    ) {
        stopCarrierAnnouncement()
        stopRinging()
        val wasAlreadyInCall = inCallActive
        inCallActive = true
        onRouteAutoChanged = onAutoRouteChanged
        isAutoSpeakerEnabled = autoSpeaker
        if (!deviceCallbackRegistered) {
            runCatching {
                audioManager.registerAudioDeviceCallback(audioDeviceCallback, Handler(Looper.getMainLooper()))
                deviceCallbackRegistered = true
            }
        }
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
        if (!wasAlreadyInCall) {
            currentRoute = defaultNonSpeakerRoute()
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
                    AudioRoute.BLUETOOTH -> devices.firstOrNull { isBluetoothCallDevice(it.type) }
                    AudioRoute.WIRED_HEADSET -> devices.firstOrNull { isWiredHeadsetDevice(it.type) }
                    AudioRoute.EARPIECE -> devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                } else if (route == AudioRoute.EARPIECE || route == AudioRoute.WIRED_HEADSET) {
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
                    AudioRoute.WIRED_HEADSET, AudioRoute.EARPIECE -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = false
                    }
                }
            }
        }.onFailure { SipLogger.warn("AUDIO", "Failed setting route $route: ${it.message}") }
    }

    fun exitInCallMode() {
        inCallActive = false
        onRouteAutoChanged = null
        if (deviceCallbackRegistered) {
            runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
            deviceCallbackRegistered = false
        }
        isAutoSpeakerEnabled = false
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
                val rawZ = event.values.getOrNull(2) ?: 0f
                if (isRingingActive && flipToSilenceArmed) {
                    if (rawZ > -4.0f) {
                        seenNonFaceDownReading = true
                    } else if (seenNonFaceDownReading && rawZ < -8.2f) {
                        SipLogger.info("AUDIO", "Flip-to-silence triggered (z=$rawZ)")
                        stopRinging()
                        return
                    }
                }
                if (isAutoSpeakerEnabled &&
                    currentRoute != AudioRoute.BLUETOOTH &&
                    currentRoute != AudioRoute.WIRED_HEADSET &&
                    !hasConnectedBluetoothHeadset() &&
                    !hasConnectedWiredHeadset()
                ) {
                    val z = kotlin.math.abs(rawZ)
                    val flat = z > 8.7f
                    if (flat && currentRoute == AudioRoute.EARPIECE && !_isNearEar.value) {
                        setAudioRoute(AudioRoute.SPEAKER)
                        onRouteAutoChanged?.invoke(AudioRoute.SPEAKER)
                    } else if (!flat && _isNearEar.value && currentRoute == AudioRoute.SPEAKER) {
                        setAudioRoute(AudioRoute.EARPIECE)
                        onRouteAutoChanged?.invoke(AudioRoute.EARPIECE)
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val UTTERANCE_CALLER_ID = "caller_id_announce"
        private const val UTTERANCE_CARRIER_BN = "carrier_bn"
        private const val UTTERANCE_CARRIER_PAUSE = "carrier_pause"
        private const val UTTERANCE_CARRIER_EN = "carrier_en"
    }
}
