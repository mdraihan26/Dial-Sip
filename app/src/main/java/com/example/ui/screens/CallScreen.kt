package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.IncomingCallGesture
import com.example.data.TtyMode
import com.example.sip.AudioRoute
import com.example.sip.NetworkTier
import com.example.sip.SipCallSession
import com.example.sip.SipCallState
import com.example.ui.components.formatDuration
import com.example.ui.theme.CallGreenBright
import com.example.ui.theme.CallRed
import com.example.ui.theme.CallScreenAccent
import com.example.ui.theme.CallScreenBottom
import com.example.ui.theme.CallScreenTop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CallScreen(
    call: SipCallSession,
    waitingCall: SipCallSession?,
    networkTier: NetworkTier,
    availableRoutes: List<AudioRoute>,
    isNearEar: Boolean,
    recordConsentAccepted: Boolean,
    incomingCallGesture: IncomingCallGesture = IncomingCallGesture.HORIZONTAL_SWIPE,
    callingCardPhotoUri: String? = null,
    rttCallEnabled: Boolean = false,
    ttyMode: TtyMode = TtyMode.OFF,
    onAnswer: () -> Unit,
    onHangupOrReject: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: () -> Unit,
    onSelectAudioRoute: (AudioRoute) -> Unit,
    onSendDtmf: (Char) -> Unit,
    onTransfer: (String) -> Unit,
    onToggleRecording: (acceptedConsent: Boolean) -> Unit,
    onAnswerWaiting: () -> Unit,
    onDeclineWaiting: () -> Unit
) {
    var elapsedSec by remember(call.callId, call.connectedAtMs) { mutableIntStateOf(0) }
    var showDtmfPad by remember { mutableStateOf(false) }
    var showRouteSheet by remember { mutableStateOf(false) }
    var showTransferDialog by remember { mutableStateOf(false) }
    var showConferenceInfo by remember { mutableStateOf(false) }
    var showRecordConsent by remember { mutableStateOf(false) }
    var transferTarget by remember { mutableStateOf("") }
    var dtmfBuffer by remember { mutableStateOf("") }

    LaunchedEffect(call.connectedAtMs, call.state) {
        val connectedAt = call.connectedAtMs
        while (connectedAt != null && call.isLive) {
            elapsedSec = ((System.currentTimeMillis() - connectedAt) / 1000L).toInt().coerceAtLeast(0)
            delay(1000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(CallScreenTop, CallScreenBottom, Color(0xFF071322))
                )
            )
    ) {
        if (!callingCardPhotoUri.isNullOrBlank()) {
            AsyncImage(
                model = callingCardPhotoUri,
                contentDescription = call.remoteDisplayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.55f),
                                Color.Black.copy(alpha = 0.25f),
                                Color.Black.copy(alpha = 0.78f)
                            )
                        )
                    )
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Call Waiting banner when 2nd incoming INVITE arrives
            AnimatedVisibility(visible = waitingCall != null) {
                waitingCall?.let { waiting ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Call waiting",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CallGreenBright
                                )
                                Text(
                                    text = "${waiting.remoteDisplayName} (${waiting.remoteNumber})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = onDeclineWaiting) {
                                Text("Decline", color = Color(0xFFFCA5A5))
                            }
                            TextButton(onClick = onAnswerWaiting) {
                                Text("Hold & Answer", color = CallGreenBright)
                            }
                        }
                    }
                }
            }

            // Network, Codec & RTT/TTY status pill
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.12f)
            ) {
                val accessTag = buildString {
                    if (rttCallEnabled) append(" • RTT")
                    if (ttyMode != TtyMode.OFF) append(" • ${ttyMode.label}")
                }
                Text(
                    text = "${call.activeCodec} • ${networkTier.label}" +
                        (if (call.state == SipCallState.ACTIVE) " • ${call.jitterMs}ms" else "") +
                        accessTag,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            Spacer(Modifier.height(28.dp))

            // Animated ripple avatar
            val pulseTransition = rememberInfiniteTransition(label = "ring_pulse")
            val pulseScale by pulseTransition.animateFloat(
                initialValue = 1f,
                targetValue = if (call.isRinging) 1.24f else 1.04f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "pulse_scale"
            )
            Box(contentAlignment = Alignment.Center) {
                if (call.isRinging || call.state == SipCallState.DIALING) {
                    Box(
                        modifier = Modifier
                            .size(118.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(Color(0xFF3B82F6).copy(alpha = 0.18f))
                    )
                }
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(CircleShape)
                        .background(CallScreenAccent),
                    contentAlignment = Alignment.Center
                ) {
                    val initials = call.remoteDisplayName.trim()
                        .split(Regex("\\s+"))
                        .take(2)
                        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                        .joinToString("")
                        .ifEmpty { "S" }
                    Text(
                        text = initials,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            if (call.isSpamFlagged) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = CallRed.copy(alpha = 0.25f),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = Color(0xFFFCA5A5), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reported spam caller", style = MaterialTheme.typography.labelMedium, color = Color(0xFFFCA5A5))
                    }
                }
            }

            Text(
                text = call.remoteDisplayName,
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = call.remoteNumber,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.72f)
            )
            Spacer(Modifier.height(8.dp))
            val statusText = when (call.state) {
                SipCallState.INCOMING_RINGING -> "Incoming SIP call…"
                SipCallState.OUTGOING_RINGING -> "Ringing…"
                SipCallState.DIALING -> "Dialing via amarip.net…"
                SipCallState.CONNECTING -> "Connecting audio…"
                SipCallState.ON_HOLD -> "On hold • ${formatDuration(elapsedSec)}"
                SipCallState.TRANSFERRING -> call.statusNote ?: "Transferring…"
                SipCallState.ACTIVE -> formatDuration(elapsedSec)
                else -> call.statusNote ?: "Ended"
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.titleMedium,
                color = if (call.state == SipCallState.ON_HOLD) Color(0xFFFBBF24) else CallGreenBright,
                modifier = Modifier.testTag("call_status_text")
            )

            Spacer(Modifier.weight(1f))

            if (call.state == SipCallState.INCOMING_RINGING) {
                val infiniteTransition = rememberInfiniteTransition(label = "ring_pulse")
                val scale by infiniteTransition.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.12f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(700, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "btn_scale"
                )
                if (incomingCallGesture == IncomingCallGesture.HORIZONTAL_SWIPE) {
                    HorizontalSwipeAnswerBar(
                        pulseScale = scale,
                        onAnswer = onAnswer,
                        onDecline = onHangupOrReject
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 28.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                onClick = onHangupOrReject,
                                shape = CircleShape,
                                color = CallRed,
                                modifier = Modifier
                                    .size(72.dp)
                                    .scale(scale)
                                    .testTag("incoming_decline_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.CallEnd,
                                        contentDescription = stringResource(R.string.cd_decline_call),
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Decline", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                onClick = onAnswer,
                                shape = CircleShape,
                                color = CallGreenBright,
                                modifier = Modifier
                                    .size(72.dp)
                                    .scale(scale)
                                    .testTag("incoming_answer_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.Call,
                                        contentDescription = stringResource(R.string.cd_answer_call),
                                        tint = Color(0xFF052E16),
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Answer", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                // Active / Outgoing Call Controls
                AnimatedVisibility(visible = showDtmfPad) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (dtmfBuffer.isNotEmpty()) {
                            Text(
                                text = dtmfBuffer,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        val rows = listOf(listOf('1', '2', '3'), listOf('4', '5', '6'), listOf('7', '8', '9'), listOf('*', '0', '#'))
                        rows.forEach { r ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                r.forEach { ch ->
                                    Surface(
                                        onClick = {
                                            dtmfBuffer += ch
                                            onSendDtmf(ch)
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        color = Color.White.copy(alpha = 0.14f),
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(ch.toString(), color = Color.White, style = MaterialTheme.typography.titleLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color.White.copy(alpha = 0.09f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 16.dp, horizontal = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            CallControlButton(
                                icon = if (call.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                label = if (call.isMuted) "Unmute" else "Mute",
                                active = call.isMuted,
                                onClick = onToggleMute,
                                tag = "call_mute_button"
                            )
                            CallControlButton(
                                icon = Icons.Rounded.Dialpad,
                                label = "Keypad",
                                active = showDtmfPad,
                                onClick = { showDtmfPad = !showDtmfPad },
                                tag = "call_keypad_button"
                            )
                            CallControlButton(
                                icon = when (call.audioRoute) {
                                    AudioRoute.SPEAKER -> Icons.Rounded.VolumeUp
                                    AudioRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
                                    AudioRoute.EARPIECE -> Icons.Rounded.Hearing
                                },
                                label = call.audioRoute.label,
                                active = call.audioRoute != AudioRoute.EARPIECE,
                                onClick = {
                                    if (availableRoutes.size > 2) showRouteSheet = true
                                    else onSelectAudioRoute(
                                        if (call.audioRoute == AudioRoute.SPEAKER) AudioRoute.EARPIECE else AudioRoute.SPEAKER
                                    )
                                },
                                tag = "call_audio_button"
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            CallControlButton(
                                icon = if (call.isOnHold) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                label = if (call.isOnHold) "Resume" else "Hold",
                                active = call.isOnHold,
                                onClick = onToggleHold,
                                tag = "call_hold_button"
                            )
                            CallControlButton(
                                icon = Icons.Rounded.Forward,
                                label = "Transfer",
                                active = call.state == SipCallState.TRANSFERRING,
                                onClick = { showTransferDialog = true },
                                tag = "call_transfer_button"
                            )
                            CallControlButton(
                                icon = Icons.Rounded.FiberManualRecord,
                                label = if (call.isRecording) "Recording" else "Record",
                                active = call.isRecording,
                                activeColor = CallRed,
                                onClick = {
                                    if (!call.isRecording && !recordConsentAccepted) {
                                        showRecordConsent = true
                                    } else {
                                        onToggleRecording(recordConsentAccepted)
                                    }
                                },
                                tag = "call_record_button"
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { showConferenceInfo = true }) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("3-Way Conference", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
                }

                Spacer(Modifier.height(12.dp))
                Surface(
                    onClick = onHangupOrReject,
                    shape = CircleShape,
                    color = CallRed,
                    modifier = Modifier
                        .size(72.dp)
                        .testTag("active_hangup_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.cd_end_call),
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // Proximity screen-off safety overlay while near ear
        if (isNearEar && call.audioRoute == AudioRoute.EARPIECE && call.isLive && !call.isRinging) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }
    }

    if (showRouteSheet) {
        AlertDialog(
            onDismissRequest = { showRouteSheet = false },
            title = { Text("Audio Output") },
            text = {
                Column {
                    availableRoutes.forEach { route ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectAudioRoute(route)
                                    showRouteSheet = false
                                }
                                .padding(vertical = 14.dp, horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                when (route) {
                                    AudioRoute.SPEAKER -> Icons.Rounded.VolumeUp
                                    AudioRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
                                    AudioRoute.EARPIECE -> Icons.Rounded.Hearing
                                },
                                contentDescription = null
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(route.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRouteSheet = false }) { Text("Close") }
            }
        )
    }

    if (showTransferDialog) {
        AlertDialog(
            onDismissRequest = { showTransferDialog = false },
            title = { Text("Transfer Call (SIP REFER)") },
            text = {
                Column {
                    Text(
                        "Uses SIP REFER. Requires support from the amarip.net SIP server.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = transferTarget,
                        onValueChange = { transferTarget = it },
                        label = { Text("Extension or SIP URI") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onTransfer(transferTarget)
                    transferTarget = ""
                    showTransferDialog = false
                }) { Text("Transfer") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showTransferDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showConferenceInfo) {
        AlertDialog(
            onDismissRequest = { showConferenceInfo = false },
            title = { Text("3-Way Conference") },
            text = {
                Text(
                    "Dial Sip supports call waiting and holding a second line via SIP re-INVITE. Full 3-way conference bridging requires conference server support (e.g., Asterisk/FreeSWITCH ConfBridge) on amarip.net.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { showConferenceInfo = false }) { Text("OK") }
            }
        )
    }

    if (showRecordConsent) {
        AlertDialog(
            onDismissRequest = { showRecordConsent = false },
            title = { Text(stringResource(R.string.record_consent_title)) },
            text = { Text(stringResource(R.string.record_consent_body)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = CallRed),
                    onClick = {
                        showRecordConsent = false
                        onToggleRecording(true)
                    }
                ) { Text("I Consent & Record") }
            },
            dismissButton = {
                TextButton(onClick = { showRecordConsent = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HorizontalSwipeAnswerBar(
    pulseScale: Float,
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }
    val density = LocalDensity.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Swipe left to decline  •  Swipe right to answer",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.78f),
            modifier = Modifier.padding(bottom = 14.dp)
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(41.dp))
                .background(Color.White.copy(alpha = 0.14f))
                .testTag("incoming_swipe_gesture_bar"),
            contentAlignment = Alignment.Center
        ) {
            val maxDragPx = with(density) { (maxWidth - 88.dp).toPx() / 2f }.coerceAtLeast(80f)
            val thresholdPx = maxDragPx * 0.72f
            val progress = (dragX.value / maxDragPx).coerceIn(-1f, 1f)

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    onClick = onDecline,
                    shape = CircleShape,
                    color = CallRed.copy(alpha = (0.35f + (-progress).coerceAtLeast(0f) * 0.65f)),
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("incoming_decline_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.cd_decline_call),
                            tint = Color.White
                        )
                    }
                }
                Surface(
                    onClick = onAnswer,
                    shape = CircleShape,
                    color = CallGreenBright.copy(alpha = (0.35f + progress.coerceAtLeast(0f) * 0.65f)),
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("incoming_answer_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Call,
                            contentDescription = stringResource(R.string.cd_answer_call),
                            tint = Color(0xFF052E16)
                        )
                    }
                }
            }

            val thumbBg = when {
                progress > 0.25f -> CallGreenBright
                progress < -0.25f -> CallRed
                else -> Color.White
            }
            val thumbTint = when {
                progress < -0.25f -> Color.White
                else -> CallScreenTop
            }
            Surface(
                shape = CircleShape,
                color = thumbBg,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset(dragX.value.roundToInt(), 0) }
                    .size(68.dp)
                    .scale(if (dragX.value == 0f) pulseScale else 1.08f)
                    .pointerInput(maxDragPx) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                when {
                                    dragX.value >= thresholdPx -> onAnswer()
                                    dragX.value <= -thresholdPx -> onDecline()
                                    else -> scope.launch {
                                        dragX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    dragX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                }
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                dragX.snapTo((dragX.value + dragAmount).coerceIn(-maxDragPx, maxDragPx))
                            }
                        }
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (progress < -0.25f) Icons.Rounded.CallEnd else Icons.Rounded.Call,
                        contentDescription = null,
                        tint = thumbTint,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = Color.White,
    onClick: () -> Unit,
    tag: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(84.dp)) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(22.dp),
            color = if (active) activeColor else Color.White.copy(alpha = 0.14f),
            modifier = Modifier
                .size(58.dp)
                .testTag(tag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active && activeColor == Color.White) CallScreenTop else Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
