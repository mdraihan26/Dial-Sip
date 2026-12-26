package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.sip.SipAccountConfig
import com.example.sip.SipCodec
import com.example.sip.SipTransport
import com.example.ui.theme.CallGreen

enum class CodecMode(val label: String, val fullLabel: String) {
    AUTO("Auto", "Auto"),
    PCMU("PCMU", "PCMU (G.711u)"),
    PCMA("PCMA", "PCMA (G.711a)")
}

fun codecModeOf(config: SipAccountConfig): CodecMode {
    return when {
        config.autoCodecByNetwork -> CodecMode.AUTO
        config.enabledCodecs.firstOrNull() == SipCodec.PCMA -> CodecMode.PCMA
        config.enabledCodecs.firstOrNull() == SipCodec.PCMU -> CodecMode.PCMU
        else -> CodecMode.AUTO
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSipAccountSheet(
    initialConfig: SipAccountConfig,
    onDismiss: () -> Unit,
    onSave: (SipAccountConfig) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var accountName by remember(initialConfig) { mutableStateOf(initialConfig.displayName) }
    var username by remember(initialConfig) { mutableStateOf(initialConfig.username) }
    var domain by remember(initialConfig) { mutableStateOf(initialConfig.domain) }
    var port by remember(initialConfig) { mutableStateOf(initialConfig.port.ifBlank { "5060" }) }
    var password by remember(initialConfig) { mutableStateOf(initialConfig.password) }
    var passwordVisible by remember { mutableStateOf(false) }
    var transport by remember(initialConfig) {
        mutableStateOf(
            if (initialConfig.transport == SipTransport.TLS) SipTransport.AUTO else initialConfig.transport
        )
    }
    var codecMode by remember(initialConfig) { mutableStateOf(codecModeOf(initialConfig)) }
    var balanceText by remember(initialConfig) {
        mutableStateOf(initialConfig.initialBalanceText.ifBlank { "0.00" })
    }
    var rateText by remember(initialConfig) {
        mutableStateOf(String.format("%.2f", initialConfig.ratePerMinute.takeIf { it > 0 } ?: 0.30))
    }
    var useAsActive by remember(initialConfig) { mutableStateOf(initialConfig.isActiveAccount) }

    val portNum = port.trim().ifBlank { "5060" }.toIntOrNull()
    val canSave = username.trim().isNotEmpty() &&
        domain.trim().isNotEmpty() &&
        portNum != null && portNum in 1..65535

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (initialConfig.username.isBlank()) "Add SIP Account" else "Edit SIP Account",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Credentials are stored strictly locally. Balance, call rate & Recent CDR sync automatically from your SIP domain.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = accountName,
                onValueChange = { accountName = it },
                label = { Text("Account Name (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("sheet_account_name")
            )

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("SIP Username / Extension *") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("sheet_sip_username")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("Domain / Server *") },
                    placeholder = { Text("amarip.net") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("sheet_sip_domain")
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.width(104.dp).testTag("sheet_sip_port")
                )
            }

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("SIP Password") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle password visibility"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("sheet_sip_password")
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Transport",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(SipTransport.AUTO, SipTransport.UDP, SipTransport.TCP).forEach { t ->
                        val selected = transport == t
                        SheetChoicePill(
                            label = if (t == SipTransport.AUTO) "Auto" else t.sipValue,
                            selected = selected,
                            selectedBg = MaterialTheme.colorScheme.primaryContainer,
                            selectedFg = MaterialTheme.colorScheme.onPrimaryContainer,
                            tag = "sheet_transport_${t.sipValue.lowercase()}",
                            onClick = { transport = t }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Codec",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CodecMode.entries.forEach { mode ->
                        val selected = codecMode == mode
                        SheetChoicePill(
                            label = mode.label,
                            selected = selected,
                            selectedBg = CallGreen,
                            selectedFg = Color.White,
                            tag = "sheet_codec_${mode.name.lowercase()}",
                            onClick = { codecMode = mode }
                        )
                    }
                }
                Text(
                    text = "Auto mode selects the working UDP/TCP transport and server-accepted codec automatically so your account stays Online.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { balanceText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Balance (${initialConfig.balanceCurrency.ifBlank { "৳" }})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("sheet_balance")
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Rate / min") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("sheet_rate")
                )
            }

            Text(
                text = "Balance, call rate & Recent CDR auto-sync directly using your domain, username & password.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Use as active calling account",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = useAsActive,
                    onCheckedChange = { useAsActive = it },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = CallGreen
                    ),
                    modifier = Modifier.testTag("sheet_active_switch")
                )
            }

            Spacer(Modifier.height(2.dp))

            Button(
                onClick = {
                    val codecs = when (codecMode) {
                        CodecMode.AUTO -> listOf(SipCodec.PCMU, SipCodec.PCMA)
                        CodecMode.PCMU -> listOf(SipCodec.PCMU, SipCodec.PCMA)
                        CodecMode.PCMA -> listOf(SipCodec.PCMA, SipCodec.PCMU)
                    }
                    onSave(
                        initialConfig.copy(
                            displayName = accountName.trim(),
                            username = username.trim(),
                            domain = domain.trim(),
                            serverHost = "",
                            port = port.trim().ifBlank { "5060" },
                            password = password,
                            transport = transport,
                            enabledCodecs = codecs,
                            autoCodecByNetwork = codecMode == CodecMode.AUTO,
                            lowBandwidthMode = true,
                            initialBalanceText = balanceText.trim(),
                            ratePerMinute = rateText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.30,
                            isActiveAccount = useAsActive
                        )
                    )
                },
                enabled = canSave,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("sheet_save_button")
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun SheetChoicePill(
    label: String,
    selected: Boolean,
    selectedBg: Color,
    selectedFg: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) selectedBg else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) selectedFg else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}
