package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import androidx.compose.ui.platform.LocalContext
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

private fun safelyDisposeWebView(view: WebView?) {
    if (view == null) return
    runCatching {
        view.stopLoading()
        view.removeJavascriptInterface("DialSipPortalBridge")
        view.webChromeClient = null
        view.webViewClient = WebViewClient()
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalWebSyncDialog(
    portalUrl: String,
    localUser: String,
    localPassword: String = "",
    currency: String,
    isRechargeMode: Boolean = false,
    onSnapshotSynced: (PortalSyncHelper.PortalSnapshot) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var progress by remember { mutableIntStateOf(15) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var syncedOnce by remember { mutableStateOf(false) }
    var disposed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val autoLoginJs = remember(localUser, localPassword) {
        PortalSyncHelper.buildAutoLoginScript(localUser, localPassword)
    }

    val handleSnapshot: (String) -> Unit = { payload ->
        if (!disposed) {
            val snap = PortalSyncHelper.parsePortalBridgePayload(
                jsonPayload = payload,
                localUser = localUser,
                fallbackCurrency = currency
            )
            if (snap.balanceAmount != null || snap.cdrs.isNotEmpty()) {
                runCatching { CookieManager.getInstance().flush() }
                if (!syncedOnce && !isRechargeMode) {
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
                            text = if (isRechargeMode) "Recharge • ${PortalSyncHelper.DEFAULT_PORTAL_HOST}"
                            else "Sync with ${PortalSyncHelper.DEFAULT_PORTAL_HOST}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isRechargeMode) "Balance & CDR auto-sync when done"
                            else "Auto-syncing balance & recent CDR",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = {
                        if (!disposed) {
                            runCatching {
                                webViewRef?.evaluateJavascript(PortalSyncHelper.EXTRACT_SCRIPT, null)
                            }
                        }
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
                                    if (!disposed) progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val url = request?.url ?: return false
                                    val scheme = url.scheme?.lowercase().orEmpty()
                                    if (scheme != "http" && scheme != "https") {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (disposed || view == null || webViewRef !== view) return
                                    runCatching { view.evaluateJavascript(PortalSyncHelper.HOOK_SCRIPT, null) }
                                    if (autoLoginJs.isNotEmpty()) {
                                        scope.launch(Dispatchers.Main) {
                                            delay(350L)
                                            if (!disposed && webViewRef === view) {
                                                runCatching { view.evaluateJavascript(autoLoginJs, null) }
                                            }
                                        }
                                    }
                                    scope.launch(Dispatchers.Main) {
                                        listOf(400L, 1200L, 2500L).forEach { waitMs ->
                                            delay(waitMs)
                                            if (disposed || webViewRef !== view) return@launch
                                            runCatching { view.evaluateJavascript(PortalSyncHelper.EXTRACT_SCRIPT, null) }
                                        }
                                    }
                                }

                                @RequiresApi(Build.VERSION_CODES.O)
                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    disposed = true
                                    safelyDisposeWebView(view)
                                    webViewRef = null
                                    scope.launch(Dispatchers.Main) { onDismiss() }
                                    return true
                                }
                            }
                            loadUrl(portalUrl)
                        }
                    },
                    onRelease = { view ->
                        disposed = true
                        safelyDisposeWebView(view)
                        if (webViewRef === view) webViewRef = null
                    }
                )
            }
        }
    }
}

/**
 * Silent 1dp WebView runner used for fast background SPA/cookie portal sync
 * including automatic credential sign-in so no visible login page pops up.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HeadlessPortalSyncHost(
    isActive: Boolean,
    portalUrl: String,
    localUser: String,
    localPassword: String = "",
    currency: String,
    onResult: (PortalSyncHelper.PortalSnapshot) -> Unit,
    onTimeout: () -> Unit
) {
    if (!isActive) return

    var resolved by remember(portalUrl) { mutableStateOf(false) }
    var disposed by remember(portalUrl) { mutableStateOf(false) }
    var webViewRef by remember(portalUrl) { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()
    val autoLoginJs = remember(localUser, localPassword) {
        PortalSyncHelper.buildAutoLoginScript(localUser, localPassword)
    }

    LaunchedEffect(portalUrl) {
        delay(10_000L)
        if (!resolved && !disposed) {
            resolved = true
            onTimeout()
        }
    }

    Box(modifier = Modifier.size(1.dp).alpha(0f)) {
        AndroidView(
            modifier = Modifier.size(1.dp),
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
                    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    addJavascriptInterface(
                        PortalBridge { payload ->
                            if (resolved || disposed) return@PortalBridge
                            val snap = PortalSyncHelper.parsePortalBridgePayload(
                                jsonPayload = payload,
                                localUser = localUser,
                                fallbackCurrency = currency
                            )
                            if (snap.balanceAmount != null || snap.cdrs.isNotEmpty()) {
                                resolved = true
                                runCatching { cm.flush() }
                                scope.launch(Dispatchers.Main) { onResult(snap) }
                            }
                        },
                        "DialSipPortalBridge"
                    )
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (disposed || resolved || view == null || webViewRef !== view) return
                            runCatching { view.evaluateJavascript(PortalSyncHelper.HOOK_SCRIPT, null) }
                            if (autoLoginJs.isNotEmpty()) {
                                scope.launch(Dispatchers.Main) {
                                    delay(300L)
                                    if (!resolved && !disposed && webViewRef === view) {
                                        runCatching { view.evaluateJavascript(autoLoginJs, null) }
                                    }
                                }
                            }
                            scope.launch(Dispatchers.Main) {
                                listOf(500L, 900L, 1300L, 1700L, 2200L).forEach { waitMs ->
                                    if (resolved || disposed || webViewRef !== view) return@launch
                                    delay(waitMs)
                                    if (resolved || disposed || webViewRef !== view) return@launch
                                    runCatching { view.evaluateJavascript(PortalSyncHelper.EXTRACT_SCRIPT, null) }
                                }
                            }
                        }

                        @RequiresApi(Build.VERSION_CODES.O)
                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?
                        ): Boolean {
                            disposed = true
                            safelyDisposeWebView(view)
                            if (webViewRef === view) webViewRef = null
                            if (!resolved) {
                                resolved = true
                                scope.launch(Dispatchers.Main) { onTimeout() }
                            }
                            return true
                        }
                    }
                    loadUrl(portalUrl)
                }
            },
            onRelease = { view ->
                disposed = true
                safelyDisposeWebView(view)
                if (webViewRef === view) webViewRef = null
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
