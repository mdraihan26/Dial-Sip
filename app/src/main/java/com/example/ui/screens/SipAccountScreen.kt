package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sip.RegistrationPhase
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.sip.SipTransport
import com.example.ui.components.SipStatusPill
import com.example.ui.theme.CallRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SipAccountScreen(
    initialConfig: SipAccountConfig,
    registrationState: SipRegistrationState,
    onSaveAndRegister: (SipAccountConfig) -> Unit,
    onDisconnect: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var username by remember(initialConfig) { mutableStateOf(initialConfig.username) }
    var password by remember(initialConfig) { mutableStateOf(initialConfig.password) }
    var domain by remember(initialConfig) { mutableStateOf(initialConfig.domain.ifBlank { "amarip.net" }) }
    var serverHost by remember(initialConfig) { mutableStateOf(initialConfig.serverHost) }
    var port by remember(initialConfig) { mutableStateOf(initialConfig.port) }
    var transport by remember(initialConfig) { mutableStateOf(initialConfig.transport) }
    var displayName by remember(initialConfig) { mutableStateOf(initialConfig.displayName) }
    var authUsername by remember(initialConfig) { mutableStateOf(initialConfig.authUsername) }
    var expiryText by remember(initialConfig) { mutableStateOf(initialConfig.registrationExpirySec.toString()) }
    var keepAliveText by remember(initialConfig) { mutableStateOf(initialConfig.keepAliveIntervalSec.toString()) }
    var lowBandwidth by remember(initialConfig) { mutableStateOf(initialConfig.lowBandwidthMode) }
    var passwordVisible by remember { mutableStateOf(false) }

    val portValid = port.trim().toIntOrNull()?.let { it in 1..65535 } == true
    val canSave = username.isNotBlank() && password.isNotEmpty() && domain.isNotBlank() && portValid

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SIP Account") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("account_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                actions = {
                    SipStatusPill(
                        state = registrationState,
                        onClick = {},
                        modifier = Modifier.padding(end = 12.dp)
                    )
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
                bottom = innerPadding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = registrationState.statusMessage,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Credentials are encrypted with Android Keystore AES-256-GCM and never written to logs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("SIP Username / Extension *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_username_input")
                )
            }
            item {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("SIP Password *") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle password visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("sip_password_input")
                )
            }
            item {
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it },
                    label = { Text("SIP Domain *") },
                    placeholder = { Text("amarip.net") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_domain_input")
                )
            }
            item {
                OutlinedTextField(
                    value = serverHost,
                    onValueChange = { serverHost = it },
                    label = { Text("SIP Server / Outbound Proxy (optional)") },
                    supportingText = { Text("Leave blank to connect to your SIP domain directly.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_server_input")
                )
            }
            item {
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                    label = { Text("SIP Port *") },
                    placeholder = { Text("Enter port from your provider") },
                    supportingText = {
                        Text(
                            if (port.isNotEmpty() && !portValid) "Port must be between 1 and 65535"
                            else "Standard SIP ports are typically 5060 (UDP/TCP) or 5061 (TLS) — verify with amarip.net."
                        )
                    },
                    isError = port.isNotEmpty() && !portValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sip_port_input")
                )
            }

            item {
                Text("Transport Protocol", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SipTransport.entries.forEach { t ->
                        FilterChip(
                            selected = transport == t,
                            onClick = { transport = t },
                            label = { Text(t.sipValue) },
                            modifier = Modifier.testTag("transport_chip_${t.sipValue.lowercase()}")
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = authUsername,
                    onValueChange = { authUsername = it },
                    label = { Text("Auth Username (optional)") },
                    supportingText = { Text("Only fill if different from SIP username.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = expiryText,
                        onValueChange = { expiryText = it.filter { c -> c.isDigit() } },
                        label = { Text("Expiry (sec)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = keepAliveText,
                        onValueChange = { keepAliveText = it.filter { c -> c.isDigit() } },
                        label = { Text("Keep-alive (sec)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Low-bandwidth 2G optimization", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Extends REGISTER expiry & shortens NAT keep-alives to keep slow connections online.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = lowBandwidth, onCheckedChange = { lowBandwidth = it })
                    }
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = {
                        onSaveAndRegister(
                            initialConfig.copy(
                                username = username.trim(),
                                password = password,
                                domain = domain.trim(),
                                serverHost = serverHost.trim(),
                                port = port.trim(),
                                transport = transport,
                                displayName = displayName.trim(),
                                authUsername = authUsername.trim(),
                                registrationExpirySec = expiryText.toIntOrNull()?.coerceIn(60, 3600) ?: 120,
                                keepAliveIntervalSec = keepAliveText.toIntOrNull()?.coerceIn(10, 60) ?: 25,
                                lowBandwidthMode = lowBandwidth
                            )
                        )
                    },
                    enabled = canSave,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("sip_save_connect_button")
                ) {
                    Text("Save & Connect")
                }
            }

            if (registrationState.phase != RegistrationPhase.UNCONFIGURED) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Disconnect")
                        }
                        OutlinedButton(
                            onClick = onClear,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CallRed),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Remove Account")
                        }
                    }
                }
            }
        }
    }
}
