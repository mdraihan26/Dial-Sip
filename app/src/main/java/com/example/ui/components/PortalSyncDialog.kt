package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.PortalSyncHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalWebSyncDialog(
    portalUrl: String,
    localUser: String,
    currency: String,
    onSnapshotSynced: (PortalSyncHelper.PortalSnapshot) -> Unit,
    onDismiss: () -> Unit
) {
    var progress by remember { mutableIntStateOf(15) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var syncedOnce by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val handleSnapshot: (String) -> Unit = { payload ->
        val snap = PortalSyncHelper.parsePortalBridgePayload(
            jsonPayload = payload,
            localUser = localUser,
            fallbackCurrency = currency
        )
        if (snap.balanceAmount != null || snap.cdrs.isNotEmpty()) {
            runCatching { CookieManager.getInstance().flush() }
            if (!syncedOnce) {
                syncedOnce = true
                scope.launch(Dispatchers.Main) {
                    onSnapshotSynced(snap)
                    delay(350L)
                    onDismiss()
                }
            } else {
                scope.launch(Dispatchers.Main) { onSnapshotSynced(snap) }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 24.dp)
                .testTag("portal_sync_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Sync with ${PortalSyncHelper.DEFAULT_PORTAL_HOST}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Sign in once — balance & CDR auto-sync thereafter",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = {
                        webViewRef?.evaluateJavascript(PortalSyncHelper.EXTRACT_SCRIPT, null)
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Sync Now")
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("portal_sync_close_button")) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close portal")
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp)
                    )
                }
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            addJavascriptInterface(PortalBridge(handleSnapshot), "DialSipPortalBridge")
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    view?.evaluateJavascript(PortalSyncHelper.HOOK_SCRIPT, null)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    view?.evaluateJavascript(PortalSyncHelper.HOOK_SCRIPT, null)
                                    scope.launch(Dispatchers.Main) {
                                        listOf(400L, 1200L, 2500L).forEach { waitMs ->
                                            delay(waitMs)
                                            view?.evaluateJavascript(PortalSyncHelper.EXTRACT_SCRIPT, null)
                                        }
                                    }
                                }
                            }
                            loadUrl(portalUrl)
                        }
                    }
                )
            }
        }
    }
}

/**
 * Silent 1dp WebView runner used for fast background SPA/cookie portal sync
 * without interrupting the user unless sign-in is required.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HeadlessPortalSyncHost(
    isActive: Boolean,
    portalUrl: String,
    localUser: String,
    currency: String,
    onResult: (PortalSyncHelper.PortalSnapshot) -> Unit,
    onTimeout: () -> Unit
) {
    if (!isActive) return

    var resolved by remember(portalUrl) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(portalUrl) {
        delay(6_000L)
        if (!resolved) {
            resolved = true
            onTimeout()
        }
    }

    DisposableEffect(portalUrl) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Box(modifier = Modifier.size(1.dp).alpha(0f)) {
        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    addJavascriptInterface(
                        PortalBridge { payload ->
                            if (resolved) return@PortalBridge
                            val snap = PortalSyncHelper.parsePortalBridgePayload(
                                jsonPayload = payload,
                                localUser = localUser,
                                fallbackCurrency = currency
                            )
                            if (snap.balanceAmount != null || snap.cdrs.isNotEmpty() || snap.needsLogin) {
                                resolved = true
                                runCatching { cm.flush() }
                                scope.launch(Dispatchers.Main) { onResult(snap) }
                            }
                        },
                        "DialSipPortalBridge"
                    )
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            view?.evaluateJavascript(PortalSyncHelper.HOOK_SCRIPT, null)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            view?.evaluateJavascript(PortalSyncHelper.HOOK_SCRIPT, null)
                            scope.launch(Dispatchers.Main) {
                                listOf(500L, 1400L, 2800L).forEach { waitMs ->
                                    if (resolved) return@launch
                                    delay(waitMs)
                                    view?.evaluateJavascript(PortalSyncHelper.EXTRACT_SCRIPT, null)
                                }
                            }
                        }
                    }
                    loadUrl(portalUrl)
                }
            }
        )
    }
}

private class PortalBridge(
    private val onPayload: (String) -> Unit
) {
    @JavascriptInterface
    fun onPortalSnapshot(json: String) {
        onPayload(json)
    }
}
