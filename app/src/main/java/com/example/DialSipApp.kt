package com.example

import android.app.Application
import android.content.Intent
import androidx.room.Room
import com.example.data.AppPreferences
import com.example.data.CallLogEntity
import com.example.data.DialSipDatabase
import com.example.data.DialSipRepository
import com.example.data.PreferencesRepository
import com.example.data.SecureCredentialStore
import com.example.service.CallAudioController
import com.example.service.CallNotificationHelper
import com.example.service.NetworkAndSimMonitor
import com.example.service.SipForegroundService
import com.example.sip.AudioRoute
import com.example.sip.CallEvent
import com.example.sip.SipAccountConfig
import com.example.sip.SipCallState
import com.example.sip.SipEngine
import com.example.sip.SipLogger
import com.example.telecom.DialSipConnectionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class DialSipApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: DialSipDatabase
        private set
    lateinit var repository: DialSipRepository
        private set
    lateinit var credentialStore: SecureCredentialStore
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var audioController: CallAudioController
        private set
    lateinit var networkMonitor: NetworkAndSimMonitor
        private set
    lateinit var sipEngine: SipEngine
        private set

    @Volatile
    private var cachedBlockedNumbers: Set<String> = emptySet()
    @Volatile
    private var cachedSpamNumbers: Set<String> = emptySet()
    @Volatile
    private var cachedContactNames: Map<String, String> = emptyMap()
    @Volatile
    private var cachedPrefs: AppPreferences = AppPreferences()

    private val _accountConfig = MutableStateFlow(SipAccountConfig())
    val accountConfig: StateFlow<SipAccountConfig> = _accountConfig.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        CallNotificationHelper.createChannels(this)
        DialSipConnectionService.registerPhoneAccount(this)

        database = Room.databaseBuilder(
            applicationContext,
            DialSipDatabase::class.java,
            "dial_sip.db"
        ).build()

        repository = DialSipRepository(
            callLogDao = database.callLogDao(),
            contactDao = database.contactDao(),
            blockSpamDao = database.blockSpamDao()
        )
        credentialStore = SecureCredentialStore(this)
        preferencesRepository = PreferencesRepository(this)
        audioController = CallAudioController(this)

        sipEngine = SipEngine(
            isBlockedCheck = { num -> cachedBlockedNumbers.contains(DialSipRepository.normalizeNumber(num)) },
            isSpamCheck = { num ->
                cachedPrefs.spamWarningEnabled && cachedSpamNumbers.contains(DialSipRepository.normalizeNumber(num))
            },
            resolveContactName = { num ->
                val norm = DialSipRepository.normalizeNumber(num)
                cachedPrefs.contactCallingCards[norm]?.displayName?.takeIf { it.isNotBlank() }
                    ?: cachedContactNames[norm]
            },
            isSpamFilterCheck = { cachedPrefs.spamWarningEnabled && cachedPrefs.filterSpamCalls },
            noiseReductionProvider = { cachedPrefs.noiseReductionEnabled }
        )

        networkMonitor = NetworkAndSimMonitor(this) { tier, changed ->
            sipEngine.updateNetworkTier(tier, changed)
        }
        networkMonitor.start()

        val loaded = credentialStore.loadAccount()
        _accountConfig.value = loaded

        observeCaches()
        observeCallEvents()

        if (loaded.isConfigured) {
            ensureSipRegisteredIfConfigured()
        } else {
            SipLogger.info("APP", "Dial Sip initialized — awaiting amarip.net SIP account setup")
        }
    }

    private fun observeCaches() {
        appScope.launch {
            repository.blockedNumbers.collect { list ->
                cachedBlockedNumbers = list.map { DialSipRepository.normalizeNumber(it.number) }.toSet()
                cachedSpamNumbers = list.filter { it.reason.equals("Spam", ignoreCase = true) }
                    .map { DialSipRepository.normalizeNumber(it.number) }.toSet()
            }
        }
        appScope.launch {
            repository.contacts.collect { list ->
                cachedContactNames = list.associate { DialSipRepository.normalizeNumber(it.number) to it.name }
            }
        }
        appScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                cachedPrefs = prefs
                audioController.applyHearingAidCompatibility(prefs.hearingAidsEnabled)
            }
        }
    }

    private fun observeCallEvents() {
        appScope.launch {
            sipEngine.events.collect { event ->
                runCatching {
                    when (event) {
                        is CallEvent.IncomingCall -> {
                            val current = sipEngine.activeCall.value
                            if (current == null ||
                                !current.callId.trim().equals(event.session.callId.trim(), ignoreCase = true) ||
                                !current.isLive
                            ) {
                                return@runCatching
                            }
                            val normNum = DialSipRepository.normalizeNumber(event.session.remoteNumber)
                            val customContactRing = cachedPrefs.contactRingtones[normNum]?.first
                            audioController.startRinging(
                                customUri = customContactRing ?: cachedPrefs.customRingtoneUri,
                                vibrate = cachedPrefs.vibrateOnRing,
                                flipToSilenceEnabled = cachedPrefs.flipToSilenceEnabled,
                                callerAnnouncementName = event.session.remoteDisplayName,
                                announceMode = cachedPrefs.callerIdAnnouncement
                            )
                            val lockedOrScreenOff = CallNotificationHelper.isDeviceLockedOrScreenOff(this@DialSipApp)
                            CallNotificationHelper.showIncomingCallNotification(
                                context = this@DialSipApp,
                                session = event.session,
                                allowFullScreenIntent = lockedOrScreenOff
                            )
                            if (lockedOrScreenOff && sipEngine.activeCall.value?.isLive == true) {
                                launchCallActivity()
                            }
                        }
                        is CallEvent.CallWaiting -> {
                            SipLogger.info("CALL", "Call waiting from ${event.session.remoteNumber}")
                        }
                        is CallEvent.CallStateChanged -> {
                            when (event.session.state) {
                                SipCallState.DIALING, SipCallState.OUTGOING_RINGING -> {
                                    audioController.enterInCallMode(
                                        proximityEnabled = cachedPrefs.proximityScreenOff,
                                        autoSpeaker = cachedPrefs.autoSpeakerWhenHorizontal,
                                        onAutoRouteChanged = { route -> sipEngine.setAudioRoute(route) }
                                    )
                                    CallNotificationHelper.showOngoingCallNotification(this@DialSipApp, event.session)
                                }
                                SipCallState.CONNECTING, SipCallState.ACTIVE -> {
                                    audioController.enterInCallMode(
                                        proximityEnabled = cachedPrefs.proximityScreenOff,
                                        autoSpeaker = cachedPrefs.autoSpeakerWhenHorizontal,
                                        onAutoRouteChanged = { route -> sipEngine.setAudioRoute(route) }
                                    )
                                    CallNotificationHelper.showOngoingCallNotification(this@DialSipApp, event.session)
                                    if (event.session.state == SipCallState.ACTIVE &&
                                        cachedPrefs.autoRecordCalls &&
                                        cachedPrefs.recordConsentAccepted &&
                                        !event.session.isRecording
                                    ) {
                                        toggleCallRecording()
                                    }
                                }
                                SipCallState.ON_HOLD -> {
                                    CallNotificationHelper.showOngoingCallNotification(this@DialSipApp, event.session)
                                }
                                SipCallState.ENDED, SipCallState.IDLE -> {
                                    audioController.exitInCallMode()
                                    CallNotificationHelper.cancelCallNotification(this@DialSipApp)
                                }
                                else -> Unit
                            }
                        }
                        is CallEvent.CallEnded -> {
                            CallNotificationHelper.cancelCallNotification(this@DialSipApp)
                            audioController.exitInCallMode()
                            if (cachedPrefs.carrierVoiceAlertsEnabled && event.carrierAnnouncement != null) {
                                audioController.speakCarrierAnnouncement(event.carrierAnnouncement)
                            }
                            repository.logCall(
                                CallLogEntity(
                                    callId = event.session.callId,
                                    number = event.session.remoteNumber,
                                    displayName = event.session.remoteDisplayName,
                                    direction = event.outcome,
                                    timestampMs = event.session.startedAtMs,
                                    durationSec = event.durationSec,
                                    codec = event.session.activeCodec,
                                    isSpam = event.session.isSpamFlagged,
                                    endReason = event.reason,
                                    recordingPath = event.session.recordingPath
                                )
                            )
                            if (event.outcome == "MISSED") {
                                CallNotificationHelper.showMissedCallNotification(
                                    context = this@DialSipApp,
                                    name = event.session.remoteDisplayName,
                                    number = event.session.remoteNumber
                                )
                            }
                        }
                        is CallEvent.CarrierNotice -> {
                            if (cachedPrefs.carrierVoiceAlertsEnabled) {
                                audioController.speakCarrierAnnouncement(event.announcement)
                            }
                        }
                        is CallEvent.ToastMessage -> {
                            SipLogger.info("EVENT", event.message)
                        }
                    }
                }.onFailure { err ->
                    SipLogger.error("APP", "Call event handler failed: ${err.message}")
                }
            }
        }
    }

    fun saveAccountAndConnect(config: SipAccountConfig) {
        credentialStore.saveAccount(config)
        _accountConfig.value = config
        if (config.isConfigured) {
            if (cachedPrefs.backgroundServiceEnabled) {
                SipForegroundService.start(this)
            }
            sipEngine.applyAccountAndRegister(config, forceReconnect = true)
        } else {
            sipEngine.applyAccountAndRegister(config, forceReconnect = true)
        }
    }

    fun updateAccountConfigInMemory(config: SipAccountConfig) {
        _accountConfig.value = config
    }

    fun clearAccount() {
        credentialStore.clearAccount()
        val empty = SipAccountConfig()
        _accountConfig.value = empty
        SipForegroundService.stop(this)
        sipEngine.unregisterAndDisconnect()
    }

    fun ensureSipRegisteredIfConfigured(forceReconnect: Boolean = false) {
        val cfg = _accountConfig.value
        if (cfg.isConfigured) {
            sipEngine.applyAccountAndRegister(cfg, forceReconnect = forceReconnect)
        }
    }

    fun placeCall(destination: String): Result<Unit> {
        val result = sipEngine.placeCall(destination)
        if (result.isSuccess) {
            launchCallActivity()
        }
        return result
    }

    fun setAudioRoute(route: AudioRoute) {
        audioController.setAudioRoute(route)
        sipEngine.setAudioRoute(route)
    }

    fun playDialpadTone(digit: Char) {
        audioController.playDialpadTone(digit, cachedPrefs.dialpadTonesEnabled)
    }

    fun previewCarrierAnnouncement(announcement: com.example.sip.CarrierAnnouncement) {
        audioController.speakCarrierAnnouncement(announcement)
    }

    fun toggleCallRecording() {
        val call = sipEngine.activeCall.value ?: return
        val dir = File(filesDir, "recordings")
        val file = File(dir, "dialsip_${call.remoteNumber.replace(Regex("[^0-9a-zA-Z]"), "_")}_${System.currentTimeMillis()}.wav")
        sipEngine.toggleRecording(file)
    }

    private fun launchCallActivity() {
        runCatching {
            val intent = Intent(this, CallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(intent)
        }
    }
}
