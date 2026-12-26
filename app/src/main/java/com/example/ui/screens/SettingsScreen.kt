package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.AppPreferences
import com.example.sip.NetworkTier
import com.example.sip.RegistrationPhase
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.ui.SubScreen
import com.example.ui.components.SipStatusPill

@Composable
fun SettingsScreen(
    accountConfig: SipAccountConfig,
    registrationState: SipRegistrationState,
    networkTier: NetworkTier,
    preferences: AppPreferences,
    blockedCount: Int,
    onOpenSubScreen: (SubScreen) -> Unit,
    onCheckForUpdates: () -> Unit,
    contentPadding: PaddingValues
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { onOpenSubScreen(SubScreen.SipAccount) }
                    .testTag("settings_account_card")
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = accountConfig.displayName.ifBlank { "amarip.net SIP Account" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = accountConfig.maskedSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SipStatusPill(
                        state = registrationState,
                        onClick = { onOpenSubScreen(SubScreen.Diagnostics) }
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "SIP & Calling",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp)
            )
        }

        item {
            SettingsRow(
                icon = Icons.Rounded.AccountCircle,
                title = "SIP Account Settings",
                subtitle = if (registrationState.phase == RegistrationPhase.UNCONFIGURED) {
                    "Configure amarip.net username, password, server & port"
                } else {
                    "${accountConfig.transport.sipValue} • ${accountConfig.effectiveHost}:${accountConfig.effectivePort ?: "—"}"
                },
                tag = "settings_sip_account",
                onClick = { onOpenSubScreen(SubScreen.SipAccount) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.AccountBalanceWallet,
                title = "Live Balance & Recent CDR",
                subtitle = if (accountConfig.hasBalanceApi || accountConfig.hasCdrApi) {
                    "Provider API linked • Tap to view or refresh"
                } else {
                    "Configure Balance & CDR API endpoints"
                },
                tag = "settings_billing_cdr",
                onClick = { onOpenSubScreen(SubScreen.BillingAndCdr) }
            )
        }
        item {
            SettingsRow(
                icon = Icons.Rounded.GraphicEq,
                title = "Audio & Codecs",
                subtitle = "G.711 PCMU/PCMA built-in • G.729/Opus status • Proximity",
                tag = "settings_audio_codecs",
                onClick = { onOpenSubScreen(SubScreen.AudioAndCodecs) }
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
                icon = Icons.Rounded.Palette,
                title = "Appearance, Ringtone & Vibration",
                subtitle = "${preferences.themeMode.label} • ${preferences.customRingtoneName}",
                tag = "settings_appearance",
                onClick = { onOpenSubScreen(SubScreen.AppearanceAndSound) }
            )
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Safety & Diagnostics",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp)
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
