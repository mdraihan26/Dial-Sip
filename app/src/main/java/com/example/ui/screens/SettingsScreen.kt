package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.AppPreferences
import com.example.sip.NetworkTier
import com.example.sip.RegistrationPhase
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.ui.SubScreen
import com.example.ui.components.CodecMode
import com.example.ui.components.SheetChoicePill
import com.example.ui.components.SipStatusPill
import com.example.ui.components.codecModeOf
import com.example.ui.theme.CallGreen
import com.example.ui.theme.CallRed
import com.example.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    accountConfig: SipAccountConfig,
    registrationState: SipRegistrationState,
    networkTier: NetworkTier,
    preferences: AppPreferences,
    blockedCount: Int,
    onOpenSubScreen: (SubScreen) -> Unit,
    onOpenAddSipSheet: () -> Unit,
    onDeleteAccount: () -> Unit,
    onSetCodecMode: (CodecMode) -> Unit,
    onSetLowDataMode: (Boolean) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onCheckForUpdates: () -> Unit,
    contentPadding: PaddingValues
) {
    val activeCodecMode = codecModeOf(accountConfig)
    val hasAccount = accountConfig.username.isNotBlank() && accountConfig.domain.isNotBlank()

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
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Text(
                    text = "Profile",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Normal
                )
                Text(
                    text = "SIP account & recharge",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Screenshot-matched Profile / SIP Account Card
        item {
            if (!hasAccount) {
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
            } else {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_account_card")
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = accountConfig.displayName.ifBlank { accountConfig.domain },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (accountConfig.isActiveAccount) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = CallGreen.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                text = "Active",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = CallGreen,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${accountConfig.username}@${accountConfig.effectiveHost}:${accountConfig.effectivePort}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            SipStatusPill(
                                state = registrationState,
                                onClick = { onOpenSubScreen(SubScreen.Diagnostics) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Transport: ${accountConfig.transport.sipValue} • Codec: ${activeCodecMode.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row {
                                IconButton(
                                    onClick = onOpenAddSipSheet,
                                    modifier = Modifier.testTag("settings_edit_sip_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit SIP account",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = onDeleteAccount,
                                    modifier = Modifier.testTag("settings_delete_sip_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete SIP account",
                                        tint = CallRed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Screenshot-matched Audio & Calling Preferences Card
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
                        Text(
                            text = "Audio & Calling Preferences",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium
                        )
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
                text = "More Settings",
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
                icon = Icons.Rounded.Block,
                title = "Blocked Numbers & Spam",
                subtitle = "$blockedCount blocked • Spam warnings ${if (preferences.spamWarningEnabled) "on" else "off"}",
                tag = "settings_blocked_spam",
                onClick = { onOpenSubScreen(SubScreen.BlockedAndSpam) }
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
                icon = Icons.Rounded.NetworkCheck,
                title = "Network & SIP Diagnostics",
                subtitle = "${networkTier.label} • Live redacted SIP signaling log",
                tag = "settings_diagnostics",
                onClick = { onOpenSubScreen(SubScreen.Diagnostics) }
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
