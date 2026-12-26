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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CallLogEntity
import com.example.data.LocalContactEntity
import com.example.sip.T9Search
import com.example.ui.CallHistoryFilter
import com.example.ui.components.ContactAvatar
import com.example.ui.components.formatCallTime
import com.example.ui.components.formatDuration
import com.example.ui.theme.CallGreen
import com.example.ui.theme.CallRed

@Composable
fun RecentsScreen(
    callHistory: List<CallLogEntity>,
    contacts: List<LocalContactEntity> = emptyList(),
    searchQuery: String,
    sortByFirstName: Boolean = true,
    nameFormatFirstNameFirst: Boolean = true,
    filter: CallHistoryFilter,
    onFilterChange: (CallHistoryFilter) -> Unit,
    onCall: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit,
    onBlockNumber: (String, String) -> Unit,
    onReportSpam: (String, String) -> Unit,
    playingRecordingPath: String? = null,
    onTogglePlaybackRecording: (String) -> Unit = {},
    contentPadding: PaddingValues
) {
    var confirmClear by remember { mutableStateOf(false) }

    val matchedContacts = remember(contacts, searchQuery, sortByFirstName) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else contacts
            .filter { T9Search.matches(q, it.name, it.number) }
            .sortedWith(
                compareByDescending<LocalContactEntity> { it.isFavorite }
                    .thenBy { contact ->
                        val parts = contact.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                        if (!sortByFirstName && parts.size > 1) parts.last().lowercase()
                        else contact.name.lowercase()
                    }
            )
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

        if (matchedContacts.isNotEmpty()) {
            item {
                Text(
                    text = "Contacts (${matchedContacts.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
            }
            items(matchedContacts, key = { "contact_${it.id}" }) { contact ->
                val formattedName = remember(contact.name, nameFormatFirstNameFirst) {
                    val parts = contact.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                    if (!nameFormatFirstNameFirst && parts.size > 1) {
                        "${parts.last()}, ${parts.dropLast(1).joinToString(" ")}"
                    } else contact.name
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onCall(contact.number) }
                        .testTag("recents_contact_row_${contact.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ContactAvatar(name = contact.name, photoUri = contact.photoUri, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = formattedName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${contact.number} • ${contact.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onCall(contact.number) }) {
                            Icon(Icons.Rounded.Call, contentDescription = "Call ${contact.name}", tint = CallGreen)
                        }
                    }
                }
            }
            if (filtered.isNotEmpty()) {
                item {
                    Text(
                        text = "Recent calls (${filtered.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
            }
        }

        if (filtered.isEmpty() && matchedContacts.isEmpty()) {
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
                            Text(
                                text = if (searchQuery.isNotBlank()) "No matching contacts or calls" else "No local call logs yet",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (searchQuery.isNotBlank()) {
                                    "Try another name or phone number."
                                } else {
                                    "Incoming, outgoing, missed & rejected SIP calls appear here immediately."
                                },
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
