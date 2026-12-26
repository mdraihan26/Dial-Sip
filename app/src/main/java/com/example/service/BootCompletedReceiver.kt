package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.PreferencesRepository
import com.example.data.SecureCredentialStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return

        val creds = SecureCredentialStore(context).loadAccount()
        if (!creds.isConfigured) return

        val prefs = runCatching {
            runBlocking { PreferencesRepository(context).preferences.first() }
        }.getOrNull()

        if (prefs?.startOnBoot == true && prefs.backgroundServiceEnabled) {
            SipForegroundService.start(context)
        }
    }
}
