package com.example

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppUpdateState
import com.example.sip.RegistrationPhase
import com.example.ui.AppTab
import com.example.ui.DialSipViewModel
import com.example.ui.SubScreen
import com.example.ui.components.AddSipAccountSheet
import com.example.ui.components.DialSipLogo
import com.example.ui.components.ForceUpdateDialog
import com.example.ui.components.HeadlessPortalSyncHost
import com.example.ui.components.PortalWebSyncDialog
import com.example.ui.components.SipStatusPill
import com.example.ui.screens.AccessibilityScreen
import com.example.ui.screens.AppearanceAndSoundScreen
import com.example.ui.screens.AudioAndCodecsScreen
import com.example.ui.screens.BackgroundAndPermissionsScreen
import com.example.ui.screens.BillingCdrScreen
import com.example.ui.screens.BlockedSpamScreen
import com.example.ui.screens.CallRecordingScreen
import com.example.ui.screens.CallStatisticsScreen
import com.example.ui.screens.CallerIdAndSpamScreen
import com.example.ui.screens.CallerIdAnnouncementScreen
import com.example.ui.screens.CallingCardScreen
import com.example.ui.screens.ContactRingtonesScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.DialPadTabScreen
import com.example.ui.screens.DisplayOptionsScreen
import com.example.ui.screens.FlipToSilenceScreen
import com.example.ui.screens.IncomingCallGestureScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.RecentsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SipAccountScreen
import com.example.ui.theme.CallGreen
import com.example.ui.theme.CallRed
import com.example.ui.theme.DialSipTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: DialSipViewModel by viewModels()

    private var runtimePromptCompletedThisSession = false
    private var promptedBatteryThisSession = false
    private var promptedFullScreenThisSession = false

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        runtimePromptCompletedThisSession = true
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            viewModel.syncDeviceContacts(this, silent = true)
        }
        promptSpecialPermissionsIfNeeded()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        val perms = mutableListOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(android.Manifest.permission.BLUETOOTH_CONNECT)
        }
        val missing = perms.any {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            viewModel.syncDeviceContacts(this, silent = true)
        }
        if (missing) {
            runtimePermissionsLauncher.launch(perms.toTypedArray())
        } else {
            runtimePromptCompletedThisSession = true
        }

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            DialSipTheme(themeMode = prefs.themeMode) {
                DialSipRoot(
                    viewModel = viewModel,
                    onOpenActiveCall = {
                        startActivity(Intent(this, CallActivity::class.java))
                    },
                    onOpenUpdateUrl = { url ->
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    },
                    onQuitApp = {
                        finishAffinity()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (runtimePromptCompletedThisSession) {
            promptSpecialPermissionsIfNeeded()
        }
        viewModel.resumePendingInstallIfAllowed()
        viewModel.checkForAppUpdate(silent = true, minIntervalMs = 0L)
        viewModel.refreshBalanceAndCdr(silent = true)
    }

    private fun promptSpecialPermissionsIfNeeded() {
        val powerManager = getSystemService(PowerManager::class.java)
        val ignoringBattery = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
        if (!ignoringBattery && !promptedBatteryThisSession) {
            promptedBatteryThisSession = true
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val notificationManager = getSystemService(NotificationManager::class.java)
            val canFullScreen = notificationManager?.canUseFullScreenIntent() == true
            if (!canFullScreen && !promptedFullScreenThisSession) {
                promptedFullScreenThisSession = true
                runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getStringExtra("open_tab") == "recents") {
            viewModel.selectTab(AppTab.RECENTS)
        }
        val sipUri = intent.data?.takeIf { it.scheme == "sip" }?.schemeSpecificPart
        if (!sipUri.isNullOrBlank()) {
            viewModel.openDialPad(sipUri)
        }
    }
}

@Composable
private fun DialSipRoot(
    viewModel: DialSipViewModel,
    onOpenActiveCall: () -> Unit,
    onOpenUpdateUrl: (String) -> Unit,
    onQuitApp: () -> Unit
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val subScreen by viewModel.subScreen.collectAsStateWithLifecycle()
    val regState by viewModel.registrationState.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val networkTier by viewModel.networkTier.collectAsStateWithLifecycle()
    val accountConfig by viewModel.accountConfig.collectAsStateWithLifecycle()
    val callHistory by viewModel.callHistory.collectAsStateWithLifecycle()
    val recentCdrs by viewModel.recentCdrs.collectAsStateWithLifecycle()
    val liveBalance by viewModel.liveBalance.collectAsStateWithLifecycle()
    val cdrLoading by viewModel.cdrLoading.collectAsStateWithLifecycle()
    val cdrError by viewModel.cdrError.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val blocked by viewModel.blockedNumbers.collectAsStateWithLifecycle()
    val spamReports by viewModel.spamReports.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val simSlots by viewModel.simSlots.collectAsStateWithLifecycle()
    val logs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val dialInput by viewModel.dialInput.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateDownloadState by viewModel.updateDownloadState.collectAsStateWithLifecycle()
    val showAddSipSheet by viewModel.showAddSipSheet.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val showPortalSyncDialog by viewModel.showPortalSyncDialog.collectAsStateWithLifecycle()
    val showRechargePortal by viewModel.showRechargePortal.collectAsStateWithLifecycle()
    val headlessPortalSyncUrl by viewModel.headlessPortalSyncUrl.collectAsStateWithLifecycle()
    val playingRecordingPath by viewModel.playingRecordingPath.collectAsStateWithLifecycle()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val forcedUpdate = (updateState as? AppUpdateState.UpdateAvailable)?.info
    if (forcedUpdate != null) {
        ForceUpdateDialog(
            info = forcedUpdate,
            downloadState = updateDownloadState,
            onUpdateNow = viewModel::startInAppUpdate,
            onInstallDownloaded = viewModel::installDownloadedUpdate,
            onOpenInBrowser = { onOpenUpdateUrl(forcedUpdate.downloadUrl) },
            onQuitApp = onQuitApp
        )
    }

    if (showAddSipSheet) {
        AddSipAccountSheet(
            initialConfig = accountConfig,
            onDismiss = viewModel::closeAddSipSheet,
            onSave = viewModel::saveAccountAndRegister
        )
    }

    headlessPortalSyncUrl?.let { portalUrl ->
        HeadlessPortalSyncHost(
            isActive = !showPortalSyncDialog && !showRechargePortal,
            portalUrl = portalUrl,
            localUser = accountConfig.username.trim(),
            localPassword = accountConfig.password,
            currency = accountConfig.balanceCurrency.ifBlank { "৳" },
            onResult = { snap -> viewModel.onPortalSnapshotSynced(snap, fromDialog = false) },
            onTimeout = viewModel::onHeadlessPortalTimeout,
            onRendererCrash = viewModel::onHeadlessRendererCrash
        )
    }

    if (showPortalSyncDialog) {
        PortalWebSyncDialog(
            portalUrl = com.example.data.PortalSyncHelper.defaultPortalBaseUrl(accountConfig),
            localUser = accountConfig.username.trim(),
            localPassword = accountConfig.password,
            currency = accountConfig.balanceCurrency.ifBlank { "৳" },
            isRechargeMode = false,
            onSnapshotSynced = { snap -> viewModel.onPortalSnapshotSynced(snap, fromDialog = true) },
            onDismiss = viewModel::closePortalSyncDialog
        )
    }

    if (showRechargePortal) {
        val rechargeTarget = accountConfig.rechargeUrl.trim().let {
            if (it.isEmpty() || com.example.data.PortalSyncHelper.isIpBasedPortalUrl(it)) {
                com.example.data.PortalSyncHelper.defaultRechargeUrl(accountConfig)
            } else it
        }
        PortalWebSyncDialog(
            portalUrl = rechargeTarget,
            localUser = accountConfig.username.trim(),
            localPassword = accountConfig.password,
            currency = accountConfig.balanceCurrency.ifBlank { "৳" },
            isRechargeMode = true,
            onSnapshotSynced = { snap -> viewModel.onPortalSnapshotSynced(snap, fromDialog = true) },
            onDismiss = viewModel::closeRechargePortal
        )
    }

    val context = androidx.compose.ui.platform.LocalContext.current

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Clear call history?") },
            text = { Text("This deletes all saved incoming, outgoing, missed, and rejected call logs on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearHistoryDialog = false
                    viewModel.clearAllCallHistory()
                }) { Text("Clear", color = CallRed) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            title = { Text("Help & feedback") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dial Sip v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Provider: ${accountConfig.domain.ifBlank { "amarip.net" }} • Status: ${regState.statusMessage} (${networkTier.label})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Need help or found an issue? Send feedback directly or review live SIP logs for troubleshooting.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(
                        onClick = {
                            showHelpDialog = false
                            viewModel.openSubScreen(SubScreen.Diagnostics)
                        },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("View SIP signaling logs")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showHelpDialog = false
                    val body = buildString {
                        appendLine("App: Dial Sip v${BuildConfig.VERSION_NAME}")
                        appendLine("Provider: ${accountConfig.domain.ifBlank { "amarip.net" }}")
                        appendLine("Status: ${regState.statusMessage}")
                        appendLine("Network: ${networkTier.label}")
                        regState.rttMs?.let { appendLine("SIP RTT: ${it} ms") }
                        appendLine("\nDescribe your issue or feedback:")
                    }
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Dial Sip v${BuildConfig.VERSION_NAME} Feedback")
                        putExtra(Intent.EXTRA_TEXT, body)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Send feedback"))
                    }
                }) { Text("Send feedback") }
            },
            dismissButton = {
                TextButton(onClick = { showHelpDialog = false }) { Text("Close") }
            }
        )
    }

    // Sub-screens replace the tabbed chrome with back navigation
    when (subScreen) {
        SubScreen.AppSettings -> {
            SettingsScreen(
                accountConfig = accountConfig,
                networkTier = networkTier,
                preferences = prefs,
                blockedCount = blocked.size,
                onOpenSubScreen = viewModel::openSubScreen,
                onSetCodecMode = viewModel::setCodecMode,
                onSetLowDataMode = viewModel::setLowDataMode,
                onSetThemeMode = viewModel::setThemeMode,
                onCheckForUpdates = { viewModel.checkForAppUpdate(silent = false) },
                onOpenHelpAndFeedback = { showHelpDialog = true },
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.SipAccount -> {
            SipAccountScreen(
                initialConfig = accountConfig,
                registrationState = regState,
                onSaveAndRegister = viewModel::saveAccountAndRegister,
                onDisconnect = viewModel::disconnectAccount,
                onClear = viewModel::clearAccount,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.BillingAndCdr -> {
            BillingCdrScreen(
                accountConfig = accountConfig,
                registrationState = regState,
                liveBalance = liveBalance,
                cdrs = recentCdrs,
                cdrError = cdrError,
                onRegister = viewModel::reconnectNow,
                onPing = viewModel::pingSipServer,
                onSync = viewModel::syncBalanceCdrAndSip,
                onEditAccount = viewModel::openAddSipSheet,
                onDeleteAccount = viewModel::clearAccount,
                onSaveApiConfig = viewModel::saveBillingApiConfig,
                onCall = viewModel::placeCall,
                onBack = viewModel::closeSubScreen,
                onOpenRecharge = viewModel::openRechargePortal,
                isSyncing = isSyncing
            )
            return
        }
        SubScreen.Diagnostics -> {
            DiagnosticsScreen(
                registrationState = regState,
                networkTier = networkTier,
                logs = logs,
                onReconnect = viewModel::reconnectNow,
                onPing = viewModel::pingSipServer,
                onClearLogs = viewModel::clearDiagnostics,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.Statistics -> {
            CallStatisticsScreen(callHistory = callHistory, onBack = viewModel::closeSubScreen)
            return
        }
        SubScreen.BlockedAndSpam -> {
            BlockedSpamScreen(
                blocked = blocked,
                reports = spamReports,
                spamWarningEnabled = prefs.spamWarningEnabled,
                onToggleSpamWarning = viewModel::setSpamWarning,
                onBlock = { viewModel.blockNumber(it) },
                onUnblock = viewModel::unblockNumber,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.AudioAndCodecs -> {
            AudioAndCodecsScreen(
                accountConfig = accountConfig,
                preferences = prefs,
                onSaveAccount = viewModel::saveAccountAndRegister,
                onSetProximity = viewModel::setProximityScreenOff,
                onSetAutoSpeaker = viewModel::setAutoSpeaker,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.AppearanceAndSound -> {
            AppearanceAndSoundScreen(
                preferences = prefs,
                onSetTheme = viewModel::setThemeMode,
                onSetDialpadTones = viewModel::setDialpadTonesEnabled,
                onSetVibrate = viewModel::setVibrateOnRing,
                onSetRingtone = viewModel::setRingtone,
                onSetCarrierVoiceAlerts = viewModel::setCarrierVoiceAlertsEnabled,
                onPreviewCarrierAnnouncement = viewModel::previewCarrierAnnouncement,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.BackgroundAndPermissions -> {
            BackgroundAndPermissionsScreen(
                preferences = prefs,
                simSlots = simSlots,
                onRefreshSims = viewModel::refreshSimSlots,
                onSetBgService = viewModel::setBackgroundServiceEnabled,
                onSetStartOnBoot = viewModel::setStartOnBoot,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.CallerIdAndSpam -> {
            CallerIdAndSpamScreen(
                preferences = prefs,
                onSetSpamWarning = viewModel::setSpamWarning,
                onSetFilterSpam = viewModel::setFilterSpamCalls,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.Accessibility -> {
            AccessibilityScreen(
                preferences = prefs,
                onSetTtyMode = viewModel::setTtyMode,
                onSetHearingAids = viewModel::setHearingAidsEnabled,
                onSetRtt = viewModel::setRttCallEnabled,
                onSetNoiseReduction = viewModel::setNoiseReductionEnabled,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.CallRecording -> {
            CallRecordingScreen(
                preferences = prefs,
                playingPath = playingRecordingPath,
                onSetAutoRecord = viewModel::setAutoRecordCalls,
                onTogglePlayback = viewModel::togglePlaybackRecording,
                onDeleteRecording = viewModel::deleteRecordingFile,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.DisplayOptions -> {
            DisplayOptionsScreen(
                preferences = prefs,
                onSetDisplayOptions = viewModel::setDisplayOptions,
                onSetTheme = viewModel::setThemeMode,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.IncomingCallGesture -> {
            IncomingCallGestureScreen(
                preferences = prefs,
                onSetGesture = viewModel::setIncomingCallGesture,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.ContactRingtones -> {
            ContactRingtonesScreen(
                contacts = contacts,
                preferences = prefs,
                onSetContactRingtone = viewModel::setContactRingtone,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.CallingCard -> {
            CallingCardScreen(
                accountConfig = accountConfig,
                preferences = prefs,
                contacts = contacts,
                onCopyPhoto = viewModel::copyCallingCardPhoto,
                onSaveYourCard = viewModel::setYourCallingCard,
                onSaveContactCard = viewModel::saveContactCallingCard,
                onRemoveContactCard = viewModel::removeContactCallingCard,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.CallerIdAnnouncement -> {
            CallerIdAnnouncementScreen(
                preferences = prefs,
                onSetMode = viewModel::setCallerIdAnnouncement,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        SubScreen.FlipToSilence -> {
            FlipToSilenceScreen(
                preferences = prefs,
                onSetFlipToSilence = viewModel::setFlipToSilence,
                onBack = viewModel::closeSubScreen
            )
            return
        }
        null -> Unit
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(290.dp)) {
                Text(
                    text = "Phone",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Settings") },
                    selected = subScreen == SubScreen.AppSettings,
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    onClick = {
                        drawerScope.launch { drawerState.close() }
                        viewModel.openSubScreen(SubScreen.AppSettings)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Clear call history") },
                    selected = false,
                    icon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null) },
                    onClick = {
                        drawerScope.launch { drawerState.close() }
                        showClearHistoryDialog = true
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Help & feedback") },
                    selected = false,
                    icon = { Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null) },
                    onClick = {
                        drawerScope.launch { drawerState.close() }
                        showHelpDialog = true
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp))
                Text(
                    text = "v${BuildConfig.VERSION_NAME} • amarip.net VoIP",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(16.dp))
                        AppTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { TabIcon(tab, selected) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.weight(1f),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                if (activeCall?.isLive == true) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = CallGreen,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable(onClick = onOpenActiveCall)
                                            .testTag("return_to_call_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Rounded.Call, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = "Return to call • ${activeCall?.remoteDisplayName}",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                // Branded header matching Dial Sip logo + Balance/Talk-Time pill + Status pill
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = if (selectedTab == AppTab.PROFILE) 2.dp else 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selectedTab == AppTab.PROFILE) {
                                        IconButton(
                                            onClick = { drawerScope.launch { drawerState.open() } },
                                            modifier = Modifier.testTag("profile_drawer_menu_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.Menu,
                                                contentDescription = "Open Phone menu",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    DialSipLogo(size = 32.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "Dial Sip",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (liveBalance.phase == com.example.sip.BalancePhase.LOADED && liveBalance.amountText.isNotBlank()) {
                                        val cur = liveBalance.currency.ifBlank { accountConfig.balanceCurrency.ifBlank { "৳" } }
                                        val est = com.example.data.BillingCdrClient.estimateTalkTime(liveBalance.amountText, accountConfig.ratePerMinute)
                                            ?.removePrefix("≈ ")
                                            ?: ""
                                        val pillText = if (est.isNotBlank()) "$cur${liveBalance.amountText} • $est" else "$cur${liveBalance.amountText}"
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = CallGreen.copy(alpha = 0.2f),
                                            modifier = Modifier.padding(end = 6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(CallGreen)
                                                )
                                                Text(
                                                    text = pillText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = CallGreen,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                    SipStatusPill(
                                        state = regState,
                                        onClick = {
                                            if (regState.phase == RegistrationPhase.UNCONFIGURED) {
                                                viewModel.openAddSipSheet()
                                            } else {
                                                viewModel.openSubScreen(SubScreen.Diagnostics)
                                            }
                                        }
                                    )
                                }

                                if (selectedTab != AppTab.PROFILE) {
                                    // Google Phone signature rounded search bar with Navigation Drawer button
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        tonalElevation = 1.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(52.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(start = 4.dp, end = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = { drawerScope.launch { drawerState.open() } },
                                                modifier = Modifier.testTag("phone_drawer_menu_button")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Menu,
                                                    contentDescription = "Open Phone menu",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                                if (searchQuery.isEmpty()) {
                                                    Text(
                                                        text = "Search contacts & numbers",
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                BasicTextField(
                                                    value = searchQuery,
                                                    onValueChange = viewModel::setSearchQuery,
                                                    singleLine = true,
                                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    ),
                                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                    modifier = Modifier.fillMaxWidth().testTag("top_search_input")
                                                )
                                            }
                                            if (searchQuery.isNotEmpty()) {
                                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        }
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            AppTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = { TabIcon(tab, selected) },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .clipToBounds()
                ) {
                    Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                        when (tab) {
                            AppTab.RECENTS -> RecentsScreen(
                                callHistory = callHistory,
                                contacts = contacts,
                                searchQuery = searchQuery,
                                sortByFirstName = prefs.sortByFirstName,
                                nameFormatFirstNameFirst = prefs.nameFormatFirstNameFirst,
                                filter = historyFilter,
                                onFilterChange = viewModel::setHistoryFilter,
                                onCall = viewModel::placeCall,
                                onDeleteItem = viewModel::deleteCallLog,
                                onClearAll = viewModel::clearAllCallHistory,
                                onBlockNumber = viewModel::blockNumber,
                                onReportSpam = viewModel::reportSpam,
                                playingRecordingPath = playingRecordingPath,
                                onTogglePlaybackRecording = viewModel::togglePlaybackRecording,
                                contentPadding = PaddingValues(0.dp)
                            )
                            AppTab.DIALPAD -> DialPadTabScreen(
                                input = dialInput,
                                contacts = contacts,
                                onAppend = viewModel::appendDialChar,
                                onBackspace = viewModel::backspaceDialChar,
                                onClear = viewModel::clearDialInput,
                                onSetInput = viewModel::setDialInput,
                                onCall = viewModel::placeCall,
                                contentPadding = PaddingValues(0.dp)
                            )
                            AppTab.CONTACTS -> ContactsScreen(
                                contacts = contacts,
                                searchQuery = searchQuery,
                                sortByFirstName = prefs.sortByFirstName,
                                nameFormatFirstNameFirst = prefs.nameFormatFirstNameFirst,
                                onCall = viewModel::placeCall,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onAddContact = viewModel::saveContact,
                                onDeleteContact = viewModel::deleteContact,
                                contentPadding = PaddingValues(0.dp)
                            )
                            AppTab.PROFILE -> ProfileScreen(
                                accountConfig = accountConfig,
                                registrationState = regState,
                                liveBalance = liveBalance,
                                recentCdrs = recentCdrs,
                                onOpenAddSipSheet = viewModel::openAddSipSheet,
                                onOpenAllSettings = { viewModel.openSubScreen(SubScreen.AppSettings) },
                                onRegister = viewModel::reconnectNow,
                                onPing = viewModel::pingSipServer,
                                onSync = viewModel::syncBalanceCdrAndSip,
                                onCall = viewModel::placeCall,
                                onDeleteAccount = viewModel::clearAccount,
                                onOpenRecharge = viewModel::openRechargePortal,
                                isSyncing = isSyncing,
                                contentPadding = PaddingValues(0.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun TabIcon(tab: AppTab, selected: Boolean) {
    val icon = when (tab) {
        AppTab.DIALPAD -> if (selected) Icons.Rounded.Dialpad else Icons.Outlined.Dialpad
        AppTab.RECENTS -> if (selected) Icons.Rounded.History else Icons.Outlined.History
        AppTab.CONTACTS -> if (selected) Icons.Rounded.Contacts else Icons.Outlined.Contacts
        AppTab.PROFILE -> if (selected) Icons.Rounded.Person else Icons.Outlined.Person
    }
    Icon(icon, contentDescription = tab.label)
}
