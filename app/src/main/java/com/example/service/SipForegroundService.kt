package com.example.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.DialSipApp
import com.example.sip.SipLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service keeping SIP registration alive in the background on Android 8–16.
 * Safely handles Android 14+ foregroundServiceType restrictions.
 */
class SipForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var regObserverJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        CallNotificationHelper.createChannels(this)
        val app = application as DialSipApp
        promoteToForeground(CallNotificationHelper.buildServiceStatusNotification(this, app.sipEngine.registrationState.value))
        app.networkMonitor.start()
        app.ensureSipRegisteredIfConfigured()

        regObserverJob = serviceScope.launch {
            app.sipEngine.registrationState.collect { state ->
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(
                    CallNotificationHelper.NOTIF_ID_SERVICE,
                    CallNotificationHelper.buildServiceStatusNotification(this@SipForegroundService, state)
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as DialSipApp
        when (intent?.action) {
            ACTION_STOP -> {
                app.sipEngine.unregisterAndDisconnect()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RECONNECT -> {
                app.ensureSipRegisteredIfConfigured(forceReconnect = true)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        regObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(notification: android.app.Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    CallNotificationHelper.NOTIF_ID_SERVICE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(CallNotificationHelper.NOTIF_ID_SERVICE, notification)
            }
        }.onFailure { err ->
            SipLogger.warn("FGS", "Could not start foreground service: ${err.message}")
        }
    }

    companion object {
        const val ACTION_START = "com.example.dialsip.ACTION_START"
        const val ACTION_STOP = "com.example.dialsip.ACTION_STOP"
        const val ACTION_RECONNECT = "com.example.dialsip.ACTION_RECONNECT"

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, SipForegroundService::class.java).apply { action = ACTION_START }
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                SipLogger.warn("FGS", "startForegroundService skipped: ${err.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, SipForegroundService::class.java).apply { action = ACTION_STOP }
                context.startService(intent)
            }
        }
    }
}
