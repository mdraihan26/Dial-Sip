package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Report
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CallLogEntity
import com.example.data.PortalSyncHelper
import com.example.sip.CdrRecord
import com.example.sip.LiveBalanceState
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.ui.CallHistoryFilter
import com.example.ui.components.AccountLiveBalanceCard
import com.example.ui.components.ContactAvatar
import com.example.ui.components.RecentCdrTableCard
import com.example.ui.components.formatCallTime
import com.example.ui.components.formatDuration
import com.example.ui.theme.CallGreen
import com.example.ui.theme.CallRed

@Composable
fun RecentsScreen(
    accountConfig: SipAccountConfig,
    callHistory: List<CallLogEntity>,
    recentCdrs: List<CdrRecord>,
    liveBalance: LiveBalanceState,
    searchQuery: String,
    filter: CallHistoryFilter,
    registrationState: SipRegistrationState,
    onFilterChange: (CallHistoryFilter) -> Unit,
    onCall: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit,
    onBlockNumber: (String, String) -> Unit,
    onReportSpam: (String, String) -> Unit,
    onRegister: () -> Unit,
    onPing: () -> Unit,
    onSync: () -> Unit,
    onEditAccount: () -> Unit,
    onDeleteAccount: () -> Unit,
    onOpenBillingAndCdr: () -> Unit,
    playingRecordingPath: String? = null,
    onTogglePlaybackRecording: (String) -> Unit = {},
    isSyncing: Boolean = false,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    val portalHost = PortalSyncHelper.portalHostFromConfig(accountConfig)

    val openRecharge: () -> Unit = {
        val url = accountConfig.rechargeUrl.trim().let {
            if (it.isEmpty() || PortalSyncHelper.isIpBasedPortalUrl(it)) PortalSyncHelper.defaultRechargeUrl(accountConfig)
            else it
        }
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    val filtered = remember(callHistory, searchQuery, filter) {
        callHistory.filter { log ->
            val matchesFilter = when (filter) {
                CallHistoryFilter.ALL, CallHistoryFilter.CDR -> true
                CallHistoryFilter.SPAM -> log.isSpam
                CallHistoryFilter.RECORDINGS -> !log.recordingPath.isNullOrBlank() && File(log.recordingPath).exists()
                CallHistoryFilter.MISSED -> log.direction == "MISSED"
                CallHistoryFilter.INCOMING -> log.direction == "INCOMING"
                CallHistoryFilter.OUTGOING -> log.direction == "OUTGOING"
                CallHistoryFilter.REJECTED -> log.direction == "REJECTED"
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                log.displayName.lowercase().contains(q) ||
                log.number.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    val filteredCdrs = remember(recentCdrs, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) recentCdrs
        else recentCdrs.filter {
            it.source.lowercase().contains(q) ||
                it.destination.lowercase().contains(q) ||
                it.callId.lowercase().contains(q) ||
                it.disposition.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Live Balance summary card
        item {
            AccountLiveBalanceCard(
                accountConfig = accountConfig,
                registrationState = registrationState,
                balance = liveBalance,
                cdrCount = recentCdrs.size,
                onRegister = onRegister,
                onPing = onPing,
                onTopUp = openRecharge,
                onEdit = onEditAccount,
                onDelete = onDeleteAccount,
                onSync = onSync,
                isSyncing = isSyncing
            )
        }

        // Recent CDR table card (Recharge Balance lives exclusively in Settings)
        item {
            RecentCdrTableCard(
                domain = portalHost,
                currencySymbol = accountConfig.balanceCurrency.ifBlank { "৳" },
                cdrs = filteredCdrs,
                onCall = onCall,
                onSync = onSync,
                isSyncing = isSyncing
            )
        }

        // Recents / Call History Filter Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(CallHistoryFilter.entries.filter { it != CallHistoryFilter.CDR }) { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { onFilterChange(f) },
                            label = { Text(f.label) },
                            modifier = Modifier.testTag("recents_filter_${f.name.lowercase()}")
                        )
                    }
                }
                if (callHistory.isNotEmpty()) {
                    IconButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.testTag("recents_clear_all_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear all call history")
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("No local call logs yet", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Incoming, outgoing, missed & rejected SIP calls appear here immediately.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { entry ->
                CallHistoryRow(
                    entry = entry,
                    isPlaying = !entry.recordingPath.isNullOrBlank() && playingRecordingPath == entry.recordingPath,
                    onTogglePlayRecording = { entry.recordingPath?.let(onTogglePlaybackRecording) },
                    onCall = { onCall(entry.number) },
                    onDelete = { onDeleteItem(entry.id) },
                    onBlock = { onBlockNumber(entry.number, entry.displayName) },
                    onReportSpam = { onReportSpam(entry.number, "Spam / Robocall") }
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear call history?") },
            text = { Text("This removes all saved incoming, outgoing, rejected, and missed calls from Dial Sip.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearAll()
                }) { Text("Clear all", color = CallRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CallHistoryRow(
    entry: CallLogEntity,
    isPlaying: Boolean,
    onTogglePlayRecording: () -> Unit,
    onCall: () -> Unit,
    onDelete: () -> Unit,
    onBlock: () -> Unit,
    onReportSpam: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isMissed = entry.direction == "MISSED"
    val isRejected = entry.direction == "REJECTED"
    val hasRecording = !entry.recordingPath.isNullOrBlank() && File(entry.recordingPath).exists()

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onCall)
            .testTag("call_log_row_${entry.id}")
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatar(
                name = entry.displayName,
                size = 44.dp,
                isSpam = entry.isSpam
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isMissed) FontWeight.Bold else FontWeight.Medium,
                    color = if (isMissed || entry.isSpam) CallRed else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (dirIcon, dirTint) = when (entry.direction) {
                        "OUTGOING" -> Icons.AutoMirrored.Rounded.CallMade to CallGreen
                        "INCOMING" -> Icons.AutoMirrored.Rounded.CallReceived to MaterialTheme.colorScheme.primary
                        "MISSED" -> Icons.AutoMirrored.Rounded.CallMissed to CallRed
                        else -> Icons.Rounded.Block to CallRed
                    }
                    Icon(dirIcon, contentDescription = entry.direction, tint = dirTint, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = buildString {
                            append(entry.number)
                            append(" • ")
                            append(formatCallTime(entry.timestampMs))
                            if (entry.durationSec > 0) append(" (${formatDuration(entry.durationSec)})")
                            else if (isRejected) append(" • Rejected")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (hasRecording) {
                IconButton(onClick = onTogglePlayRecording) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause recording" else "Play recording",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onCall) {
                Icon(Icons.Rounded.Call, contentDescription = "Call back ${entry.number}", tint = CallGreen)
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Call options")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Block number") },
                        leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                        onClick = { menuExpanded = false; onBlock() }
                    )
                    DropdownMenuItem(
                        text = { Text("Report spam") },
                        leadingIcon = { Icon(Icons.Rounded.Report, contentDescription = null) },
                        onClick = { menuExpanded = false; onReportSpam() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete entry") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}
