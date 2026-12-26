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
        setContent {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = AppPreferences())
            val call by app.sipEngine.activeCall.collectAsStateWithLifecycle()
            val waiting by app.sipEngine.waitingCall.collectAsStateWithLifecycle()
            val tier by app.sipEngine.networkTier.collectAsStateWithLifecycle()
            val routes by app.audioController.availableRoutes.collectAsStateWithLifecycle()
            val nearEar by app.audioController.isNearEar.collectAsStateWithLifecycle()

            LaunchedEffect(call) {
                if (call == null || call?.isLive == false) {
                    finish()
                }
            }

            DialSipTheme(themeMode = prefs.themeMode) {
                call?.let { session ->
                    CallScreen(
                        call = session,
                        waitingCall = waiting,
                        networkTier = tier,
                        availableRoutes = routes,
                        isNearEar = nearEar,
                        recordConsentAccepted = prefs.recordConsentAccepted,
                        onAnswer = { app.sipEngine.answerIncomingCall() },
                        onHangupOrReject = { app.sipEngine.hangupOrReject() },
                        onToggleMute = { app.sipEngine.toggleMute() },
                        onToggleHold = { app.sipEngine.toggleHold() },
                        onSelectAudioRoute = { app.setAudioRoute(it) },
                        onSendDtmf = { app.sipEngine.sendDtmf(it) },
                        onTransfer = { app.sipEngine.transferCall(it) },
                        onToggleRecording = { app.toggleCallRecording() },
                        onAnswerWaiting = { app.sipEngine.answerWaitingCallAndHoldCurrent() },
                        onDeclineWaiting = { app.sipEngine.declineWaitingCall() }
                    )
                }
            }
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
