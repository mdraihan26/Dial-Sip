package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.BlockedNumberEntity
import com.example.data.CallLogEntity
import com.example.data.SpamReportEntity
import com.example.sip.LogLevel
import com.example.sip.NetworkTier
import com.example.sip.SipDiagnosticEntry
import com.example.sip.SipRegistrationState
import com.example.ui.components.formatDuration
import com.example.ui.theme.CallAmber
import com.example.ui.theme.CallGreen
import com.example.ui.theme.CallRed
import com.example.ui.theme.JetBrainsMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    registrationState: SipRegistrationState,
    networkTier: NetworkTier,
    logs: List<SipDiagnosticEntry>,
    onReconnect: () -> Unit,
    onPing: () -> Unit,
    onClearLogs: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Network & SIP Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                actions = {
                    IconButton(onClick = onClearLogs) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear logs")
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
                bottom = innerPadding.calculateBottomPadding() + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Live Connection Telemetry", style = MaterialTheme.typography.titleMedium)
                        DiagLine("Registration", registrationState.phase.name)
                        DiagLine("Endpoint", registrationState.activeEndpoint.ifBlank { "Not connected" })
                        DiagLine("Transport", registrationState.activeTransport?.sipValue ?: "—")
                        DiagLine("Network Tier", networkTier.label)
                        DiagLine("SIP Response", registrationState.lastResponseCode?.toString() ?: "—")
                        DiagLine("OPTIONS RTT", registrationState.rttMs?.let { "${it} ms" } ?: "—")
                        DiagLine("Next Refresh", registrationState.nextRefreshInSec?.let { "${it}s" } ?: "—")
                        DiagLine("Reconnect Tries", registrationState.reconnectAttempt.toString())
                        registrationState.lastError?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = CallRed)
                        }
                    }
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onReconnect,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).testTag("diag_reconnect_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Re-register")
                    }
                    OutlinedButton(
                        onClick = onPing,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).testTag("diag_ping_button")
                    ) {
                        Text("OPTIONS Ping")
                    }
                }
            }

            item {
                Text(
                    text = "Redacted SIP Signaling Log (passwords hidden)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (logs.isEmpty()) {
                item {
                    Text(
                        "No SIP events logged yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(logs.reversed(), key = { it.id }) { entry ->
                    val color = when (entry.level) {
                        LogLevel.ERROR -> CallRed
                        LogLevel.WARN -> CallAmber
                        LogLevel.TX -> MaterialTheme.colorScheme.primary
                        LogLevel.RX -> CallGreen
                        LogLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "${timeFmt.format(Date(entry.timestampMs))} [${entry.level.name}] ${entry.tag}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = color,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontSize = 11.5.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallStatisticsScreen(
    callHistory: List<CallLogEntity>,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val incoming = callHistory.count { it.direction == "INCOMING" }
    val outgoing = callHistory.count { it.direction == "OUTGOING" }
    val missed = callHistory.count { it.direction == "MISSED" }
    val rejected = callHistory.count { it.direction == "REJECTED" }
    val totalDuration = callHistory.sumOf { it.durationSec }
    val answeredCount = callHistory.count { it.durationSec > 0 }
    val avgDuration = if (answeredCount > 0) totalDuration / answeredCount else 0

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Call Statistics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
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
                bottom = innerPadding.calculateBottomPadding() + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Total Calls", callHistory.size.toString(), Modifier.weight(1f))
                    StatCard("Talk Time", formatDuration(totalDuration), Modifier.weight(1f))
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Avg Duration", formatDuration(avgDuration), Modifier.weight(1f))
                    StatCard("Missed", missed.toString(), Modifier.weight(1f))
                }
            }
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("Call Breakdown", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(16.dp))
                        val bars = listOf(
                            Triple("Incoming", incoming, MaterialTheme.colorScheme.primary),
                            Triple("Outgoing", outgoing, CallGreen),
                            Triple("Missed", missed, CallRed),
                            Triple("Rejected", rejected, CallAmber)
                        )
                        val maxVal = (bars.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                        ) {
                            val slotW = size.width / bars.size
                            val barW = slotW * 0.52f
                            bars.forEachIndexed { idx, (_, value, color) ->
                                val ratio = value.toFloat() / maxVal.toFloat()
                                val barH = (size.height - 16.dp.toPx()) * ratio
                                val left = idx * slotW + (slotW - barW) / 2f
                                val top = size.height - barH
                                drawRoundRect(
                                    color = Color(0xFFE2E8F0).copy(alpha = 0.25f),
                                    topLeft = Offset(left, 8.dp.toPx()),
                                    size = Size(barW, size.height - 8.dp.toPx()),
                                    cornerRadius = CornerRadius(12f, 12f)
                                )
                                if (value > 0) {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(left, top),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(12f, 12f)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            bars.forEach { (label, count, _) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(count.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedSpamScreen(
    blocked: List<BlockedNumberEntity>,
    reports: List<SpamReportEntity>,
    spamWarningEnabled: Boolean,
    onToggleSpamWarning: (Boolean) -> Unit,
    onBlock: (String) -> Unit,
    onUnblock: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var newNumber by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Blocked & Spam") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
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
                bottom = innerPadding.calculateBottomPadding() + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Spam caller warnings", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Flag reported spam numbers on incoming calls and auto-reject blocked callers with SIP 603.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = spamWarningEnabled, onCheckedChange = onToggleSpamWarning)
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newNumber,
                        onValueChange = { newNumber = it },
                        label = { Text("Block number or SIP user") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = newNumber.isNotBlank(),
                        onClick = {
                            onBlock(newNumber.trim())
                            newNumber = ""
                        }
                    ) { Text("Block") }
                }
            }
            if (blocked.isEmpty()) {
                item {
                    Text(
                        "No blocked numbers.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(blocked, key = { it.number }) { item ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Block, contentDescription = null, tint = CallRed)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.number, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    item.reason + if (item.label.isNotBlank()) " • ${item.label}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { onUnblock(item.number) }) { Text("Unblock") }
                        }
                    }
                }
            }
            if (reports.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(6.dp))
                    Text("Spam reports submitted locally (${reports.size})", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
