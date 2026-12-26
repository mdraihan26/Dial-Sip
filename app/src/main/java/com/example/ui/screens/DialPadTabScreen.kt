package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.LocalContactEntity
import com.example.sip.T9Search
import com.example.ui.components.ContactAvatar
import com.example.ui.theme.CallGreen

private data class GoogleDialKey(val digit: String, val letters: String, val longPress: String? = null)

private val googleDialRows = listOf(
    listOf(GoogleDialKey("1", ""), GoogleDialKey("2", "ABC"), GoogleDialKey("3", "DEF")),
    listOf(GoogleDialKey("4", "GHI"), GoogleDialKey("5", "JKL"), GoogleDialKey("6", "MNO")),
    listOf(GoogleDialKey("7", "PQRS"), GoogleDialKey("8", "TUV"), GoogleDialKey("9", "WXYZ")),
    listOf(GoogleDialKey("*", ""), GoogleDialKey("0", "+", longPress = "+"), GoogleDialKey("#", ""))
)

/**
 * Clean, spacious Google Phone-style Dialpad tab.
 * Shows live T9 matches above a minimalist number readout, rounded pill keys, and centered Call button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialPadTabScreen(
    input: String,
    contacts: List<LocalContactEntity>,
    onAppend: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onSetInput: (String) -> Unit,
    onCall: (String) -> Unit,
    contentPadding: PaddingValues
) {
    val haptics = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current

    val t9Matches = remember(input, contacts) {
        if (input.isBlank()) emptyList()
        else contacts.filter { T9Search.matches(input, it.name, it.number) }.take(4)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = 20.dp,
                end = 20.dp,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 14.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Upper T9 results area (expands cleanly like Google Phone)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (t9Matches.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(t9Matches, key = { it.id }) { contact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSetInput(contact.number) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(name = contact.name, photoUri = contact.photoUri, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = contact.number,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onCall(contact.number) }) {
                                Icon(Icons.Rounded.Call, contentDescription = "Call ${contact.name}", tint = CallGreen)
                            }
                        }
                    }
                }
            }
        }

        // Clean Google Phone number readout bar
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (input.isEmpty()) {
                    IconButton(
                        onClick = {
                            clipboard.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { onSetInput(it) }
                        },
                        modifier = Modifier.testTag("dialpad_paste_button")
                    ) {
                        Icon(
                            Icons.Rounded.ContentPaste,
                            contentDescription = "Paste number",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = input,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = when {
                            input.length > 15 -> 24.sp
                            input.length > 11 -> 30.sp
                            else -> 38.sp
                        },
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("dialpad_number_display")
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        enabled = input.isNotEmpty(),
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onBackspace()
                        },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onClear()
                        }
                    )
                    .testTag("dialpad_backspace_button"),
                contentAlignment = Alignment.Center
            ) {
                if (input.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = stringResource(R.string.cd_backspace),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Google Phone Material You rounded-pill keypad
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            googleDialRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    row.forEach { key ->
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(68.dp)
                                .clip(RoundedCornerShape(34.dp))
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(bounded = true),
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onAppend(key.digit)
                                    },
                                    onLongClick = key.longPress?.let { lp ->
                                        {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onAppend(lp)
                                        }
                                    }
                                )
                                .testTag("dial_key_${key.digit}"),
                            shape = RoundedCornerShape(34.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = key.digit,
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (key.letters.isNotEmpty()) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = key.letters,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        letterSpacing = 0.8.sp,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Signature centered Google Phone Call button
        Button(
            onClick = { onCall(input) },
            enabled = input.isNotBlank(),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = CallGreen,
                contentColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            modifier = Modifier
                .height(64.dp)
                .width(122.dp)
                .testTag("dialpad_call_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Call,
                contentDescription = stringResource(R.string.cd_call),
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Call", style = MaterialTheme.typography.titleMedium)
        }
    }
}
