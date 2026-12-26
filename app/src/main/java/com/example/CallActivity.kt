package com.example

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppPreferences
import com.example.ui.screens.CallScreen
import com.example.ui.theme.DialSipTheme

class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockscreenFlags()

        val app = application as DialSipApp
        if (app.sipEngine.activeCall.value?.isLive != true) {
            finish()
            return
        }
        setContent {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = AppPreferences())
            val call by app.sipEngine.activeCall.collectAsStateWithLifecycle()
            val waiting by app.sipEngine.waitingCall.collectAsStateWithLifecycle()
            val tier by app.sipEngine.networkTier.collectAsStateWithLifecycle()
            val routes by app.audioController.availableRoutes.collectAsStateWithLifecycle()
            val nearEar by app.audioController.isNearEar.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                app.sipEngine.events.collect { event ->
                    if (event is com.example.sip.CallEvent.CallEnded &&
                        app.sipEngine.activeCall.value?.isLive != true
                    ) {
                        finish()
                    }
                }
            }

            LaunchedEffect(call?.callId, call?.state) {
                val active = call
                if (active == null || !active.isLive) {
                    finish()
                } else if (active.state == com.example.sip.SipCallState.INCOMING_RINGING) {
                    com.example.service.CallNotificationHelper.suppressIncomingHeadsUpInCallUi(this@CallActivity, active)
                }
            }

            DialSipTheme(themeMode = prefs.themeMode) {
                call?.let { session ->
                    val normNum = com.example.data.DialSipRepository.normalizeNumber(session.remoteNumber)
                    val cardPhoto = prefs.contactCallingCards[normNum]?.photoUri?.takeIf { it.isNotBlank() }
                    CallScreen(
                        call = session,
                        waitingCall = waiting,
                        networkTier = tier,
                        availableRoutes = routes,
                        isNearEar = nearEar,
                        recordConsentAccepted = prefs.recordConsentAccepted,
                        incomingCallGesture = prefs.incomingCallGesture,
                        callingCardPhotoUri = cardPhoto,
                        rttCallEnabled = prefs.rttCallEnabled,
                        ttyMode = prefs.ttyMode,
                        onAnswer = { app.sipEngine.answerIncomingCall() },
                        onHangupOrReject = { app.sipEngine.hangupOrReject() },
                        onToggleMute = { app.sipEngine.toggleMute() },
                        onToggleHold = { app.sipEngine.toggleHold() },
                        onSelectAudioRoute = { app.setAudioRoute(it) },
                        onSendDtmf = { digit ->
                            app.playDialpadTone(digit)
                            app.sipEngine.sendDtmf(digit)
                        },
                        onTransfer = { app.sipEngine.transferCall(it) },
                        onToggleRecording = { app.toggleCallRecording() },
                        onAnswerWaiting = { app.sipEngine.answerWaitingCallAndHoldCurrent() },
                        onDeclineWaiting = { app.sipEngine.declineWaitingCall() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as DialSipApp
        if (app.sipEngine.activeCall.value?.isLive != true) {
            finish()
        }
    }

    private fun configureLockscreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
