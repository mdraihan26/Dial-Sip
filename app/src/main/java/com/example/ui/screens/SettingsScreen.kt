package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.AppPreferences
import com.example.sip.NetworkTier
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.ui.SubScreen
import com.example.ui.components.CodecMode
import com.example.ui.components.SheetChoicePill
import com.example.ui.components.codecModeOf
import com.example.ui.theme.CallGreen
import com.example.ui.theme.ThemeMode

/**
 * Profile tab: focuses cleanly on SIP account management, Live Balance, Recharge & Recent CDR.
 */
@Composable
fun ProfileScreen(
    accountConfig: SipAccountConfig,
    registrationState: SipRegistrationState,
    liveBalance: com.example.sip.LiveBalanceState,
    recentCdrs: List<com.example.sip.CdrRecord>,
    onOpenAddSipSheet: () -> Unit,
    onOpenAllSettings: () -> Unit,
    onRegister: () -> Unit,
    onPing: () -> Unit,
    onSync: () -> Unit,
    onCall: (String) -> Unit,
    onDeleteAccount: () -> Unit,
    onOpenRecharge: (() -> Unit)? = null,
    isSyncing: Boolean = false,
    contentPadding: PaddingValues
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val hasAccount = accountConfig.username.isNotBlank() && accountConfig.domain.isNotBlank()
    val portalHost = com.example.data.PortalSyncHelper.portalHostFromConfig(accountConfig)
    val openRecharge: () -> Unit = {
        if (onOpenRecharge != null) {
            onOpenRecharge()
        } else {
            val url = accountConfig.rechargeUrl.trim().let {
                if (it.isEmpty() || com.example.data.PortalSyncHelper.isIpBasedPortalUrl(it)) {
                    com.example.data.PortalSyncHelper.defaultRechargeUrl(accountConfig)
                } else it
            }
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Profile",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Normal
                    )
                    Text(
                        text = "${if (hasAccount) "1/3" else "0/3"} SIP accounts • Switch anytime",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onOpenAddSipSheet,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("settings_header_add_sip_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Add SIP Account", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (!hasAccount) {
            item {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_empty_sip_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = "No SIP accounts configured",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Add your SIP provider credentials to place VoIP calls over UDP/TCP and track live balance & minutes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(22.dp))
                        Button(
                            onClick = onOpenAddSipSheet,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_add_sip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Add SIP Account", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            item {
                com.example.ui.components.AccountLiveBalanceCard(
                    accountConfig = accountConfig,
                    registrationState = registrationState,
                    balance = liveBalance,
                    cdrCount = recentCdrs.size,
                    onRegister = onRegister,
                    onPing = onPing,
                    onTopUp = openRecharge,
                    onEdit = onOpenAddSipSheet,
                    onDelete = onDeleteAccount,
                    onSync = onSync,
                    isSyncing = isSyncing
                )
            }
            item {
                com.example.ui.components.RechargeBalanceCard(
                    domain = portalHost,
                    onRecharge = openRecharge
                )
            }
            item {
                com.example.ui.components.RecentCdrTableCard(
                    domain = portalHost,
                    currencySymbol = accountConfig.balanceCurrency.ifBlank { "৳" },
                    cdrs = recentCdrs,
                    onCall = onCall,
                    onSync = onSync,
                    isSyncing = isSyncing
                )
            }
        }

        item {
            SettingsRow(
                icon = Icons.Rounded.Settings,
                title = "Settings",
                subtitle = "Audio, Caller ID, Recording, Sounds, Notifications & Updates",
                tag = "profile_open_settings_button",
                onClick = onOpenAllSettings
            )
        }
    }
}

/**
 * Full dedicated Settings screen housing all app & calling preferences.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    accountConfig: SipAccountConfig,
    networkTier: NetworkTier,
    preferences: AppPreferences,
    blockedCount: Int,
    onOpenSubScreen: (SubScreen) -> Unit,
    onSetCodecMode: (CodecMode) -> Unit,
    onSetLowDataMode: (Boolean) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenHelpAndFeedback: () -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val activeCodecMode = codecModeOf(accountConfig)
    val hasAccount = accountConfig.username.isNotBlank() && accountConfig.domain.isNotBlank()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_audio_prefs_card")
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Audio & Calling Preferences",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Active network: ${networkTier.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = CallGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Preferred VoIP Codec",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CodecMode.entries.forEach { mode ->
                                SheetChoicePill(
                                    label = mode.fullLabel,
                                    selected = activeCodecMode == mode,
                                    selectedBg = CallGreen,
                                    selectedFg = Color.White,
                                    tag = "pref_codec_${mode.name.lowercase()}",
                                    onClick = { onSetCodecMode(mode) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Low Data / 2G Voice Mode",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = if (accountConfig.lowBandwidthMode) {
                                    "Always On • 40ms framing, silence saving & deeper buffer"
                                } else {
                                    "Standard framing • Higher bandwidth"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = accountConfig.lowBandwidthMode,
                            onCheckedChange = onSetLowDataMode,
                            colors = SwitchDefaults.colors(checkedTrackColor = CallGreen),
                            modifier = Modifier.testTag("pref_low_data_switch")
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Appearance",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                SheetChoicePill(
                                    label = mode.label,
                                    selected = preferences.themeMode == mode,
                                    selectedBg = MaterialTheme.colorScheme.primaryContainer,
                                    selectedFg = MaterialTheme.colorScheme.onPrimaryContainer,
                                    tag = "pref_theme_${mode.name.lowercase()}",
                                    onClick = { onSetThemeMode(mode) }
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Call Assist",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.Shield,
                title = "Caller ID & spam",
                subtitle = buildString {
                    append(if (preferences.spamWarningEnabled) "Caller ID on" else "Caller ID off")
                    if (preferences.filterSpamCalls) append(" • Filter spam on")
                },
                tag = "settings_caller_id_spam",
                onClick = { onOpenSubScreen(SubScreen.CallerIdAndSpam) }
            )
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "General",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility",
                subtitle = "${preferences.ttyMode.label} • Noise reduction ${if (preferences.noiseReductionEnabled) "on" else "off"}",
                tag = "settings_accessibility",
                onClick = { onOpenSubScreen(SubScreen.Accessibility) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.Block,
                title = "Blocked numbers",
                subtitle = "$blockedCount blocked • Tap to manage",
                tag = "settings_blocked_spam",
                onClick = { onOpenSubScreen(SubScreen.BlockedAndSpam) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.PhoneInTalk,
                title = "Calling accounts",
                subtitle = if (hasAccount) "${accountConfig.username}@${accountConfig.domain}" else "Configure amarip.net SIP account",
                tag = "settings_calling_accounts",
                onClick = { onOpenSubScreen(SubScreen.SipAccount) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.FiberManualRecord,
                title = "Call recording",
                subtitle = if (preferences.autoRecordCalls) "Auto-record active • Manage recordings" else "Record SIP calls & listen back",
                tag = "settings_call_recording",
                onClick = { onOpenSubScreen(SubScreen.CallRecording) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.SortByAlpha,
                title = "Display options",
                subtitle = "${if (preferences.sortByFirstName) "Sort by first name" else "Sort by last name"} • ${preferences.themeMode.label} theme",
                tag = "settings_display_options",
                onClick = { onOpenSubScreen(SubScreen.DisplayOptions) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.Swipe,
                title = "Incoming call gesture",
                subtitle = preferences.incomingCallGesture.label,
                tag = "settings_incoming_gesture",
                onClick = { onOpenSubScreen(SubScreen.IncomingCallGesture) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.VolumeUp,
                title = "Sounds and vibration",
                subtitle = "Dial pad tones ${if (preferences.dialpadTonesEnabled) "on" else "off"} • ${preferences.customRingtoneName}",
                tag = "settings_sounds_vibration",
                onClick = { onOpenSubScreen(SubScreen.AppearanceAndSound) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.MusicNote,
                title = "Contact ringtones",
                subtitle = if (preferences.contactRingtones.isEmpty()) "Set custom ringtones per contact" else "${preferences.contactRingtones.size} custom contact ringtone(s)",
                tag = "settings_contact_ringtones",
                onClick = { onOpenSubScreen(SubScreen.ContactRingtones) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.Badge,
                title = "Calling card",
                subtitle = "${preferences.contactCallingCards.size} contact card(s) • ${preferences.callingCardVisibility.label}",
                tag = "settings_calling_card",
                onClick = { onOpenSubScreen(SubScreen.CallingCard) }
            )
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Advanced",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.RecordVoiceOver,
                title = "Caller ID announcement",
                subtitle = preferences.callerIdAnnouncement.label,
                tag = "settings_caller_id_announcement",
                onClick = { onOpenSubScreen(SubScreen.CallerIdAnnouncement) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.ScreenRotation,
                title = "Flip To Silence",
                subtitle = if (preferences.flipToSilenceEnabled) "On • Place phone face down to silence" else "Off",
                tag = "settings_flip_to_silence",
                onClick = { onOpenSubScreen(SubScreen.FlipToSilence) }
            )
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Account & Support",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.AccountBalanceWallet,
                title = "Live Balance & Recent CDR",
                subtitle = if (accountConfig.hasBalanceApi || accountConfig.hasCdrApi) {
                    "Auto-sync active • Tap to manage API endpoints"
                } else {
                    "Configure Balance & CDR API endpoints"
                },
                tag = "settings_billing_cdr",
                onClick = { onOpenSubScreen(SubScreen.BillingAndCdr) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.NotificationsActive,
                title = "Background, Dual-SIM & Permissions",
                subtitle = if (preferences.backgroundServiceEnabled) "Foreground service enabled" else "Background listener paused",
                tag = "settings_background_permissions",
                onClick = { onOpenSubScreen(SubScreen.BackgroundAndPermissions) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.BarChart,
                title = "Call Statistics",
                subtitle = "Talk time, call volume & missed-call breakdown",
                tag = "settings_statistics",
                onClick = { onOpenSubScreen(SubScreen.Statistics) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.SystemUpdate,
                title = "App Updates",
                subtitle = "Current version v${BuildConfig.VERSION_NAME} • Tap to check GitHub Releases",
                tag = "settings_check_updates",
                onClick = onCheckForUpdates
            )
        }
        item {
            SettingsRow(
                icon = Icons.AutoMirrored.Rounded.HelpOutline,
                title = "Help & feedback",
                subtitle = "Version info, SIP troubleshooting & send feedback",
                tag = "settings_help_feedback",
                onClick = onOpenHelpAndFeedback
            )
        }
    }
}
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
