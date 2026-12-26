package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sip.CdrRecord
import com.example.sip.LiveBalanceState
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationState
import com.example.ui.components.AccountLiveBalanceCard
import com.example.ui.components.RecentCdrTableCard
import com.example.ui.components.RechargeBalanceCard
import com.example.ui.theme.CallRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillingCdrScreen(
    accountConfig: SipAccountConfig,
    registrationState: SipRegistrationState,
    liveBalance: LiveBalanceState,
    cdrs: List<CdrRecord>,
    cdrError: String?,
    onRegister: () -> Unit,
    onPing: () -> Unit,
    onSync: () -> Unit = onRegister,
    onEditAccount: () -> Unit,
    onDeleteAccount: () -> Unit,
    onSaveApiConfig: (balanceUrl: String, cdrUrl: String, rechargeUrl: String, currency: String, ratePerMin: Double) -> Unit,
    onCall: (String) -> Unit,
    onBack: () -> Unit,
    onOpenRecharge: (() -> Unit)? = null,
    isSyncing: Boolean = false
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val normalized = remember(accountConfig) { com.example.data.PortalSyncHelper.normalizePortalUrls(accountConfig) }
    val portalHost = com.example.data.PortalSyncHelper.portalHostFromConfig(normalized)

    var showApiForm by remember { mutableStateOf(!normalized.hasBalanceApi && !normalized.hasCdrApi) }
    var balanceUrl by remember(normalized) { mutableStateOf(normalized.balanceApiUrl) }
    var cdrUrl by remember(normalized) { mutableStateOf(normalized.cdrApiUrl) }
    var rechargeUrl by remember(normalized) { mutableStateOf(normalized.rechargeUrl) }
    var currency by remember(normalized) { mutableStateOf(normalized.balanceCurrency.ifBlank { "৳" }) }
    var rateText by remember(normalized) { mutableStateOf(normalized.ratePerMinute.toString()) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2000L)
        if (balanceUrl.isBlank()) balanceUrl = com.example.data.PortalSyncHelper.defaultPortalBaseUrl(normalized)
        if (cdrUrl.isBlank()) cdrUrl = com.example.data.PortalSyncHelper.defaultPortalBaseUrl(normalized)
        if (rechargeUrl.isBlank()) rechargeUrl = com.example.data.PortalSyncHelper.defaultRechargeUrl(normalized)
    }

    val openRecharge: () -> Unit = {
        if (onOpenRecharge != null) {
            onOpenRecharge()
        } else {
            val url = normalized.rechargeUrl.trim()
            if (url.startsWith("https://") || url.startsWith("http://")) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            } else {
                showApiForm = true
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Live Balance & CDR") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("billing_back_button")) {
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
                bottom = innerPadding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AccountLiveBalanceCard(
                    accountConfig = normalized,
                    registrationState = registrationState,
                    balance = liveBalance,
                    cdrCount = cdrs.size,
                    onRegister = onRegister,
                    onPing = onPing,
                    onTopUp = openRecharge,
                    onEdit = { showApiForm = !showApiForm },
                    onDelete = onDeleteAccount,
                    onSync = onSync,
                    isSyncing = isSyncing
                )
            }

            item {
                RechargeBalanceCard(
                    domain = portalHost,
                    onRecharge = openRecharge
                )
            }

            cdrError?.let { err ->
                item {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = CallRed)
                }
            }

            item {
                RecentCdrTableCard(
                    domain = portalHost,
                    currencySymbol = normalized.balanceCurrency.ifBlank { "৳" },
                    cdrs = cdrs,
                    onCall = onCall,
                    onSync = onSync,
                    isSyncing = isSyncing
                )
            }

            if (showApiForm) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Auto-Sync API Settings (Encrypted)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Dial Sip polls Balance & CDR automatically every 30 seconds and after every call. Placeholders: {username}, {password}, {domain}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = balanceUrl,
                                onValueChange = { balanceUrl = it },
                                label = { Text("Balance API URL") },
                                placeholder = { Text("https://…/balance?user={username}&pass={password}") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("balance_api_url_input")
                            )
                            OutlinedTextField(
                                value = cdrUrl,
                                onValueChange = { cdrUrl = it },
                                label = { Text("CDR API URL") },
                                placeholder = { Text("https://…/cdr?user={username}&pass={password}") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("cdr_api_url_input")
                            )
                            OutlinedTextField(
                                value = rechargeUrl,
                                onValueChange = { rechargeUrl = it },
                                label = { Text("Recharge / Top Up URL (optional)") },
                                placeholder = { Text("https://…/recharge") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = currency,
                                    onValueChange = { currency = it },
                                    label = { Text("Currency") },
                                    placeholder = { Text("৳") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = rateText,
                                    onValueChange = { rateText = it },
                                    label = { Text("Rate / min") },
                                    placeholder = { Text("0.30") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Button(
                                onClick = {
                                    val rate = rateText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.30
                                    onSaveApiConfig(balanceUrl, cdrUrl, rechargeUrl, currency, rate)
                                    showApiForm = false
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().testTag("save_billing_api_button")
                            ) {
                                Text("Save & Enable Auto-Sync")
                            }
                        }
                    }
                }
            }
        }
    }
}
