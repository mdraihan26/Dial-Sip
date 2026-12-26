package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BillingCdrClient
import com.example.sip.BalancePhase
import com.example.sip.CdrRecord
import com.example.sip.LiveBalanceState
import com.example.sip.RegistrationPhase
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.ui.theme.CallAmber
import com.example.ui.theme.CallGreen
import com.example.ui.theme.CallRed
import com.example.ui.theme.JetBrainsMono
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Screenshot-inspired emerald Live Balance & SIP Account summary card.
 * Syncs automatically — no manual refresh icon on the card header.
 */
@Composable
fun AccountLiveBalanceCard(
    accountConfig: SipAccountConfig,
    registrationState: SipRegistrationState,
    balance: LiveBalanceState,
    cdrCount: Int,
    onRegister: () -> Unit,
    onPing: () -> Unit,
    onTopUp: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSync: () -> Unit = onRegister,
    isSyncing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF14271F) else Color(0xFFEBF7EE)
    val cardBorder = if (isDark) Color(0xFF285940) else Color(0xFFA9DAB9)
    val emeraldText = if (isDark) Color(0xFF1E9E52) else Color(0xFF147A3C)
    val activePillBg = if (isDark) Color(0xFFCBEAD4) else Color(0xFF147A3C)
    val activePillFg = if (isDark) Color(0xFF0A2E1A) else Color.White
    val statusPillBg = if (isDark) Color(0xFF1A3829) else Color(0xFFD5EEDB)
    val uriColor = if (isDark) Color(0xFF8AB4F8) else Color(0xFF0B57D0)
    val mutedColor = if (isDark) Color(0xFFB4C5BC) else Color(0xFF455A4E)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("account_live_balance_card")
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            // Header row: Name + Active badge + right status pill (NO refresh icon!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = accountConfig.displayName.ifBlank {
                        accountConfig.username.ifBlank { "Dial Sip Account" }
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = if (isDark) Color.White else Color(0xFF0E2418),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (accountConfig.isConfigured) {
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = RoundedCornerShape(50), color = activePillBg) {
                        Text(
                            text = "Active",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = activePillFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                val dotColor = when (registrationState.phase) {
                    RegistrationPhase.REGISTERED -> emeraldText
                    RegistrationPhase.CONNECTING -> CallAmber
                    RegistrationPhase.AUTH_FAILED, RegistrationPhase.ERROR -> CallRed
                    else -> mutedColor
                }
                val statusLabel = when (registrationState.phase) {
                    RegistrationPhase.REGISTERED -> "Online"
                    RegistrationPhase.CONNECTING -> "Connecting"
                    RegistrationPhase.AUTH_FAILED -> "Auth fail"
                    RegistrationPhase.ERROR -> "Error"
                    else -> "Offline"
                }
                Surface(shape = RoundedCornerShape(50), color = statusPillBg) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = dotColor
                        )
                    }
                }
            }

            // Monospace SIP endpoint URI
            val endpointText = if (accountConfig.isConfigured) {
                "${accountConfig.username.trim()}@${accountConfig.effectiveHost}:${accountConfig.effectivePort}"
            } else {
                "Not configured • ${accountConfig.domain}"
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = endpointText,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                color = uriColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(14.dp))

            val portalHost = com.example.data.PortalSyncHelper.portalHostFromConfig(accountConfig)
            val currencySymbol = balance.currency.ifBlank { accountConfig.balanceCurrency.ifBlank { "৳" } }
            val balanceDisplay = when {
                balance.phase == BalancePhase.LOADED -> "$currencySymbol${balance.amountText}"
                balance.phase == BalancePhase.LOADING || isSyncing -> "Syncing…"
                balance.needsPortalAuth -> "Sign in to sync"
                balance.phase == BalancePhase.ERROR -> "Sync error"
                else -> "Not linked"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = balanceDisplay,
                        fontSize = if (balance.needsPortalAuth && balance.phase != BalancePhase.LOADED) 24.sp else 34.sp,
                        lineHeight = if (balance.needsPortalAuth && balance.phase != BalancePhase.LOADED) 30.sp else 38.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            balance.phase == BalancePhase.LOADED || balance.phase == BalancePhase.LOADING || isSyncing -> emeraldText
                            balance.needsPortalAuth -> mutedColor
                            balance.phase == BalancePhase.ERROR -> CallRed
                            else -> mutedColor
                        },
                        modifier = Modifier.testTag("live_balance_amount_text")
                    )
                    if (balance.phase == BalancePhase.LOADED) {
                        BillingCdrClient.estimateTalkTime(balance.amountText, accountConfig.ratePerMinute)?.let { est ->
                            Text(
                                text = est,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                color = if (isDark) Color(0xFFD6E4DC) else Color(0xFF284234),
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }
                    }
                }
                Surface(
                    onClick = onSync,
                    shape = RoundedCornerShape(50),
                    color = if (isDark) Color(0xFFCBEAD4) else Color(0xFF147A3C),
                    modifier = Modifier.testTag("balance_sync_pill_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = if (isDark) Color(0xFF0A2E1A) else Color.White
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "Sync balance and CDR",
                                tint = if (isDark) Color(0xFF0A2E1A) else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = if (isSyncing) "Syncing" else "Sync",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) Color(0xFF0A2E1A) else Color.White
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val poisha = (accountConfig.ratePerMinute * 100.0).roundToInt()
            val transportLabel = when {
                registrationState.isOnline && registrationState.activeTransport != null ->
                    registrationState.activeTransport.sipValue
                accountConfig.transport == com.example.sip.SipTransport.AUTO -> "Auto"
                else -> accountConfig.transport.sipValue
            }
            val codecLabel = when {
                accountConfig.autoCodecByNetwork -> "Auto"
                else -> accountConfig.enabledCodecs.firstOrNull()?.sdpName ?: "Auto"
            }
            Text(
                text = "At $poisha poisha/minute • $transportLabel • $codecLabel",
                style = MaterialTheme.typography.labelMedium,
                color = mutedColor
            )
            val isRemoteSynced = balance.sourceNote.startsWith("Synced") || balance.sourceNote.startsWith("Live")
            val syncLine = when {
                isSyncing -> "Auto-syncing from $portalHost…"
                balance.phase == BalancePhase.LOADED && isRemoteSynced ->
                    "Synced from $portalHost • $currencySymbol${balance.amountText} • $cdrCount CDR rows"
                balance.phase == BalancePhase.LOADED ->
                    "Local balance • $currencySymbol${balance.amountText} • $cdrCount CDR rows • Tap Sync for $portalHost"
                balance.needsPortalAuth ->
                    "Tap Sync to sign into $portalHost & enable auto-sync"
                balance.errorMessage != null -> balance.errorMessage
                !accountConfig.hasBalanceApi -> "Tap Edit or Sync to link $portalHost"
                else -> "Auto-syncing from $portalHost…"
            }
            Text(
                text = syncLine,
                style = MaterialTheme.typography.labelMedium,
                color = if (balance.errorMessage != null && !balance.needsPortalAuth && balance.phase == BalancePhase.ERROR) CallRed else mutedColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (accountConfig.isConfigured && !registrationState.isOnline && registrationState.statusMessage.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = registrationState.statusMessage,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = when (registrationState.phase) {
                        RegistrationPhase.AUTH_FAILED, RegistrationPhase.ERROR -> CallRed
                        RegistrationPhase.CONNECTING -> CallAmber
                        else -> mutedColor
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("sip_registration_status_detail")
                )
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = cardBorder.copy(alpha = 0.7f))
            Spacer(Modifier.height(6.dp))

            // Action row: Register, Ping, Top Up | Edit, Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallActionText(
                    icon = Icons.Rounded.Refresh,
                    label = "Register",
                    tint = if (isDark) Color(0xFFD6E4DC) else Color(0xFF1F382B),
                    onClick = onRegister,
                    tag = "balance_register_action"
                )
                Spacer(Modifier.width(10.dp))
                SmallActionText(
                    icon = Icons.Rounded.NetworkCheck,
                    label = "Ping",
                    tint = if (isDark) Color(0xFFD6E4DC) else Color(0xFF1F382B),
                    onClick = onPing,
                    tag = "balance_ping_action"
                )
                Spacer(Modifier.width(10.dp))
                SmallActionText(
                    icon = Icons.Rounded.Add,
                    label = "Top Up",
                    tint = if (isDark) Color(0xFFD6E4DC) else Color(0xFF1F382B),
                    onClick = onTopUp,
                    tag = "balance_topup_action"
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit, modifier = Modifier.testTag("balance_edit_action")) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = "Edit account and API settings",
                        tint = if (isDark) Color.White else Color(0xFF1F382B),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("balance_delete_action")) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Remove account",
                        tint = CallRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallActionText(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}

/**
 * Screenshot-inspired Recharge Balance banner card.
 */
@Composable
fun RechargeBalanceCard(
    domain: String,
    onRecharge: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF14271F) else Color(0xFFEBF7EE)
    val cardBorder = if (isDark) Color(0xFF285940) else Color(0xFFA9DAB9)
    val iconBoxBg = if (isDark) Color(0xFF1B3A2C) else Color(0xFFCDEBD6)
    val emeraldBtn = if (isDark) Color(0xFF1E8E46) else Color(0xFF147A3C)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("recharge_balance_card")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = iconBoxBg,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = emeraldBtn,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Recharge Balance",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isDark) Color.White else Color(0xFF0E2418)
                )
                Text(
                    text = "$domain • Instant online recharge",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isDark) Color(0xFFAEC2B7) else Color(0xFF455A4E)
                )
            }
            Button(
                onClick = onRecharge,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = emeraldBtn,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("recharge_action_button")
            ) {
                Text("Recharge", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Screenshot-inspired Recent CDR table card with CALLER | CALLEE | DURATION | COST | STATUS
 * and 5-row pagination. Auto-updates with zero manual refresh button.
 */
@Composable
fun RecentCdrTableCard(
    domain: String,
    currencySymbol: String,
    cdrs: List<CdrRecord>,
    onCall: (String) -> Unit,
    onSync: () -> Unit,
    isSyncing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val cardBg = if (isDark) Color(0xFF171A1C) else MaterialTheme.colorScheme.surfaceContainerLowest
    val cardBorder = if (isDark) Color(0xFF2B3034) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val headerBg = if (isDark) Color(0xFF1E2225) else MaterialTheme.colorScheme.surfaceContainerLow
    val zebraBg = if (isDark) Color(0xFF1B1F22) else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f)
    val iconBoxBg = if (isDark) Color(0xFF0D4E7C) else Color(0xFFD3E3FD)
    val iconFg = if (isDark) Color(0xFFD0E8FF) else Color(0xFF0B57D0)
    val costColor = if (isDark) Color(0xFF1E9E52) else Color(0xFF147A3C)

    val pageSize = 5
    val totalPages = ceil(cdrs.size.toDouble() / pageSize).toInt().coerceAtLeast(1)
    var currentPage by remember(cdrs.size) { mutableIntStateOf(1) }
    val safePage = currentPage.coerceIn(1, totalPages)
    val startIdx = (safePage - 1) * pageSize
    val pageItems = cdrs.drop(startIdx).take(pageSize)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cardBg,
        border = BorderStroke(1.dp, cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("recent_cdr_table_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header row with Sync button matching screenshot
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = iconBoxBg,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ReceiptLong,
                            contentDescription = null,
                            tint = iconFg,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Recent CDR",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$domain • ${cdrs.size} records",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    onClick = onSync,
                    shape = RoundedCornerShape(50),
                    color = if (isDark) Color(0xFF1B3A2C) else Color(0xFFCDEBD6),
                    modifier = Modifier.testTag("recent_cdr_sync_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = if (isDark) Color(0xFF1E9E52) else Color(0xFF147A3C)
                            )
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = if (isDark) Color(0xFF1E9E52) else Color(0xFF147A3C), modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = if (isSyncing) "Syncing" else "Sync",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDark) Color(0xFF1E9E52) else Color(0xFF147A3C)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (cdrs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = headerBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No CDR records yet. Make or receive real SIP calls, or link your $domain CDR API.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                val hScroll = rememberScrollState()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.horizontalScroll(hScroll)) {
                        // Table header
                        Row(
                            modifier = Modifier
                                .background(headerBg)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CdrHeaderCell("DATE", 142.dp)
                            CdrHeaderCell("CALLER", 132.dp)
                            CdrHeaderCell("CALLEE", 122.dp)
                            CdrHeaderCell("DURATION", 78.dp)
                            CdrHeaderCell("COST", 80.dp)
                            CdrHeaderCell("STATUS", 106.dp)
                        }
                        val dateFormatter = remember {
                            java.text.SimpleDateFormat("dd/MM/yyyy, HH:mm:ss", java.util.Locale.getDefault())
                        }
                        pageItems.forEachIndexed { idx, cdr ->
                            val rowBg = if (idx % 2 == 0) Color.Transparent else zebraBg
                            val target = if (cdr.direction == "OUTGOING") cdr.destination else cdr.source
                            val statusColor = when {
                                cdr.disposition.contains("ANSWER") && !cdr.disposition.contains("NO") -> CallGreen
                                cdr.disposition.contains("BUSY") -> CallAmber
                                cdr.disposition.contains("NO_ANSWER") || cdr.disposition.contains("NO ANSWER") ->
                                    if (isDark) Color(0xFF1F6E43) else Color(0xFF1B7A43)
                                else -> CallRed
                            }
                            Row(
                                modifier = Modifier
                                    .background(rowBg)
                                    .clickable { onCall(target) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = dateFormatter.format(java.util.Date(cdr.timestampMs)),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = if (isDark) Color(0xFFD6E4DC) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.width(142.dp)
                                )
                                Text(
                                    text = cdr.source,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = if (isDark) Color(0xFFE5EAE7) else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(132.dp)
                                )
                                Text(
                                    text = cdr.destination,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = if (isDark) Color(0xFFE5EAE7) else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(122.dp)
                                )
                                Text(
                                    text = formatDuration(cdr.billSec),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = if (isDark) Color(0xFFE5EAE7) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.width(78.dp)
                                )
                                Text(
                                    text = if (cdr.costText.isNotBlank()) {
                                        if (cdr.costText.any { !it.isDigit() && it != '.' && it != '-' }) cdr.costText
                                        else "$currencySymbol${cdr.costText}"
                                    } else {
                                        "${currencySymbol}0.0000"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                    color = costColor,
                                    modifier = Modifier.width(80.dp)
                                )
                                Box(modifier = Modifier.width(106.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = statusColor.copy(alpha = if (isDark) 0.14f else 0.10f),
                                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.65f))
                                    ) {
                                        Text(
                                            text = cdr.disposition.replace(" ", "_"),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontSize = 10.sp
                                            ),
                                            color = statusColor,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Pagination footer: "1–5 of 50"  <  Page 1/10  >
                val endDisplay = (startIdx + pageItems.size).coerceAtMost(cdrs.size)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${startIdx + 1}–$endDisplay of ${cdrs.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { if (safePage > 1) currentPage = safePage - 1 },
                            enabled = safePage > 1,
                            modifier = Modifier.testTag("cdr_prev_page_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous page")
                        }
                        Text(
                            text = "Page $safePage/$totalPages",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        IconButton(
                            onClick = { if (safePage < totalPages) currentPage = safePage + 1 },
                            enabled = safePage < totalPages,
                            modifier = Modifier.testTag("cdr_next_page_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next page")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CdrHeaderCell(text: String, width: androidx.compose.ui.unit.Dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(width)
    )
}
