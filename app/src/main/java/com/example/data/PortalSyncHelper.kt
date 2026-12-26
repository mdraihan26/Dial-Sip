package com.example.data

import android.net.Uri
import com.example.sip.CdrRecord
import com.example.sip.SipAccountConfig
import org.json.JSONArray
import org.json.JSONObject

object PortalSyncHelper {

    const val DEFAULT_PORTAL_HOST = "amarip.net"

    private val ipv4Regex = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun isRawIpHost(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]")
        return h.isNotEmpty() && (ipv4Regex.matches(h) || h.contains(":"))
    }

    fun defaultPortalHost(domain: String): String {
        val d = domain.trim().lowercase()
        if (d.isEmpty() || isRawIpHost(d)) return DEFAULT_PORTAL_HOST
        return d.removePrefix("sip.").ifBlank { DEFAULT_PORTAL_HOST }
    }

    fun portalHostFromConfig(config: SipAccountConfig): String {
        val candidates = listOf(config.balanceApiUrl, config.cdrApiUrl, config.rechargeUrl)
        for (url in candidates) {
            val host = runCatching { Uri.parse(url.trim()).host }.getOrNull()?.trim().orEmpty()
            if (host.isNotEmpty() && !isRawIpHost(host)) {
                return host.removePrefix("www.")
            }
        }
        return defaultPortalHost(config.domain)
    }

    fun defaultPortalBaseUrl(config: SipAccountConfig): String {
        return "https://${defaultPortalHost(config.domain)}"
    }

    fun defaultRechargeUrl(config: SipAccountConfig): String {
        return "${defaultPortalBaseUrl(config)}/#recharge"
    }

    fun isIpBasedPortalUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val host = runCatching { Uri.parse(trimmed).host }.getOrNull().orEmpty()
        return isRawIpHost(host)
    }

    /**
     * Migrates legacy auto-filled IP URLs (like https://103.170.231.10) to the real portal domain (https://amarip.net).
     */
    fun normalizePortalUrls(config: SipAccountConfig): SipAccountConfig {
        val base = defaultPortalBaseUrl(config)
        val rechargeDefault = "$base/#recharge"
        val newBalance = config.balanceApiUrl.trim().let {
            if (it.isEmpty() || isIpBasedPortalUrl(it)) base else it
        }
        val newCdr = config.cdrApiUrl.trim().let {
            if (it.isEmpty() || isIpBasedPortalUrl(it)) base else it
        }
        val newRecharge = config.rechargeUrl.trim().let {
            if (it.isEmpty() || isIpBasedPortalUrl(it)) rechargeDefault else it
        }
        return config.copy(
            balanceApiUrl = newBalance,
            cdrApiUrl = newCdr,
            rechargeUrl = newRecharge
        )
    }

    data class PortalSnapshot(
        val balanceAmount: String? = null,
        val currency: String = "৳",
        val cdrs: List<CdrRecord> = emptyList(),
        val needsLogin: Boolean = false
    )

    fun parsePortalBridgePayload(jsonPayload: String, localUser: String, fallbackCurrency: String = "৳"): PortalSnapshot {
        val root = runCatching { JSONObject(jsonPayload) }.getOrNull() ?: return PortalSnapshot()
        var balanceAmount: String? = null
        var currency = fallbackCurrency.ifBlank { "৳" }
        val cdrs = mutableListOf<CdrRecord>()

        val jsonPayloads = root.optJSONArray("apiPayloads")
        if (jsonPayloads != null) {
            for (i in 0 until jsonPayloads.length()) {
                val raw = jsonPayloads.optString(i).trim()
                if (raw.isEmpty()) continue
                if (balanceAmount == null) {
                    val parsedBal = BillingCdrClient.parseBalanceResponse(raw, currency)
                    if (parsedBal != null) {
                        balanceAmount = parsedBal.first
                        currency = parsedBal.second.ifBlank { currency }
                    }
                }
                val parsedCdrs = BillingCdrClient.parseCdrJson(raw, localUser)
                if (parsedCdrs.isNotEmpty() && cdrs.isEmpty()) {
                    cdrs.addAll(parsedCdrs)
                }
            }
        }

        // Fall back to visible rendered text from the authenticated SPA page
        val bodyText = root.optString("bodyText", "")
        if (balanceAmount == null && bodyText.isNotBlank()) {
            val symbolMatch = Regex("""([৳$€£]|BDT|USD)\s*([0-9][0-9,]*(?:\.[0-9]{1,4})?)""").find(bodyText)
            if (symbolMatch != null) {
                balanceAmount = symbolMatch.groupValues[2].replace(",", "")
                val cur = symbolMatch.groupValues[1]
                if (cur.isNotBlank()) currency = cur
            }
        }

        // Parse visible HTML table rows if API payload wasn't intercepted
        val tableRows = root.optJSONArray("tableRows")
        if (cdrs.isEmpty() && tableRows != null) {
            cdrs.addAll(parseDomTableRows(tableRows, localUser))
        }

        val needsLogin = balanceAmount == null && cdrs.isEmpty() && root.optBoolean("hasPasswordField", false)
        return PortalSnapshot(
            balanceAmount = balanceAmount,
            currency = currency,
            cdrs = cdrs,
            needsLogin = needsLogin
        )
    }

    private fun parseDomTableRows(rows: JSONArray, localUser: String): List<CdrRecord> {
        val out = mutableListOf<CdrRecord>()
        for (i in 0 until minOf(rows.length(), 100)) {
            val cols = rows.optJSONArray(i) ?: continue
            if (cols.length() < 4) continue
            val cells = (0 until cols.length()).map { cols.optString(it).trim() }
            val upperJoined = cells.joinToString("|").uppercase()
            if (upperJoined.contains("CALLER") ||
                upperJoined.contains("CALLEE") ||
                upperJoined.contains("USERNAME") ||
                upperJoined.contains("CALL LIMIT")
            ) {
                continue
            }
            // Expect [date?, caller, callee, duration, cost?, status?]
            val hasDate = cells.size >= 5 && (cells[0].contains("/") || cells[0].contains("-")) && cells[0].contains(":")
            val dateStr = if (hasDate) cells[0] else ""
            val caller = cells.getOrNull(if (hasDate) 1 else 0).orEmpty()
            val callee = cells.getOrNull(if (hasDate) 2 else 1).orEmpty()
            val durStr = cells.getOrNull(if (hasDate) 3 else 2).orEmpty()
            val costStr = cells.getOrNull(if (hasDate) 4 else 3).orEmpty()
            val statusStr = cells.getOrNull(if (hasDate) 5 else 4).orEmpty().uppercase().ifBlank { "ANSWERED" }

            val looksLikeDuration = durStr.contains(":") || durStr.all { it.isDigit() }
            if (!hasDate && !looksLikeDuration) continue
            if (caller.equals("DATE", ignoreCase = true) || callee.equals("TYPE", ignoreCase = true)) continue
            if (caller.isBlank() && callee.isBlank()) continue
            val billSec = parseDurationString(durStr)
            val ts = parseDisplayDate(dateStr) ?: (System.currentTimeMillis() - i * 1000L)
            val dir = when {
                localUser.isNotEmpty() && caller.contains(localUser, ignoreCase = true) -> "OUTGOING"
                statusStr.contains("NO_ANSWER") || statusStr.contains("MISS") -> "MISSED"
                statusStr.contains("BUSY") || statusStr.contains("REJECT") -> "REJECTED"
                else -> "INCOMING"
            }
            out.add(
                CdrRecord(
                    id = "portal_${ts}_$i",
                    callId = "portal_${ts}_$i",
                    source = caller.ifBlank { "Unknown" },
                    destination = callee.ifBlank { "Unknown" },
                    direction = dir,
                    disposition = statusStr,
                    timestampMs = ts,
                    durationSec = billSec,
                    billSec = billSec,
                    codec = "SIP",
                    costText = costStr.replace(Regex("[^0-9.]"), ""),
                    hangupCause = "",
                    isRemote = true
                )
            )
        }
        return out
    }

    private fun parseDurationString(dur: String): Int {
        val parts = dur.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> 0
        }
    }

    private fun parseDisplayDate(raw: String): Long? {
        if (raw.isBlank()) return null
        val cleaned = raw.trim()
        val formats = listOf(
            "dd/MM/yyyy, HH:mm:ss",
            "dd/MM/yyyy HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss"
        )
        for (fmt in formats) {
            val t = runCatching {
                java.text.SimpleDateFormat(fmt, java.util.Locale.US).parse(cleaned)?.time
            }.getOrNull()
            if (t != null) return t
        }
        return null
    }

    /**
     * JavaScript injected into the portal WebView to capture JSON responses from fetch/XHR
     * and read rendered balance + CDR tables from authenticated sessions.
     */
    val HOOK_SCRIPT: String = """
        (function() {
            if (window.__dialSipHookInstalled) return;
            window.__dialSipHookInstalled = true;
            window.__dialSipApiPayloads = window.__dialSipApiPayloads || [];
            function recordPayload(text) {
                try {
                    if (typeof text === 'string' && text.length > 0 && text.length < 250000) {
                        var t = text.trim();
                        if (t.startsWith('{') || t.startsWith('[')) {
                            window.__dialSipApiPayloads.push(t);
                            if (window.__dialSipApiPayloads.length > 20) {
                                window.__dialSipApiPayloads.shift();
                            }
                        }
                    }
                } catch (e) {}
            }
            var origFetch = window.fetch;
            if (origFetch) {
                window.fetch = function() {
                    return origFetch.apply(this, arguments).then(function(resp) {
                        try {
                            resp.clone().text().then(recordPayload).catch(function(){});
                        } catch (e) {}
                        return resp;
                    });
                };
            }
            var OrigXHR = window.XMLHttpRequest;
            if (OrigXHR) {
                var open = OrigXHR.prototype.open;
                var send = OrigXHR.prototype.send;
                OrigXHR.prototype.open = function() {
                    return open.apply(this, arguments);
                };
                OrigXHR.prototype.send = function() {
                    this.addEventListener('load', function() {
                        try {
                            if (typeof this.responseText === 'string') recordPayload(this.responseText);
                        } catch (e) {}
                    });
                    return send.apply(this, arguments);
                };
            }
        })();
    """.trimIndent()

    fun buildAutoLoginScript(username: String, password: String): String {
        val u = username.trim()
        if (u.isEmpty() || password.isEmpty()) return ""
        val uJson = JSONObject.quote(u)
        val pJson = JSONObject.quote(password)
        return """
            (function() {
                try {
                    if (window.__dialSipAutoLoginSubmitted) return;
                    var pwdInput = document.querySelector('input[type="password"]');
                    if (!pwdInput) return;
                    var userInput = document.querySelector(
                        'input[name*="user" i], input[name*="login" i], input[name*="phone" i], input[name*="email" i], input[type="email"], input[type="tel"], input[type="text"]'
                    );
                    if (!userInput) return;
                    var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                    function setReactValue(el, val) {
                        if (setter) setter.call(el, val); else el.value = val;
                        el.dispatchEvent(new Event('input', { bubbles: true }));
                        el.dispatchEvent(new Event('change', { bubbles: true }));
                    }
                    setReactValue(userInput, $uJson);
                    setReactValue(pwdInput, $pJson);
                    window.__dialSipAutoLoginSubmitted = true;
                    setTimeout(function() {
                        try {
                            var form = pwdInput.closest('form') || userInput.closest('form');
                            var btn = (form && form.querySelector('button[type="submit"], input[type="submit"], button')) ||
                                document.querySelector('button[type="submit"], input[type="submit"]');
                            if (btn) btn.click();
                            else if (form && form.requestSubmit) form.requestSubmit();
                            else if (form) form.submit();
                        } catch (e) {}
                    }, 180);
                } catch (e) {}
            })();
        """.trimIndent()
    }

    val EXTRACT_SCRIPT: String = """
        (function() {
            try {
                var rows = [];
                var tables = document.querySelectorAll('table');
                for (var t = 0; t < tables.length && rows.length < 60; t++) {
                    var table = tables[t];
                    var firstRowText = (table.querySelector('tr') && table.querySelector('tr').innerText || '').toUpperCase();
                    if (firstRowText.indexOf('CALL LIMIT') >= 0 && firstRowText.indexOf('CALLER') < 0) continue;
                    var trs = table.querySelectorAll('tbody tr, tr');
                    for (var i = 0; i < trs.length && rows.length < 60; i++) {
                        if (trs[i].closest('thead')) continue;
                        var cells = trs[i].querySelectorAll('td, th');
                        if (cells.length >= 4) {
                            var arr = [];
                            for (var j = 0; j < cells.length; j++) {
                                arr.push((cells[j].innerText || '').trim());
                            }
                            rows.push(arr);
                        }
                    }
                }
                var bodyText = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 6000) : '';
                var hasPwd = !!document.querySelector('input[type="password"]');
                var payload = JSON.stringify({
                    apiPayloads: window.__dialSipApiPayloads || [],
                    tableRows: rows,
                    bodyText: bodyText,
                    hasPasswordField: hasPwd
                });
                if (window.DialSipPortalBridge && window.DialSipPortalBridge.onPortalSnapshot) {
                    window.DialSipPortalBridge.onPortalSnapshot(payload);
                }
                return payload;
            } catch (e) {
                return '{}';
            }
        })();
    """.trimIndent()
}
