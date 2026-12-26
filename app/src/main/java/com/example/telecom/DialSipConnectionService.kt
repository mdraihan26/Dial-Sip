package com.example.telecom

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.example.DialSipApp
import com.example.R
import com.example.sip.AudioRoute
import com.example.sip.SipLogger

/**
 * Self-managed Android Telecom ConnectionService for OS-level call audio routing,
 * Bluetooth button actions, and dual-call coexistence with carrier cellular calls.
 */
class DialSipConnectionService : ConnectionService() {
    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val conn = DialSipConnection(applicationContext)
        conn.setRinging()
        request?.address?.let { conn.setAddress(it, TelecomManager.PRESENTATION_ALLOWED) }
        return conn
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val conn = DialSipConnection(applicationContext)
        conn.setDialing()
        request?.address?.let { conn.setAddress(it, TelecomManager.PRESENTATION_ALLOWED) }
        return conn
    }

    companion object {
        private const val ACCOUNT_ID = "dial_sip_amarip_account"

        fun phoneAccountHandle(context: Context): PhoneAccountHandle {
            return PhoneAccountHandle(
                ComponentName(context, DialSipConnectionService::class.java),
                ACCOUNT_ID
            )
        }

        fun registerPhoneAccount(context: Context) {
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
                val handle = phoneAccountHandle(context)
                val builder = PhoneAccount.builder(handle, context.getString(R.string.telecom_account_label))
                    .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.addSupportedUriScheme(PhoneAccount.SCHEME_SIP)
                }
                tm.registerPhoneAccount(builder.build())
                SipLogger.info("TELECOM", "Registered self-managed PhoneAccount")
            }.onFailure { err ->
                SipLogger.warn("TELECOM", "PhoneAccount registration skipped: ${err.message}")
            }
        }
    }
}

private class DialSipConnection(private val appContext: Context) : Connection() {
    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        audioModeIsVoip = true
        connectionCapabilities = CAPABILITY_MUTE or CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD
    }

    private val app: DialSipApp? get() = appContext as? DialSipApp

    override fun onAnswer() {
        app?.sipEngine?.answerIncomingCall()
        setActive()
    }

    override fun onReject() {
        app?.sipEngine?.hangupOrReject()
        setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
        destroy()
    }

    override fun onDisconnect() {
        app?.sipEngine?.hangupOrReject()
        setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
        destroy()
    }

    override fun onHold() {
        app?.sipEngine?.toggleHold()
        setOnHold()
    }

    override fun onUnhold() {
        app?.sipEngine?.toggleHold()
        setActive()
    }

    override fun onPlayDtmfTone(c: Char) {
        app?.sipEngine?.sendDtmf(c)
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(state: android.telecom.CallAudioState?) {
        val route = when (state?.route) {
            android.telecom.CallAudioState.ROUTE_SPEAKER -> AudioRoute.SPEAKER
            android.telecom.CallAudioState.ROUTE_BLUETOOTH -> AudioRoute.BLUETOOTH
            android.telecom.CallAudioState.ROUTE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
            else -> AudioRoute.EARPIECE
        }
        app?.setAudioRoute(route)
    }
}
