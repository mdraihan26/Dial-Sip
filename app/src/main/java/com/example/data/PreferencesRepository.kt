package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dialSipDataStore by preferencesDataStore(name = "dial_sip_prefs")

enum class IncomingCallGesture(val label: String) {
    HORIZONTAL_SWIPE("Horizontal swipe"),
    SINGLE_TAP("Single tap")
}

enum class CallerIdAnnouncementMode(val label: String) {
    ALWAYS("Always"),
    HEADSET_ONLY("Only when using a headset"),
    NEVER("Never")
}

enum class TtyMode(val label: String) {
    OFF("TTY Off"),
    FULL("TTY Full"),
    HCO("TTY HCO"),
    VCO("TTY VCO")
}

enum class CallingCardVisibility(val label: String) {
    EVERYONE("Everyone you talk to"),
    CONTACTS_ONLY("Only your contacts"),
    NOBODY("No one")
}

data class ContactCallingCard(
    val number: String,
    val displayName: String,
    val photoUri: String
)

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val vibrateOnRing: Boolean = true,
    val dialpadTonesEnabled: Boolean = true,
    val customRingtoneUri: String = "",
    val customRingtoneName: String = "System default",
    val autoSpeakerWhenHorizontal: Boolean = false,
    val proximityScreenOff: Boolean = true,
    val startOnBoot: Boolean = true,
    val backgroundServiceEnabled: Boolean = true,
    val spamWarningEnabled: Boolean = true,
    val filterSpamCalls: Boolean = false,
    val recordConsentAccepted: Boolean = false,
    val autoRecordCalls: Boolean = false,
    val preferredSimLabel: String = "Ask / Default",
    val incomingCallGesture: IncomingCallGesture = IncomingCallGesture.HORIZONTAL_SWIPE,
    val flipToSilenceEnabled: Boolean = false,
    val callerIdAnnouncement: CallerIdAnnouncementMode = CallerIdAnnouncementMode.NEVER,
    val ttyMode: TtyMode = TtyMode.OFF,
    val hearingAidsEnabled: Boolean = false,
    val rttCallEnabled: Boolean = false,
    val noiseReductionEnabled: Boolean = true,
    val sortByFirstName: Boolean = true,
    val nameFormatFirstNameFirst: Boolean = true,
    val yourCallingCardName: String = "",
    val yourCallingCardPhotoUri: String = "",
    val callingCardVisibility: CallingCardVisibility = CallingCardVisibility.EVERYONE,
    val contactCallingCards: Map<String, ContactCallingCard> = emptyMap(),
    val contactRingtones: Map<String, Pair<String, String>> = emptyMap(),
    val carrierVoiceAlertsEnabled: Boolean = true
)

class PreferencesRepository(private val context: Context) {
    val preferences: Flow<AppPreferences> = context.dialSipDataStore.data.map { p ->
        val modeName = p[KEY_THEME_MODE] ?: ThemeMode.SYSTEM.name
        val gestureName = p[KEY_INCOMING_GESTURE] ?: IncomingCallGesture.HORIZONTAL_SWIPE.name
        val announceName = p[KEY_CALLER_ID_ANNOUNCE] ?: CallerIdAnnouncementMode.NEVER.name
        val ttyName = p[KEY_TTY_MODE] ?: TtyMode.OFF.name
        val visName = p[KEY_CARD_VISIBILITY] ?: CallingCardVisibility.EVERYONE.name

        AppPreferences(
            themeMode = ThemeMode.entries.firstOrNull { it.name == modeName } ?: ThemeMode.SYSTEM,
            vibrateOnRing = p[KEY_VIBRATE] ?: true,
            dialpadTonesEnabled = p[KEY_DIALPAD_TONES] ?: true,
            customRingtoneUri = p[KEY_RINGTONE_URI] ?: "",
            customRingtoneName = p[KEY_RINGTONE_NAME] ?: "System default",
            autoSpeakerWhenHorizontal = p[KEY_AUTO_SPEAKER] ?: false,
            proximityScreenOff = p[KEY_PROXIMITY] ?: true,
            startOnBoot = p[KEY_START_ON_BOOT] ?: true,
            backgroundServiceEnabled = p[KEY_BG_SERVICE] ?: true,
            spamWarningEnabled = p[KEY_SPAM_WARN] ?: true,
            filterSpamCalls = p[KEY_FILTER_SPAM] ?: false,
            recordConsentAccepted = p[KEY_REC_CONSENT] ?: false,
            autoRecordCalls = p[KEY_AUTO_RECORD] ?: false,
            preferredSimLabel = p[KEY_PREFERRED_SIM] ?: "Ask / Default",
            incomingCallGesture = IncomingCallGesture.entries.firstOrNull { it.name == gestureName }
                ?: IncomingCallGesture.HORIZONTAL_SWIPE,
            flipToSilenceEnabled = p[KEY_FLIP_TO_SILENCE] ?: false,
            callerIdAnnouncement = CallerIdAnnouncementMode.entries.firstOrNull { it.name == announceName }
                ?: CallerIdAnnouncementMode.NEVER,
            ttyMode = TtyMode.entries.firstOrNull { it.name == ttyName } ?: TtyMode.OFF,
            hearingAidsEnabled = p[KEY_HEARING_AIDS] ?: false,
            rttCallEnabled = p[KEY_RTT_CALL] ?: false,
            noiseReductionEnabled = p[KEY_NOISE_REDUCTION] ?: true,
            sortByFirstName = p[KEY_SORT_FIRST_NAME] ?: true,
            nameFormatFirstNameFirst = p[KEY_NAME_FORMAT_FIRST] ?: true,
            yourCallingCardName = p[KEY_CARD_NAME] ?: "",
            yourCallingCardPhotoUri = p[KEY_CARD_PHOTO] ?: "",
            callingCardVisibility = CallingCardVisibility.entries.firstOrNull { it.name == visName }
                ?: CallingCardVisibility.EVERYONE,
            contactCallingCards = decodeContactCards(p[KEY_CONTACT_CARDS].orEmpty()),
            contactRingtones = decodeContactRingtones(p[KEY_CONTACT_RINGTONES].orEmpty()),
            carrierVoiceAlertsEnabled = p[KEY_CARRIER_VOICE_ALERTS] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dialSipDataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setVibrateOnRing(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_VIBRATE] = enabled }
    }

    suspend fun setDialpadTonesEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_DIALPAD_TONES] = enabled }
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

    suspend fun setFilterSpamCalls(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_FILTER_SPAM] = enabled }
    }

    suspend fun setRecordConsentAccepted(accepted: Boolean) {
        context.dialSipDataStore.edit { it[KEY_REC_CONSENT] = accepted }
    }

    suspend fun setAutoRecordCalls(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_AUTO_RECORD] = enabled }
    }

    suspend fun setPreferredSimLabel(label: String) {
        context.dialSipDataStore.edit { it[KEY_PREFERRED_SIM] = label }
    }

    suspend fun setIncomingCallGesture(gesture: IncomingCallGesture) {
        context.dialSipDataStore.edit { it[KEY_INCOMING_GESTURE] = gesture.name }
    }

    suspend fun setFlipToSilence(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_FLIP_TO_SILENCE] = enabled }
    }

    suspend fun setCallerIdAnnouncement(mode: CallerIdAnnouncementMode) {
        context.dialSipDataStore.edit { it[KEY_CALLER_ID_ANNOUNCE] = mode.name }
    }

    suspend fun setTtyMode(mode: TtyMode) {
        context.dialSipDataStore.edit { it[KEY_TTY_MODE] = mode.name }
    }

    suspend fun setHearingAidsEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_HEARING_AIDS] = enabled }
    }

    suspend fun setRttCallEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_RTT_CALL] = enabled }
    }

    suspend fun setNoiseReductionEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_NOISE_REDUCTION] = enabled }
    }

    suspend fun setDisplayOptions(sortByFirstName: Boolean, firstNameFirst: Boolean) {
        context.dialSipDataStore.edit {
            it[KEY_SORT_FIRST_NAME] = sortByFirstName
            it[KEY_NAME_FORMAT_FIRST] = firstNameFirst
        }
    }

    suspend fun setYourCallingCard(name: String, photoUri: String, visibility: CallingCardVisibility) {
        context.dialSipDataStore.edit {
            it[KEY_CARD_NAME] = name
            it[KEY_CARD_PHOTO] = photoUri
            it[KEY_CARD_VISIBILITY] = visibility.name
        }
    }

    suspend fun saveContactCallingCard(card: ContactCallingCard) {
        val norm = DialSipRepository.normalizeNumber(card.number)
        if (norm.isEmpty()) return
        context.dialSipDataStore.edit { prefs ->
            val map = decodeContactCards(prefs[KEY_CONTACT_CARDS].orEmpty()).toMutableMap()
            map[norm] = card.copy(number = card.number.trim())
            prefs[KEY_CONTACT_CARDS] = encodeContactCards(map)
        }
    }

    suspend fun removeContactCallingCard(number: String) {
        val norm = DialSipRepository.normalizeNumber(number)
        context.dialSipDataStore.edit { prefs ->
            val map = decodeContactCards(prefs[KEY_CONTACT_CARDS].orEmpty()).toMutableMap()
            map.remove(norm)
            prefs[KEY_CONTACT_CARDS] = encodeContactCards(map)
        }
    }

    suspend fun setContactRingtone(number: String, uri: String, name: String) {
        val norm = DialSipRepository.normalizeNumber(number)
        if (norm.isEmpty()) return
        context.dialSipDataStore.edit { prefs ->
            val map = decodeContactRingtones(prefs[KEY_CONTACT_RINGTONES].orEmpty()).toMutableMap()
            if (uri.isBlank()) map.remove(norm) else map[norm] = uri to name
            prefs[KEY_CONTACT_RINGTONES] = encodeContactRingtones(map)
        }
    }

    suspend fun setCarrierVoiceAlertsEnabled(enabled: Boolean) {
        context.dialSipDataStore.edit { it[KEY_CARRIER_VOICE_ALERTS] = enabled }
    }

    private fun decodeContactCards(raw: String): Map<String, ContactCallingCard> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, ContactCallingCard>()
            obj.keys().forEach { key ->
                val item = obj.optJSONObject(key) ?: return@forEach
                map[key] = ContactCallingCard(
                    number = item.optString("number", key),
                    displayName = item.optString("name", ""),
                    photoUri = item.optString("photo", "")
                )
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun encodeContactCards(map: Map<String, ContactCallingCard>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(
                k,
                JSONObject()
                    .put("number", v.number)
                    .put("name", v.displayName)
                    .put("photo", v.photoUri)
            )
        }
        return obj.toString()
    }

    private fun decodeContactRingtones(raw: String): Map<String, Pair<String, String>> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, Pair<String, String>>()
            obj.keys().forEach { key ->
                val item = obj.optJSONObject(key) ?: return@forEach
                val uri = item.optString("uri", "")
                val name = item.optString("name", "Custom")
                if (uri.isNotBlank()) map[key] = uri to name
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun encodeContactRingtones(map: Map<String, Pair<String, String>>): String {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(k, JSONObject().put("uri", v.first).put("name", v.second))
        }
        return obj.toString()
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_VIBRATE = booleanPreferencesKey("vibrate_on_ring")
        private val KEY_DIALPAD_TONES = booleanPreferencesKey("dialpad_tones_enabled")
        private val KEY_RINGTONE_URI = stringPreferencesKey("ringtone_uri")
        private val KEY_RINGTONE_NAME = stringPreferencesKey("ringtone_name")
        private val KEY_AUTO_SPEAKER = booleanPreferencesKey("auto_speaker")
        private val KEY_PROXIMITY = booleanPreferencesKey("proximity_screen_off")
        private val KEY_START_ON_BOOT = booleanPreferencesKey("start_on_boot")
        private val KEY_BG_SERVICE = booleanPreferencesKey("bg_service_enabled")
        private val KEY_SPAM_WARN = booleanPreferencesKey("spam_warning_enabled")
        private val KEY_FILTER_SPAM = booleanPreferencesKey("filter_spam_calls")
        private val KEY_REC_CONSENT = booleanPreferencesKey("record_consent_accepted")
        private val KEY_AUTO_RECORD = booleanPreferencesKey("auto_record_calls")
        private val KEY_PREFERRED_SIM = stringPreferencesKey("preferred_sim_label")
        private val KEY_INCOMING_GESTURE = stringPreferencesKey("incoming_call_gesture")
        private val KEY_FLIP_TO_SILENCE = booleanPreferencesKey("flip_to_silence")
        private val KEY_CALLER_ID_ANNOUNCE = stringPreferencesKey("caller_id_announce")
        private val KEY_TTY_MODE = stringPreferencesKey("tty_mode")
        private val KEY_HEARING_AIDS = booleanPreferencesKey("hearing_aids")
        private val KEY_RTT_CALL = booleanPreferencesKey("rtt_call")
        private val KEY_NOISE_REDUCTION = booleanPreferencesKey("noise_reduction")
        private val KEY_SORT_FIRST_NAME = booleanPreferencesKey("sort_first_name")
        private val KEY_NAME_FORMAT_FIRST = booleanPreferencesKey("name_format_first")
        private val KEY_CARD_NAME = stringPreferencesKey("your_card_name")
        private val KEY_CARD_PHOTO = stringPreferencesKey("your_card_photo")
        private val KEY_CARD_VISIBILITY = stringPreferencesKey("card_visibility")
        private val KEY_CONTACT_CARDS = stringPreferencesKey("contact_cards")
        private val KEY_CONTACT_RINGTONES = stringPreferencesKey("contact_ringtones")
        private val KEY_CARRIER_VOICE_ALERTS = booleanPreferencesKey("carrier_voice_alerts")
    }
}
