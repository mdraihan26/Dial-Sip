package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dialSipDataStore by preferencesDataStore(name = "dial_sip_prefs")

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val vibrateOnRing: Boolean = true,
    val customRingtoneUri: String = "",
    val customRingtoneName: String = "System default",
    val autoSpeakerWhenHorizontal: Boolean = false,
    val proximityScreenOff: Boolean = true,
    val startOnBoot: Boolean = true,
    val backgroundServiceEnabled: Boolean = true,
    val spamWarningEnabled: Boolean = true,
    val recordConsentAccepted: Boolean = false,
    val preferredSimLabel: String = "Ask / Default"
)

class PreferencesRepository(private val context: Context) {
    val preferences: Flow<AppPreferences> = context.dialSipDataStore.data.map { p ->
        val modeName = p[KEY_THEME_MODE] ?: ThemeMode.SYSTEM.name
        AppPreferences(
            themeMode = ThemeMode.entries.firstOrNull { it.name == modeName } ?: ThemeMode.SYSTEM,
            vibrateOnRing = p[KEY_VIBRATE] ?: true,
            customRingtoneUri = p[KEY_RINGTONE_URI] ?: "",
            customRingtoneName = p[KEY_RINGTONE_NAME] ?: "System default",
            autoSpeakerWhenHorizontal = p[KEY_AUTO_SPEAKER] ?: false,
            proximityScreenOff = p[KEY_PROXIMITY] ?: true,
            startOnBoot = p[KEY_START_ON_BOOT] ?: true,
            backgroundServiceEnabled = p[KEY_BG_SERVICE] ?: true,
            spamWarningEnabled = p[KEY_SPAM_WARN] ?: true,
            recordConsentAccepted = p[KEY_REC_CONSENT] ?: false,
            preferredSimLabel = p[KEY_PREFERRED_SIM] ?: "Ask / Default"
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dialSipDataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setVibrateOnRing(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_VIBRATE] = enabled }
    }

    suspend fun setRingtone(uri: String, name: String) {
        context.dialSipDataStore.edit {
            it[KEY_RINGTONE_URI] = uri
            it[KEY_RINGTONE_NAME] = name
        }
    }

    suspend fun setAutoSpeaker(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_AUTO_SPEAKER] = enabled }
    }

    suspend fun setProximityScreenOff(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_PROXIMITY] = enabled }
    }

    suspend fun setStartOnBoot(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_START_ON_BOOT] = enabled }
    }

    suspend fun setBackgroundServiceEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_BG_SERVICE] = enabled }
    }

    suspend fun setSpamWarningEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_SPAM_WARN] = enabled }
    }

    suspend fun setRecordConsentAccepted(accepted: Boolean) {
        context.dialSipDataStore.edit { it[KEY_REC_CONSENT] = accepted }
    }

    suspend fun setPreferredSimLabel(label: String) {
        context.dialSipDataStore.edit { it[KEY_PREFERRED_SIM] = label }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_VIBRATE = booleanPreferencesKey("vibrate_on_ring")
        private val KEY_RINGTONE_URI = stringPreferencesKey("ringtone_uri")
        private val KEY_RINGTONE_NAME = stringPreferencesKey("ringtone_name")
        private val KEY_AUTO_SPEAKER = booleanPreferencesKey("auto_speaker")
        private val KEY_PROXIMITY = booleanPreferencesKey("proximity_screen_off")
        private val KEY_START_ON_BOOT = booleanPreferencesKey("start_on_boot")
        private val KEY_BG_SERVICE = booleanPreferencesKey("bg_service_enabled")
        private val KEY_SPAM_WARN = booleanPreferencesKey("spam_warning_enabled")
        private val KEY_REC_CONSENT = booleanPreferencesKey("record_consent_accepted")
        private val KEY_PREFERRED_SIM = stringPreferencesKey("preferred_sim_label")
    }
}
