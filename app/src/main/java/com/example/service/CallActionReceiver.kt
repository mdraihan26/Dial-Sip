package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.CallActivity
import com.example.DialSipApp
import com.example.sip.AudioRoute

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? DialSipApp ?: return
        when (intent.action) {
            ACTION_ANSWER -> {
                app.sipEngine.answerIncomingCall()
                val openCall = Intent(context, CallActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                context.startActivity(openCall)
            }
            ACTION_DECLINE, ACTION_HANGUP -> app.sipEngine.hangupOrReject()
            ACTION_TOGGLE_MUTE -> app.sipEngine.toggleMute()
            ACTION_TOGGLE_SPEAKER -> {
                val current = app.sipEngine.activeCall.value?.audioRoute ?: AudioRoute.EARPIECE
                val next = if (current == AudioRoute.SPEAKER) app.audioController.defaultNonSpeakerRoute() else AudioRoute.SPEAKER
                app.setAudioRoute(next)
            }
            ACTION_CALLBACK -> {
                val number = intent.getStringExtra("number") ?: return
                app.placeCall(number)
                val openCall = Intent(context, CallActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                context.startActivity(openCall)
            }
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.example.dialsip.ACTION_ANSWER"
        const val ACTION_DECLINE = "com.example.dialsip.ACTION_DECLINE"
        const val ACTION_HANGUP = "com.example.dialsip.ACTION_HANGUP"
        const val ACTION_TOGGLE_MUTE = "com.example.dialsip.ACTION_TOGGLE_MUTE"
        const val ACTION_TOGGLE_SPEAKER = "com.example.dialsip.ACTION_TOGGLE_SPEAKER"
        const val ACTION_CALLBACK = "com.example.dialsip.ACTION_CALLBACK"
    }
}
