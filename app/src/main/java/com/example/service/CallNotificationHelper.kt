package com.example.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.CallActivity
import com.example.MainActivity
import com.example.R
import com.example.sip.RegistrationPhase
import com.example.sip.SipCallSession
import com.example.sip.SipRegistrationState

object CallNotificationHelper {
    const val CHANNEL_SIP_STATUS = "dial_sip_status"
    const val CHANNEL_INCOMING_CALL = "dial_sip_incoming_call_v2"
    const val CHANNEL_ONGOING_CALL = "dial_sip_ongoing_call"
    const val CHANNEL_MISSED_CALL = "dial_sip_missed_call"
    const val CHANNEL_APP_UPDATES = "dial_sip_app_updates"

    const val NOTIF_ID_SERVICE = 1001
    const val NOTIF_ID_CALL = 2001
    const val NOTIF_ID_UPDATE = 4001
    private var missedCallCounter = 3000
    private var lastIncomingNotifiedCallId: String? = null
    private var lastUpdateNotifiedVersion: String? = null

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val status = NotificationChannel(
            CHANNEL_SIP_STATUS,
            context.getString(R.string.channel_sip_status_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_sip_status_desc)
            setShowBadge(false)
        }
        val incoming = NotificationChannel(
            CHANNEL_INCOMING_CALL,
            context.getString(R.string.channel_incoming_call_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_incoming_call_desc)
            setSound(null, null) // Ringtone audio managed by CallAudioController
            enableLights(true)
            enableVibration(true) // Keeps heads-up floating banners enabled on HyperOS / Android 14+
            vibrationPattern = longArrayOf(0L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val ongoing = NotificationChannel(
            CHANNEL_ONGOING_CALL,
            context.getString(R.string.channel_ongoing_call_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_ongoing_call_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val missed = NotificationChannel(
            CHANNEL_MISSED_CALL,
            context.getString(R.string.channel_missed_call_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_missed_call_desc)
        }
        val updates = NotificationChannel(
            CHANNEL_APP_UPDATES,
            context.getString(R.string.channel_app_updates_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_app_updates_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannels(listOf(status, incoming, ongoing, missed, updates))
    }

    fun buildServiceStatusNotification(context: Context, regState: SipRegistrationState): Notification {
        val openApp = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when (regState.phase) {
            RegistrationPhase.REGISTERED -> "Dial Sip • Online"
            RegistrationPhase.CONNECTING -> "Dial Sip • Connecting…"
            RegistrationPhase.AUTH_FAILED -> "Dial Sip • Auth failed"
            RegistrationPhase.ERROR -> "Dial Sip • Connection error"
            RegistrationPhase.OFFLINE -> "Dial Sip • Offline"
            RegistrationPhase.UNCONFIGURED -> "Dial Sip • Setup required"
        }
        return NotificationCompat.Builder(context, CHANNEL_SIP_STATUS)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(title)
            .setContentText(regState.statusMessage)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun isDeviceLockedOrScreenOff(context: Context): Boolean {
        val km = context.getSystemService(KeyguardManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val locked = km?.isKeyguardLocked == true || km?.isDeviceLocked == true
        val screenOff = pm?.isInteractive == false
        return locked || screenOff
    }

    fun showIncomingCallNotification(
        context: Context,
        session: SipCallSession,
        allowFullScreenIntent: Boolean = isDeviceLockedOrScreenOff(context)
    ) {
        if (lastIncomingNotifiedCallId == session.callId) return
        lastIncomingNotifiedCallId = session.callId

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val callIntent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPending = PendingIntent.getActivity(
            context,
            20,
            callIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val answerPending = actionPendingIntent(context, CallActionReceiver.ACTION_ANSWER, 21)
        val declinePending = actionPendingIntent(context, CallActionReceiver.ACTION_DECLINE, 22)

        val rawName = session.remoteDisplayName.ifBlank { session.remoteNumber }.ifBlank { "Incoming SIP Call" }
        val title = if (session.isSpamFlagged) "Suspected spam • $rawName" else rawName
        val subtitle = "Incoming SIP call • ${session.remoteNumber.ifBlank { rawName }}"

        // Build NotificationCompat heads-up fallback (reliable on unlocked screens & all OEMs without CallStyle exceptions)
        val compatHeadsUp = NotificationCompat.Builder(context, CHANNEL_INCOMING_CALL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .apply {
                if (allowFullScreenIntent) {
                    setFullScreenIntent(fullScreenPending, true)
                }
            }
            .setContentIntent(fullScreenPending)
            .setOngoing(true)
            .setAutoCancel(false)
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS or NotificationCompat.DEFAULT_VIBRATE)
            .addAction(R.drawable.ic_stat_call, context.getString(R.string.action_decline), declinePending)
            .addAction(R.drawable.ic_stat_call, context.getString(R.string.action_answer), answerPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && allowFullScreenIntent) {
            val postedCallStyle = runCatching {
                val caller = Person.Builder().setName(title).setImportant(true).build()
                val notification = Notification.Builder(context, CHANNEL_INCOMING_CALL)
                    .setSmallIcon(R.drawable.ic_stat_call)
                    .setContentTitle(title)
                    .setContentText(subtitle)
                    .setFullScreenIntent(fullScreenPending, true)
                    .setContentIntent(fullScreenPending)
                    .setOngoing(true)
                    .setCategory(Notification.CATEGORY_CALL)
                    .addPerson(caller)
                    .setStyle(Notification.CallStyle.forIncomingCall(caller, declinePending, answerPending))
                    .build()
                nm.notify(NOTIF_ID_CALL, notification)
            }.isSuccess
            if (!postedCallStyle) {
                runCatching { nm.notify(NOTIF_ID_CALL, compatHeadsUp) }
            }
        } else {
            // Unlocked state: always post safe non-full-screen heads-up popup banner
            runCatching { nm.notify(NOTIF_ID_CALL, compatHeadsUp) }
        }
    }

    /**
     * Replaces the high-priority heads-up incoming call banner with a quiet low-importance
     * notification once full-screen [CallActivity] is visible on the lock screen.
     */
    fun suppressIncomingHeadsUpInCallUi(context: Context, session: SipCallSession) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val callIntent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            20,
            callIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (session.isSpamFlagged) "Suspected spam • ${session.remoteDisplayName}" else session.remoteDisplayName
        val quiet = NotificationCompat.Builder(context, CHANNEL_ONGOING_CALL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(title)
            .setContentText("Incoming SIP call • ${session.remoteNumber}")
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()
        runCatching { nm.notify(NOTIF_ID_CALL, quiet) }
    }

    fun showOngoingCallNotification(context: Context, session: SipCallSession) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val callIntent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            30,
            callIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hangupPending = actionPendingIntent(context, CallActionReceiver.ACTION_HANGUP, 31)
        val mutePending = actionPendingIntent(context, CallActionReceiver.ACTION_TOGGLE_MUTE, 32)
        val speakerPending = actionPendingIntent(context, CallActionReceiver.ACTION_TOGGLE_SPEAKER, 33)

        val statusText = when {
            session.isOnHold -> "On hold • ${session.activeCodec}"
            session.connectedAtMs != null -> "Ongoing SIP call • ${session.activeCodec}"
            else -> session.statusNote ?: "Dialing…"
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_ONGOING_CALL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(session.remoteDisplayName)
            .setContentText(statusText)
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setSilent(true)
            .setUsesChronometer(session.connectedAtMs != null)
            .setWhen(session.connectedAtMs ?: session.startedAtMs)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .addAction(0, if (session.isMuted) "Unmute" else "Mute", mutePending)
            .addAction(0, "Speaker", speakerPending)
            .addAction(0, context.getString(R.string.action_hangup), hangupPending)
            .build()
        runCatching { nm.notify(NOTIF_ID_CALL, notif) }
    }

    fun cancelCallNotification(context: Context) {
        lastIncomingNotifiedCallId = null
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(NOTIF_ID_CALL)
    }

    fun showMissedCallNotification(context: Context, name: String, number: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openRecents = PendingIntent.getActivity(
            context,
            40,
            Intent(context, MainActivity::class.java).putExtra("open_tab", "recents"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val callbackIntent = Intent(context, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_CALLBACK
            putExtra("number", number)
        }
        val callbackPending = PendingIntent.getBroadcast(
            context,
            41 + (missedCallCounter % 50),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_MISSED_CALL)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle("Missed call")
            .setContentText("$name ($number)")
            .setContentIntent(openRecents)
            .setAutoCancel(true)
            .addAction(0, context.getString(R.string.action_callback), callbackPending)
            .build()
        runCatching { nm.notify(missedCallCounter++, notif) }
    }

    fun showUpdateAvailableNotification(
        context: Context,
        latestVersion: String,
        downloadUrl: String
    ) {
        if (lastUpdateNotifiedVersion == latestVersion) return
        lastUpdateNotifiedVersion = latestVersion

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openApp = PendingIntent.getActivity(
            context,
            50,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val downloadIntent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val updatePending = PendingIntent.getActivity(
            context,
            51,
            downloadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_APP_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle("Update required: Dial Sip v$latestVersion")
            .setContentText("Tap to update to the latest release to continue using Dial Sip.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Dial Sip v$latestVersion is available. Please update now to continue using the app.")
            )
            .setContentIntent(openApp)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .addAction(0, context.getString(R.string.update_action_now), updatePending)
            .build()

        runCatching { nm.notify(NOTIF_ID_UPDATE, notif) }
    }

    fun cancelUpdateNotification(context: Context) {
        lastUpdateNotifiedVersion = null
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(NOTIF_ID_UPDATE)
    }

    private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, CallActionReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
