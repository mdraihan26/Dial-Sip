package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.screens.AppearanceAndSoundScreen
import com.example.ui.screens.AudioAndCodecsScreen
import com.example.ui.screens.BackgroundAndPermissionsScreen
import com.example.ui.screens.BillingCdrScreen
import com.example.ui.screens.BlockedSpamScreen
import com.example.ui.screens.CallStatisticsScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.DialPadTabScreen
import com.example.ui.screens.RecentsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SipAccountScreen
import com.example.ui.theme.CallGreen
import com.example.ui.theme.DialSipTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DialSipViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            val perms = mutableListOf(
                android.Manifest.permission.RECORD_AUDIO,
                android.Manifest.permission.READ_CONTACTS,
                android.Manifest.permission.READ_PHONE_STATE
            )
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                perms.add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                perms.add(android.Manifest.permission.BLUETOOTH_CONNECT)
            }
            val missing = perms.any { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (missing) {
                requestPermissions(perms.toTypedArray(), 102)
            }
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
        viewModel.resumePendingInstallIfAllowed()
        viewModel.checkForAppUpdate(silent = true, minIntervalMs = 0L)
        viewModel.refreshBalanceAndCdr(silent = true)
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
    val headlessPortalSyncUrl by viewModel.headlessPortalSyncUrl.collectAsStateWithLifecycle()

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
            isActive = !showPortalSyncDialog,
            portalUrl = portalUrl,
            localUser = accountConfig.username.trim(),
            currency = accountConfig.balanceCurrency.ifBlank { "৳" },
            onResult = { snap -> viewModel.onPortalSnapshotSynced(snap, fromDialog = false) },
            onTimeout = viewModel::onHeadlessPortalTimeout
        )
    }

    if (showPortalSyncDialog) {
        PortalWebSyncDialog(
            portalUrl = com.example.data.PortalSyncHelper.defaultPortalBaseUrl(accountConfig),
            localUser = accountConfig.username.trim(),
            currency = accountConfig.balanceCurrency.ifBlank { "৳" },
            onSnapshotSynced = { snap -> viewModel.onPortalSnapshotSynced(snap, fromDialog = true) },
            onDismiss = viewModel::closePortalSyncDialog
        )
    }

    // Sub-screens replace the tabbed chrome with back navigation
    when (subScreen) {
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
                onSetVibrate = viewModel::setVibrateOnRing,
                onSetRingtone = viewModel::setRingtone,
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
        null -> Unit
    }

    val context = androidx.compose.ui.platform.LocalContext.current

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
                                .padding(bottom = if (selectedTab == AppTab.SETTINGS) 2.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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

                        if (selectedTab != AppTab.SETTINGS) {
                            // Google Phone signature rounded search bar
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
                                        .padding(start = 16.dp, end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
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
                Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                    when (tab) {
                        AppTab.RECENTS -> RecentsScreen(
                            accountConfig = accountConfig,
                            callHistory = callHistory,
                            recentCdrs = recentCdrs,
                            liveBalance = liveBalance,
                            searchQuery = searchQuery,
                            filter = historyFilter,
                            registrationState = regState,
                            onFilterChange = viewModel::setHistoryFilter,
                            onCall = viewModel::placeCall,
                            onDeleteItem = viewModel::deleteCallLog,
                            onClearAll = viewModel::clearAllCallHistory,
                            onBlockNumber = viewModel::blockNumber,
                            onReportSpam = viewModel::reportSpam,
                            onRegister = viewModel::reconnectNow,
                            onPing = viewModel::pingSipServer,
                            onSync = viewModel::syncBalanceCdrAndSip,
                            onEditAccount = viewModel::openAddSipSheet,
                            onDeleteAccount = viewModel::clearAccount,
                            onOpenBillingAndCdr = { viewModel.openSubScreen(SubScreen.BillingAndCdr) },
                            isSyncing = isSyncing,
                            contentPadding = innerPadding
                        )
                        AppTab.DIALPAD -> DialPadTabScreen(
                            input = dialInput,
                            contacts = contacts,
                            onAppend = viewModel::appendDialChar,
                            onBackspace = viewModel::backspaceDialChar,
                            onClear = viewModel::clearDialInput,
                            onSetInput = viewModel::setDialInput,
                            onCall = viewModel::placeCall,
                            contentPadding = innerPadding
                        )
                        AppTab.CONTACTS -> ContactsScreen(
                            contacts = contacts,
                            searchQuery = searchQuery,
                            onCall = viewModel::placeCall,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onAddContact = viewModel::saveContact,
                            onDeleteContact = viewModel::deleteContact,
                            onSyncContacts = { viewModel.syncDeviceContacts(context) },
                            contentPadding = innerPadding
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            accountConfig = accountConfig,
                            registrationState = regState,
                            liveBalance = liveBalance,
                            recentCdrs = recentCdrs,
                            networkTier = networkTier,
                            preferences = prefs,
                            blockedCount = blocked.size,
                            onOpenSubScreen = viewModel::openSubScreen,
                            onOpenAddSipSheet = viewModel::openAddSipSheet,
                            onRegister = viewModel::reconnectNow,
                            onPing = viewModel::pingSipServer,
                            onSync = viewModel::syncBalanceCdrAndSip,
                            onCall = viewModel::placeCall,
                            onDeleteAccount = viewModel::clearAccount,
                            onSetCodecMode = viewModel::setCodecMode,
                            onSetLowDataMode = viewModel::setLowDataMode,
                            onSetThemeMode = viewModel::setThemeMode,
                            onCheckForUpdates = { viewModel.checkForAppUpdate(silent = false) },
                            isSyncing = isSyncing,
                            contentPadding = innerPadding
                        )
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
        AppTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
    }
    Icon(icon, contentDescription = tab.label)
}
