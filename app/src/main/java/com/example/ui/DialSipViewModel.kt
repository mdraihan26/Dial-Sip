package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DialSipApp
import android.media.MediaPlayer
import android.net.Uri
import com.example.data.CallerIdAnnouncementMode
import com.example.data.CallingCardVisibility
import com.example.data.ContactCallingCard
import com.example.data.IncomingCallGesture
import com.example.data.TtyMode
import java.io.File
import com.example.data.AppPreferences
import com.example.data.AppUpdateChecker
import com.example.data.AppUpdateState
import com.example.data.UpdateDownloadState
import com.example.data.BillingCdrClient
import com.example.data.BlockedNumberEntity
import com.example.data.CallLogEntity
import com.example.data.LocalContactEntity
import com.example.data.PortalSyncHelper
import com.example.data.SpamReportEntity
import com.example.service.CallNotificationHelper
import com.example.service.SimSlotInfo
import com.example.service.SipForegroundService
import com.example.sip.AudioRoute
import com.example.sip.BalancePhase
import com.example.sip.CallEvent
import com.example.sip.CdrRecord
import com.example.sip.LiveBalanceState
import com.example.sip.NetworkTier
import com.example.sip.SipAccountConfig
import com.example.sip.SipCallSession
import com.example.sip.SipCodec
import com.example.sip.SipDiagnosticEntry
import com.example.sip.SipLogger
import com.example.sip.SipRegistrationState
import com.example.ui.components.CodecMode
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String) {
    RECENTS("Recents"),
    DIALPAD("Dialpad"),
    CONTACTS("Contacts"),
    PROFILE("Profile")
}

sealed class SubScreen {
    data object AppSettings : SubScreen()
    data object SipAccount : SubScreen()
    data object BillingAndCdr : SubScreen()
    data object AudioAndCodecs : SubScreen()
    data object Diagnostics : SubScreen()
    data object BlockedAndSpam : SubScreen()
    data object Statistics : SubScreen()
    data object AppearanceAndSound : SubScreen()
    data object BackgroundAndPermissions : SubScreen()
    data object CallerIdAndSpam : SubScreen()
    data object Accessibility : SubScreen()
    data object CallRecording : SubScreen()
    data object DisplayOptions : SubScreen()
    data object IncomingCallGesture : SubScreen()
    data object ContactRingtones : SubScreen()
    data object CallingCard : SubScreen()
    data object CallerIdAnnouncement : SubScreen()
    data object FlipToSilence : SubScreen()
}

enum class CallHistoryFilter(val label: String) {
    ALL("All"),
    CDR("CDR"),
    SPAM("Spam"),
    RECORDINGS("Recordings"),
    MISSED("Missed"),
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
    REJECTED("Rejected")
}

class DialSipViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DialSipApp

    val registrationState: StateFlow<SipRegistrationState> = app.sipEngine.registrationState
    val activeCall: StateFlow<SipCallSession?> = app.sipEngine.activeCall
    val waitingCall: StateFlow<SipCallSession?> = app.sipEngine.waitingCall
    val networkTier: StateFlow<NetworkTier> = app.sipEngine.networkTier
    val accountConfig: StateFlow<SipAccountConfig> = app.accountConfig
    val availableRoutes: StateFlow<List<AudioRoute>> = app.audioController.availableRoutes
    val isNearEar: StateFlow<Boolean> = app.audioController.isNearEar
    val diagnosticLogs: StateFlow<List<SipDiagnosticEntry>> = SipLogger.entries

    val callHistory: StateFlow<List<CallLogEntity>> = app.repository.callHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val contacts: StateFlow<List<LocalContactEntity>> = app.repository.contacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val blockedNumbers: StateFlow<List<BlockedNumberEntity>> = app.repository.blockedNumbers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val spamReports: StateFlow<List<SpamReportEntity>> = app.repository.spamReports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val preferences: StateFlow<AppPreferences> = app.preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    private val _liveBalance = MutableStateFlow(LiveBalanceState())
    val liveBalance: StateFlow<LiveBalanceState> = _liveBalance.asStateFlow()

    private val _remoteCdrs = MutableStateFlow<List<CdrRecord>>(emptyList())
    private val _cdrLoading = MutableStateFlow(false)
    val cdrLoading: StateFlow<Boolean> = _cdrLoading.asStateFlow()
    private val _cdrError = MutableStateFlow<String?>(null)
    val cdrError: StateFlow<String?> = _cdrError.asStateFlow()

    val recentCdrs: StateFlow<List<CdrRecord>> = combine(
        callHistory,
        _remoteCdrs,
        accountConfig
    ) { localLogs, remote, cfg ->
        val localUser = cfg.username.trim()
        val mappedLocal = localLogs.map { BillingCdrClient.fromLocalCallLog(it, localUser) }
        val seenIds = mappedLocal.map { it.callId }.toSet()
        val dedupedRemote = remote.filter { it.callId !in seenIds }
        (dedupedRemote + mappedLocal).sortedByDescending { it.timestampMs }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTab = MutableStateFlow(AppTab.RECENTS)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _subScreen = MutableStateFlow<SubScreen?>(null)
    val subScreen: StateFlow<SubScreen?> = _subScreen.asStateFlow()

    private val _dialInput = MutableStateFlow("")
    val dialInput: StateFlow<String> = _dialInput.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _historyFilter = MutableStateFlow(CallHistoryFilter.ALL)
    val historyFilter: StateFlow<CallHistoryFilter> = _historyFilter.asStateFlow()

    private val _simSlots = MutableStateFlow<List<SimSlotInfo>>(emptyList())
    val simSlots: StateFlow<List<SimSlotInfo>> = _simSlots.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    private val _updateDownloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val updateDownloadState: StateFlow<UpdateDownloadState> = _updateDownloadState.asStateFlow()

    private val _showAddSipSheet = MutableStateFlow(false)
    val showAddSipSheet: StateFlow<Boolean> = _showAddSipSheet.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _showPortalSyncDialog = MutableStateFlow(false)
    val showPortalSyncDialog: StateFlow<Boolean> = _showPortalSyncDialog.asStateFlow()

    private val _showRechargePortal = MutableStateFlow(false)
    val showRechargePortal: StateFlow<Boolean> = _showRechargePortal.asStateFlow()

    private val _headlessPortalSyncUrl = MutableStateFlow<String?>(null)
    val headlessPortalSyncUrl: StateFlow<String?> = _headlessPortalSyncUrl.asStateFlow()

    private val _playingRecordingPath = MutableStateFlow<String?>(null)
    val playingRecordingPath: StateFlow<String?> = _playingRecordingPath.asStateFlow()
    private var recordingPlayer: MediaPlayer? = null

    private var lastUpdateCheckMs: Long = 0L
    private var lastHeadlessAttemptMs: Long = 0L
    private var headlessCooldownUntilMs: Long = 0L
    private var headlessDisabledDueToCrash: Boolean = false
    private var openDialogIfHeadlessNeedsLogin: Boolean = false

    init {
        migrateLegacyPortalUrlsIfNeeded()
        seedLocalBalanceIfPresent(app.accountConfig.value)
        checkForAppUpdate(silent = true)

        // Immediate & periodic (15s) fast auto-sync loop
        viewModelScope.launch {
            while (true) {
                val cfg = app.accountConfig.value
                if (cfg.isConfigured || cfg.hasBalanceApi || cfg.hasCdrApi) {
                    refreshBalanceAndCdr(silent = true)
                }
                kotlinx.coroutines.delay(15_000L)
            }
        }

        // Auto-sync immediately when SIP transitions to Online
        viewModelScope.launch {
            registrationState
                .map { it.isOnline }
                .distinctUntilChanged()
                .collect { online ->
                    if (online) {
                        refreshBalanceAndCdr(silent = true)
                    }
                }
        }

        viewModelScope.launch {
            app.sipEngine.events.collect { event ->
                when (event) {
                    is CallEvent.ToastMessage -> _snackbarMessage.emit(event.message)
                    is CallEvent.CallEnded -> {
                        event.carrierAnnouncement?.let { ann ->
                            _snackbarMessage.emit("${ann.bnText}\n${ann.enText}")
                        }
                        if (app.accountConfig.value.isConfigured || app.accountConfig.value.hasBalanceApi || app.accountConfig.value.hasCdrApi) {
                            refreshBalanceAndCdr(silent = true)
                        }
                    }
                    is CallEvent.CarrierNotice -> {
                        _snackbarMessage.emit("${event.announcement.bnText}\n${event.announcement.enText}")
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun migrateLegacyPortalUrlsIfNeeded() {
        val current = app.accountConfig.value
        if (!current.isConfigured && !current.hasBalanceApi && !current.hasCdrApi) return
        val normalized = PortalSyncHelper.normalizePortalUrls(current)
        if (normalized != current) {
            app.credentialStore.saveAccount(normalized)
            app.updateAccountConfigInMemory(normalized)
        }
    }

    fun checkForAppUpdate(silent: Boolean = true, minIntervalMs: Long = 0L) {
        val now = System.currentTimeMillis()
        if (silent && _updateState.value is AppUpdateState.UpdateAvailable) return
        if (silent && minIntervalMs > 0L && now - lastUpdateCheckMs < minIntervalMs) return
        if (_updateState.value is AppUpdateState.Checking) return
        lastUpdateCheckMs = now

        viewModelScope.launch {
            if (!silent) _updateState.value = AppUpdateState.Checking
            val result = AppUpdateChecker.checkForUpdate()
            _updateState.value = result
            when (result) {
                is AppUpdateState.UpdateAvailable -> {
                    CallNotificationHelper.showUpdateAvailableNotification(
                        context = app,
                        latestVersion = result.info.latestVersion,
                        downloadUrl = result.info.downloadUrl
                    )
                }
                is AppUpdateState.UpToDate -> {
                    CallNotificationHelper.cancelUpdateNotification(app)
                    _updateDownloadState.value = UpdateDownloadState.Idle
                    if (!silent) _snackbarMessage.emit("Dial Sip is up to date")
                }
                is AppUpdateState.Error -> {
                    if (!silent) _snackbarMessage.emit(result.message)
                }
                else -> Unit
            }
        }
    }

    fun startInAppUpdate() {
        val info = (_updateState.value as? AppUpdateState.UpdateAvailable)?.info ?: return
        if (_updateDownloadState.value is UpdateDownloadState.Downloading) return
        if (!info.downloadUrl.lowercase().endsWith(".apk")) {
            // No direct APK asset attached — fall back to the release page
            _updateDownloadState.value = UpdateDownloadState.Failed("No direct APK found in release.")
            return
        }

        _updateDownloadState.value = UpdateDownloadState.Downloading(0, 0L, -1L)
        viewModelScope.launch {
            val result = AppUpdateChecker.downloadApkToCache(
                context = app,
                downloadUrl = info.downloadUrl,
                onProgress = { pct, read, total ->
                    _updateDownloadState.value = UpdateDownloadState.Downloading(pct, read, total)
                }
            )
            result.onSuccess { file ->
                if (AppUpdateChecker.canInstallPackages(app)) {
                    _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(file)
                    AppUpdateChecker.launchApkInstaller(app, file)
                } else {
                    _updateDownloadState.value = UpdateDownloadState.PermissionNeeded(file)
                    AppUpdateChecker.openInstallPermissionSettings(app)
                }
            }.onFailure { err ->
                _updateDownloadState.value = UpdateDownloadState.Failed(
                    err.message ?: "Download failed. Please retry."
                )
            }
        }
    }

    fun installDownloadedUpdate() {
        val file = when (val st = _updateDownloadState.value) {
            is UpdateDownloadState.ReadyToInstall -> st.apkFile
            is UpdateDownloadState.PermissionNeeded -> st.apkFile
            else -> return
        }
        if (AppUpdateChecker.canInstallPackages(app)) {
            _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(file)
            AppUpdateChecker.launchApkInstaller(app, file)
        } else {
            AppUpdateChecker.openInstallPermissionSettings(app)
        }
    }

    fun resumePendingInstallIfAllowed() {
        val st = _updateDownloadState.value
        if (st is UpdateDownloadState.PermissionNeeded && AppUpdateChecker.canInstallPackages(app)) {
            _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(st.apkFile)
            AppUpdateChecker.launchApkInstaller(app, st.apkFile)
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
        _subScreen.value = null
    }

    fun openSubScreen(screen: SubScreen) {
        _subScreen.value = screen
    }

    fun closeSubScreen() {
        _subScreen.value = null
    }

    fun openDialPad(prefill: String = "") {
        if (prefill.isNotEmpty()) _dialInput.value = prefill
        _selectedTab.value = AppTab.DIALPAD
        _subScreen.value = null
    }

    fun appendDialChar(ch: String) {
        ch.firstOrNull()?.let { app.playDialpadTone(it) }
        _dialInput.value = _dialInput.value + ch
    }

    fun playDialpadTone(digit: Char) = app.playDialpadTone(digit)

    fun backspaceDialChar() {
        if (_dialInput.value.isNotEmpty()) {
            _dialInput.value = _dialInput.value.dropLast(1)
        }
    }

    fun clearDialInput() {
        _dialInput.value = ""
    }

    fun setDialInput(value: String) {
        _dialInput.value = value
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setHistoryFilter(filter: CallHistoryFilter) {
        _historyFilter.value = filter
    }

    fun openAddSipSheet() {
        _showAddSipSheet.value = true
    }

    fun closeAddSipSheet() {
        _showAddSipSheet.value = false
    }

    private fun seedLocalBalanceIfPresent(config: SipAccountConfig) {
        val localBal = config.initialBalanceText.trim()
        val numeric = localBal.replace(",", "").toDoubleOrNull()
        if (localBal.isNotEmpty() && numeric != null && (numeric > 0.0 || !config.hasBalanceApi)) {
            _liveBalance.value = LiveBalanceState(
                phase = BalancePhase.LOADED,
                amountText = localBal,
                currency = config.balanceCurrency.ifBlank { "৳" },
                updatedAtMs = System.currentTimeMillis(),
                sourceNote = "Local account balance"
            )
        }
    }

    fun refreshBalance(silent: Boolean = true) {
        val rawCfg = app.accountConfig.value
        val cfg = PortalSyncHelper.normalizePortalUrls(rawCfg)
        if (!cfg.hasBalanceApi && !cfg.isConfigured) {
            if (cfg.initialBalanceText.isNotBlank()) {
                seedLocalBalanceIfPresent(cfg)
            } else {
                _liveBalance.value = LiveBalanceState(
                    phase = BalancePhase.UNCONFIGURED,
                    sourceNote = "Add your amarip.net account to show live credit"
                )
            }
            return
        }
        viewModelScope.launch {
            _isSyncing.value = true
            if (_liveBalance.value.phase != BalancePhase.LOADED) {
                _liveBalance.value = _liveBalance.value.copy(phase = BalancePhase.LOADING, errorMessage = null)
            }
            val fetched = BillingCdrClient.fetchLiveBalance(cfg)
            if (fetched.phase == BalancePhase.LOADED) {
                _liveBalance.value = fetched
                _isSyncing.value = false
            } else if (fetched.needsPortalAuth) {
                // Always sync silently in background headless WebView using saved credentials — never pop up a login page
                val now = System.currentTimeMillis()
                val portalUrl = PortalSyncHelper.defaultPortalBaseUrl(cfg)
                val hasCredentials = cfg.username.isNotBlank() && cfg.password.isNotEmpty()
                openDialogIfHeadlessNeedsLogin = false
                if (!headlessDisabledDueToCrash && hasCredentials &&
                    _headlessPortalSyncUrl.value == null &&
                    now >= headlessCooldownUntilMs &&
                    (!silent || now - lastHeadlessAttemptMs > 60_000L)
                ) {
                    lastHeadlessAttemptMs = now
                    _headlessPortalSyncUrl.value = portalUrl
                } else {
                    _isSyncing.value = false
                }
                if (_liveBalance.value.phase != BalancePhase.LOADED) {
                    val localBal = cfg.initialBalanceText.trim()
                    val num = localBal.replace(",", "").toDoubleOrNull()
                    if (localBal.isNotEmpty() && num != null && num > 0.0) {
                        _liveBalance.value = LiveBalanceState(
                            phase = BalancePhase.LOADED,
                            amountText = localBal,
                            currency = cfg.balanceCurrency.ifBlank { "৳" },
                            updatedAtMs = System.currentTimeMillis(),
                            sourceNote = "Local balance",
                            needsPortalAuth = true
                        )
                    } else {
                        _liveBalance.value = fetched
                    }
                }
            } else if (cfg.initialBalanceText.isNotBlank()) {
                _isSyncing.value = false
                val localBal = cfg.initialBalanceText.trim()
                val num = localBal.replace(",", "").toDoubleOrNull()
                if (num != null && num > 0.0) {
                    _liveBalance.value = LiveBalanceState(
                        phase = BalancePhase.LOADED,
                        amountText = localBal,
                        currency = cfg.balanceCurrency.ifBlank { "৳" },
                        updatedAtMs = System.currentTimeMillis(),
                        sourceNote = "Local balance"
                    )
                } else {
                    _liveBalance.value = fetched
                }
            } else {
                _isSyncing.value = false
                _liveBalance.value = fetched
            }
        }
    }

    fun refreshCdrs(silent: Boolean = false) {
        val cfg = PortalSyncHelper.normalizePortalUrls(app.accountConfig.value)
        if (!cfg.hasCdrApi && !cfg.isConfigured) {
            _remoteCdrs.value = emptyList()
            _cdrError.value = null
            return
        }
        viewModelScope.launch {
            _cdrLoading.value = true
            _cdrError.value = null
            BillingCdrClient.fetchRemoteCdrs(cfg)
                .onSuccess { list ->
                    if (list.isNotEmpty()) {
                        _remoteCdrs.value = list
                    }
                }
                .onFailure { err ->
                    if (!silent) {
                        _cdrError.value = err.message ?: "Failed to load remote CDR"
                    }
                }
            _cdrLoading.value = false
        }
    }

    fun refreshBalanceAndCdr(silent: Boolean = false) {
        refreshBalance(silent = silent)
        refreshCdrs(silent = silent)
    }

    fun syncBalanceCdrAndSip() {
        refreshBalanceAndCdr(silent = false)
        if (!app.sipEngine.registrationState.value.isOnline) {
            reconnectNow()
        }
    }

    fun onPortalSnapshotSynced(snapshot: PortalSyncHelper.PortalSnapshot, fromDialog: Boolean) {
        if (!fromDialog) {
            _headlessPortalSyncUrl.value = null
        }
        _isSyncing.value = false
        val cfg = PortalSyncHelper.normalizePortalUrls(app.accountConfig.value)
        val portalHost = PortalSyncHelper.portalHostFromConfig(cfg)

        if (snapshot.balanceAmount != null) {
            _liveBalance.value = LiveBalanceState(
                phase = BalancePhase.LOADED,
                amountText = snapshot.balanceAmount,
                currency = snapshot.currency.ifBlank { cfg.balanceCurrency.ifBlank { "৳" } },
                updatedAtMs = System.currentTimeMillis(),
                sourceNote = "Synced from $portalHost",
                needsPortalAuth = false
            )
            // Persist synced balance as fallback so next launch starts warm
            val updatedCfg = cfg.copy(initialBalanceText = snapshot.balanceAmount)
            app.credentialStore.saveAccount(updatedCfg)
            app.updateAccountConfigInMemory(updatedCfg)
        }
        if (snapshot.cdrs.isNotEmpty()) {
            _remoteCdrs.value = snapshot.cdrs
        }
        openDialogIfHeadlessNeedsLogin = false
    }

    fun onHeadlessPortalTimeout() {
        _headlessPortalSyncUrl.value = null
        _isSyncing.value = false
        headlessCooldownUntilMs = System.currentTimeMillis() + 90_000L
        openDialogIfHeadlessNeedsLogin = false
    }

    fun onHeadlessRendererCrash() {
        _headlessPortalSyncUrl.value = null
        _isSyncing.value = false
        headlessDisabledDueToCrash = true
        headlessCooldownUntilMs = Long.MAX_VALUE
        openDialogIfHeadlessNeedsLogin = false
    }

    fun openPortalSyncDialog() {
        refreshBalanceAndCdr(silent = false)
    }

    fun closePortalSyncDialog() {
        _showPortalSyncDialog.value = false
        _isSyncing.value = false
    }

    fun openRechargePortal() {
        _showRechargePortal.value = true
    }

    fun closeRechargePortal() {
        _showRechargePortal.value = false
        refreshBalanceAndCdr(silent = true)
    }

    fun saveBillingApiConfig(
        balanceUrl: String,
        cdrUrl: String,
        rechargeUrl: String,
        currency: String,
        ratePerMin: Double
    ) {
        val updated = app.accountConfig.value.copy(
            balanceApiUrl = balanceUrl.trim(),
            cdrApiUrl = cdrUrl.trim(),
            rechargeUrl = rechargeUrl.trim(),
            balanceCurrency = currency.trim().ifBlank { "৳" },
            ratePerMinute = ratePerMin.takeIf { it > 0.0 } ?: 0.30
        )
        app.credentialStore.saveAccount(updated)
        app.updateAccountConfigInMemory(updated)
        refreshBalanceAndCdr(silent = true)
        viewModelScope.launch {
            _snackbarMessage.emit("Auto-sync API settings saved")
        }
    }

    fun placeCall(destination: String) {
        val result = app.placeCall(destination)
        result.onFailure { err ->
            viewModelScope.launch {
                _snackbarMessage.emit(err.message ?: "Unable to place SIP call")
            }
        }
    }

    fun saveAccountAndRegister(config: SipAccountConfig) {
        _showAddSipSheet.value = false
        val updated = PortalSyncHelper.normalizePortalUrls(config)
        app.saveAccountAndConnect(updated)
        seedLocalBalanceIfPresent(updated)
        refreshBalanceAndCdr(silent = true)
    }

    fun setCodecMode(mode: CodecMode) {
        val codecs = when (mode) {
            CodecMode.AUTO -> listOf(SipCodec.PCMU, SipCodec.PCMA)
            CodecMode.PCMU -> listOf(SipCodec.PCMU, SipCodec.PCMA)
            CodecMode.PCMA -> listOf(SipCodec.PCMA, SipCodec.PCMU)
        }
        val updated = app.accountConfig.value.copy(
            enabledCodecs = codecs,
            autoCodecByNetwork = mode == CodecMode.AUTO
        )
        app.credentialStore.saveAccount(updated)
        app.updateAccountConfigInMemory(updated)
    }

    fun setLowDataMode(enabled: Boolean) {
        val updated = app.accountConfig.value.copy(lowBandwidthMode = enabled)
        app.credentialStore.saveAccount(updated)
        app.updateAccountConfigInMemory(updated)
    }

    fun disconnectAccount() {
        app.sipEngine.unregisterAndDisconnect()
        SipForegroundService.stop(app)
    }

    fun reconnectNow() {
        val cfg = app.accountConfig.value
        if (!cfg.isConfigured) {
            openAddSipSheet()
            return
        }
        app.ensureSipRegisteredIfConfigured(forceReconnect = true)
    }

    fun clearAccount() {
        app.clearAccount()
        _liveBalance.value = LiveBalanceState(phase = BalancePhase.UNCONFIGURED)
        _remoteCdrs.value = emptyList()
        viewModelScope.launch { _snackbarMessage.emit("SIP account cleared") }
    }

    fun pingSipServer() {
        app.sipEngine.sendOptionsPing()
    }

    fun clearDiagnostics() = SipLogger.clear()

    fun deleteCallLog(id: Long) {
        viewModelScope.launch { app.repository.deleteCallLog(id) }
    }

    fun clearAllCallHistory() {
        viewModelScope.launch {
            app.repository.clearCallHistory()
            _snackbarMessage.emit("Call history cleared")
        }
    }

    fun saveContact(name: String, number: String, label: String, photoUri: String?, isFavorite: Boolean) {
        if (name.isBlank() || number.isBlank()) return
        viewModelScope.launch {
            app.repository.addOrUpdateContact(
                LocalContactEntity(
                    name = name.trim(),
                    number = number.trim(),
                    label = label.ifBlank { "SIP" },
                    photoUri = photoUri,
                    isFavorite = isFavorite
                )
            )
            _snackbarMessage.emit("Saved contact $name")
        }
    }

    fun toggleFavorite(id: Long, current: Boolean) {
        viewModelScope.launch { app.repository.toggleFavorite(id, !current) }
    }

    fun deleteContact(id: Long) {
        viewModelScope.launch { app.repository.deleteContact(id) }
    }

    fun syncDeviceContacts(context: Context, silent: Boolean = false) {
        viewModelScope.launch {
            val count = app.repository.syncDeviceContacts(context)
            if (!silent && count > 0) {
                _snackbarMessage.emit("Synced $count device contacts")
            }
        }
    }

    fun blockNumber(number: String, label: String = "") {
        viewModelScope.launch {
            app.repository.blockNumber(number, label, "Blocked")
            _snackbarMessage.emit("Blocked $number")
        }
    }

    fun unblockNumber(number: String) {
        viewModelScope.launch {
            app.repository.unblockNumber(number)
            _snackbarMessage.emit("Unblocked $number")
        }
    }

    fun reportSpam(number: String, category: String) {
        viewModelScope.launch {
            app.repository.reportSpam(number, category)
            _snackbarMessage.emit("Reported $number as $category & blocked")
        }
    }

    fun refreshSimSlots() {
        _simSlots.value = app.networkMonitor.readActiveSims()
    }

    // Call controls
    fun answerCall() = app.sipEngine.answerIncomingCall()
    fun hangupOrReject() = app.sipEngine.hangupOrReject()
    fun toggleMute() = app.sipEngine.toggleMute()
    fun toggleHold() = app.sipEngine.toggleHold()
    fun setAudioRoute(route: AudioRoute) = app.setAudioRoute(route)
    fun sendDtmf(digit: Char) {
        app.playDialpadTone(digit)
        app.sipEngine.sendDtmf(digit)
    }
    fun answerWaitingAndHold() = app.sipEngine.answerWaitingCallAndHoldCurrent()
    fun declineWaiting() = app.sipEngine.declineWaitingCall()

    fun transferCall(target: String) {
        app.sipEngine.transferCall(target).onFailure { err ->
            viewModelScope.launch { _snackbarMessage.emit(err.message ?: "Transfer failed") }
        }
    }

    fun toggleRecording(acceptedConsent: Boolean) {
        if (acceptedConsent) {
            viewModelScope.launch { app.preferencesRepository.setRecordConsentAccepted(true) }
        }
        app.toggleCallRecording()
    }

    fun togglePlaybackRecording(path: String) {
        val current = _playingRecordingPath.value
        stopRecordingPlayback()
        if (current == path) return
        val file = File(path)
        if (!file.exists()) {
            viewModelScope.launch { _snackbarMessage.emit("Recording file not found") }
            return
        }
        runCatching {
            val player = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener {
                    _playingRecordingPath.value = null
                    runCatching { release() }
                    recordingPlayer = null
                }
                start()
            }
            recordingPlayer = player
            _playingRecordingPath.value = path
        }.onFailure {
            viewModelScope.launch { _snackbarMessage.emit("Unable to play recording") }
            stopRecordingPlayback()
        }
    }

    fun stopRecordingPlayback() {
        runCatching {
            recordingPlayer?.stop()
            recordingPlayer?.release()
        }
        recordingPlayer = null
        _playingRecordingPath.value = null
    }

    fun deleteRecordingFile(path: String) {
        if (_playingRecordingPath.value == path) stopRecordingPlayback()
        runCatching { File(path).delete() }
        viewModelScope.launch { _snackbarMessage.emit("Recording deleted") }
    }

    fun copyCallingCardPhoto(uri: Uri, prefix: String = "card", onCopied: (String) -> Unit) {
        viewModelScope.launch {
            val savedUri = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(app.filesDir, "calling_cards").apply { mkdirs() }
                    val outFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching null
                    Uri.fromFile(outFile).toString()
                }.getOrNull()
            }
            if (savedUri != null) {
                onCopied(savedUri)
            } else {
                _snackbarMessage.emit("Could not read selected image")
            }
        }
    }

    // Preferences
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { app.preferencesRepository.setThemeMode(mode) }
    fun setVibrateOnRing(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setVibrateOnRing(enabled) }
    fun setDialpadTonesEnabled(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setDialpadTonesEnabled(enabled) }
    fun setRingtone(uri: String, name: String) = viewModelScope.launch { app.preferencesRepository.setRingtone(uri, name) }
    fun setAutoSpeaker(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setAutoSpeaker(enabled) }
    fun setProximityScreenOff(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setProximityScreenOff(enabled) }
    fun setStartOnBoot(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setStartOnBoot(enabled) }
    fun setSpamWarning(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setSpamWarningEnabled(enabled) }
    fun setFilterSpamCalls(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setFilterSpamCalls(enabled) }
    fun setAutoRecordCalls(enabled: Boolean) = viewModelScope.launch {
        if (enabled) app.preferencesRepository.setRecordConsentAccepted(true)
        app.preferencesRepository.setAutoRecordCalls(enabled)
    }
    fun setPreferredSim(label: String) = viewModelScope.launch { app.preferencesRepository.setPreferredSimLabel(label) }
    fun setIncomingCallGesture(gesture: IncomingCallGesture) = viewModelScope.launch { app.preferencesRepository.setIncomingCallGesture(gesture) }
    fun setFlipToSilence(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setFlipToSilence(enabled) }
    fun setCallerIdAnnouncement(mode: CallerIdAnnouncementMode) = viewModelScope.launch { app.preferencesRepository.setCallerIdAnnouncement(mode) }
    fun setTtyMode(mode: TtyMode) = viewModelScope.launch { app.preferencesRepository.setTtyMode(mode) }
    fun setHearingAidsEnabled(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setHearingAidsEnabled(enabled) }
    fun setRttCallEnabled(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setRttCallEnabled(enabled) }
    fun setNoiseReductionEnabled(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setNoiseReductionEnabled(enabled) }
    fun setDisplayOptions(sortByFirstName: Boolean, firstNameFirst: Boolean) =
        viewModelScope.launch { app.preferencesRepository.setDisplayOptions(sortByFirstName, firstNameFirst) }
    fun setYourCallingCard(name: String, photoUri: String, visibility: CallingCardVisibility) =
        viewModelScope.launch { app.preferencesRepository.setYourCallingCard(name, photoUri, visibility) }
    fun saveContactCallingCard(card: ContactCallingCard) = viewModelScope.launch { app.preferencesRepository.saveContactCallingCard(card) }
    fun removeContactCallingCard(number: String) = viewModelScope.launch { app.preferencesRepository.removeContactCallingCard(number) }
    fun setContactRingtone(number: String, uri: String, name: String) =
        viewModelScope.launch { app.preferencesRepository.setContactRingtone(number, uri, name) }
    fun setCarrierVoiceAlertsEnabled(enabled: Boolean) =
        viewModelScope.launch { app.preferencesRepository.setCarrierVoiceAlertsEnabled(enabled) }
    fun previewCarrierAnnouncement(announcement: com.example.sip.CarrierAnnouncement) =
        app.previewCarrierAnnouncement(announcement)

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.preferencesRepository.setBackgroundServiceEnabled(enabled)
            if (enabled && app.accountConfig.value.isConfigured) {
                SipForegroundService.start(app)
            } else {
                SipForegroundService.stop(app)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopRecordingPlayback()
    }
}
