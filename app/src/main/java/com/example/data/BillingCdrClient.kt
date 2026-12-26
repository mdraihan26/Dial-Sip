package com.example.data

import android.util.Base64
import android.webkit.CookieManager
import com.example.sip.BalancePhase
import com.example.sip.CdrRecord
import com.example.sip.LiveBalanceState
import com.example.sip.SipAccountConfig
import com.example.sip.SipLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Fast HTTP/HTTPS + Cookie-aware client for user-configured SIP provider Live Balance & CDR endpoints.
 */
object BillingCdrClient {

    suspend fun fetchLiveBalance(config: SipAccountConfig): LiveBalanceState = withContext(Dispatchers.IO) {
        val normalized = PortalSyncHelper.normalizePortalUrls(config)
        val template = normalized.balanceApiUrl.trim()
        if (template.isEmpty()) {
            return@withContext LiveBalanceState(
                phase = BalancePhase.UNCONFIGURED,
                sourceNote = "Add your amarip.net Balance API URL to show live credit"
            )
        }
        val resolvedUrl = applyPlaceholders(template, normalized)
        if (!isValidHttpUrl(resolvedUrl)) {
            return@withContext LiveBalanceState(
                phase = BalancePhase.ERROR,
                errorMessage = "Balance API URL must start with https:// or http://"
            )
        }

        val authHeader = buildBasicAuthHeader(normalized)
        val primary = httpGet(resolvedUrl, authHeader)
        primary.fold(
            onSuccess = { body ->
                val parsed = parseBalanceResponse(body, normalized.balanceCurrency)
                if (parsed != null) {
                    SipLogger.info("BILLING", "Live balance refreshed successfully")
                    return@withContext LiveBalanceState(
                        phase = BalancePhase.LOADED,
                        amountText = parsed.first,
                        currency = parsed.second,
                        updatedAtMs = System.currentTimeMillis(),
                        sourceNote = "Synced from ${PortalSyncHelper.portalHostFromConfig(normalized)}"
                    )
                }

                // If primary returned an HTML SPA/portal page, probe same-origin JSON API routes in parallel
                if (looksLikeHtml(body)) {
                    val discovered = probeBalanceEndpointsInParallel(resolvedUrl, normalized, authHeader)
                    if (discovered != null) {
                        SipLogger.info("BILLING", "Live balance synced via portal API endpoint")
                        return@withContext LiveBalanceState(
                            phase = BalancePhase.LOADED,
                            amountText = discovered.first,
                            currency = discovered.second,
                            updatedAtMs = System.currentTimeMillis(),
                            sourceNote = "Synced from ${PortalSyncHelper.portalHostFromConfig(normalized)}"
                        )
                    }
                    if (normalized.username.isNotBlank() && normalized.password.isNotEmpty() &&
                        tryDirectPortalLogin(resolvedUrl, normalized)
                    ) {
                        val afterLogin = probeBalanceEndpointsInParallel(resolvedUrl, normalized, authHeader)
                        if (afterLogin != null) {
                            SipLogger.info("BILLING", "Live balance synced after HTTP portal login")
                            return@withContext LiveBalanceState(
                                phase = BalancePhase.LOADED,
                                amountText = afterLogin.first,
                                currency = afterLogin.second,
                                updatedAtMs = System.currentTimeMillis(),
                                sourceNote = "Synced from ${PortalSyncHelper.portalHostFromConfig(normalized)}"
                            )
                        }
                    }
                    return@withContext LiveBalanceState(
                        phase = BalancePhase.ERROR,
                        errorMessage = "Portal sync in progress",
                        needsPortalAuth = true
                    )
                }

                SipLogger.warn("BILLING", "Unrecognized balance response format")
                LiveBalanceState(
                    phase = BalancePhase.ERROR,
                    errorMessage = "Could not parse balance from API response"
                )
            },
            onFailure = { err ->
                SipLogger.error("BILLING", "Balance fetch failed: ${err.message}")
                LiveBalanceState(
                    phase = BalancePhase.ERROR,
                    errorMessage = err.message ?: "Failed to fetch live balance"
                )
            }
        )
    }

    suspend fun fetchRemoteCdrs(config: SipAccountConfig): Result<List<CdrRecord>> = withContext(Dispatchers.IO) {
        val normalized = PortalSyncHelper.normalizePortalUrls(config)
        val template = normalized.cdrApiUrl.trim()
        if (template.isEmpty()) return@withContext Result.success(emptyList())
        val resolvedUrl = applyPlaceholders(template, normalized)
        if (!isValidHttpUrl(resolvedUrl)) {
            return@withContext Result.failure(IllegalArgumentException("CDR API URL must start with https:// or http://"))
        }

        val authHeader = buildBasicAuthHeader(normalized)
        val res = httpGet(resolvedUrl, authHeader)
        res.fold(
            onSuccess = { body ->
                val direct = parseCdrJson(body, normalized.username.trim())
                if (direct.isNotEmpty()) {
                    SipLogger.info("CDR", "Loaded ${direct.size} remote CDR records")
                    return@withContext Result.success(direct)
                }
                if (looksLikeHtml(body)) {
                    val discovered = probeCdrEndpointsInParallel(resolvedUrl, normalized, authHeader)
                    if (discovered.isNotEmpty()) {
                        SipLogger.info("CDR", "Loaded ${discovered.size} remote CDR records from portal API")
                    }
                    return@withContext Result.success(discovered)
                }
                Result.success(emptyList())
            },
            onFailure = { err ->
                SipLogger.error("CDR", "Remote CDR fetch failed: ${err.message}")
                Result.failure(err)
            }
        )
    }

    private fun tryDirectPortalLogin(baseUrl: String, config: SipAccountConfig): Boolean {
        val origin = extractOrigin(baseUrl) ?: return false
        val user = config.username.trim()
        val pass = config.password
        if (user.isEmpty() || pass.isEmpty()) return false

        val jsonPayload = JSONObject().apply {
            put("username", user)
            put("password", pass)
        }.toString()

        val loginEndpoints = listOf(
            "$origin/api/login",
            "$origin/api/auth/login",
            "$origin/api/user/login"
        )
        for (endpoint in loginEndpoints) {
            val ok = httpPostJson(endpoint, jsonPayload)
            if (ok) return true
        }
        return false
    }

    private fun httpPostJson(urlString: String, jsonBody: String): Boolean {
        return runCatching {
            val cm = runCatching { CookieManager.getInstance() }.getOrNull()
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4_000
                readTimeout = 4_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json, text/plain")
                setRequestProperty("User-Agent", "DialSip-Android/1.1")
                cm?.getCookie(urlString)?.takeIf { it.isNotBlank() }?.let {
                    setRequestProperty("Cookie", it)
                }
            }
            configureTlsIfRawIp(conn, urlString)
            try {
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val setCookies = conn.headerFields["Set-Cookie"].orEmpty() +
                    conn.headerFields["set-cookie"].orEmpty()
                if (cm != null && setCookies.isNotEmpty()) {
                    setCookies.forEach { cookie ->
                        runCatching { cm.setCookie(urlString, cookie) }
                    }
                    runCatching { cm.flush() }
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val resp = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                code in 200..299 && (setCookies.isNotEmpty() || resp.contains("token", ignoreCase = true) || resp.contains("success", ignoreCase = true))
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    private suspend fun probeBalanceEndpointsInParallel(
        baseUrl: String,
        config: SipAccountConfig,
        authHeader: String?
    ): Pair<String, String>? = coroutineScope {
        val origin = extractOrigin(baseUrl) ?: return@coroutineScope null
        val u = URLEncoder.encode(config.username.trim(), "UTF-8")
        val p = URLEncoder.encode(config.password, "UTF-8")
        val candidates = listOf(
            "$origin/api/balance",
            "$origin/api/account",
            "$origin/api/profile",
            "$origin/api/user",
            "$origin/api/sip/balance",
            "$origin/api/balance?username=$u&password=$p"
        )
        candidates.map { candidate ->
            async(Dispatchers.IO) {
                httpGet(candidate, authHeader).getOrNull()?.let { body ->
                    if (!looksLikeHtml(body)) parseBalanceResponse(body, config.balanceCurrency) else null
                }
            }
        }.awaitAll().firstOrNull { it != null }
    }

    private suspend fun probeCdrEndpointsInParallel(
        baseUrl: String,
        config: SipAccountConfig,
        authHeader: String?
    ): List<CdrRecord> = coroutineScope {
        val origin = extractOrigin(baseUrl) ?: return@coroutineScope emptyList()
        val u = URLEncoder.encode(config.username.trim(), "UTF-8")
        val p = URLEncoder.encode(config.password, "UTF-8")
        val candidates = listOf(
            "$origin/api/cdr",
            "$origin/api/cdrs",
            "$origin/api/calls",
            "$origin/api/sip/cdr",
            "$origin/api/cdr?username=$u&password=$p"
        )
        candidates.map { candidate ->
            async(Dispatchers.IO) {
                httpGet(candidate, authHeader).getOrNull()?.let { body ->
                    if (!looksLikeHtml(body)) parseCdrJson(body, config.username.trim()) else emptyList()
                }.orEmpty()
            }
        }.awaitAll().firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    private fun extractOrigin(urlString: String): String? {
        return runCatching {
            val url = URL(urlString)
            val portPart = if (url.port > 0 && url.port != url.defaultPort) ":${url.port}" else ""
            "${url.protocol}://${url.host}$portPart"
        }.getOrNull()
    }

    fun fromLocalCallLog(log: CallLogEntity, localUser: String): CdrRecord {
        val disposition = when (log.direction) {
            "INCOMING", "OUTGOING" -> if (log.durationSec > 0) "ANSWERED" else "FAILED"
            "MISSED" -> "NO_ANSWER"
            "REJECTED" -> "BUSY"
            else -> "FAILED"
        }
        val src = if (log.direction == "OUTGOING") localUser.ifBlank { "Me" } else log.number
        val dst = if (log.direction == "OUTGOING") log.number else localUser.ifBlank { "Me" }
        return CdrRecord(
            id = "local_${log.id}",
            callId = log.callId,
            source = src,
            destination = dst,
            direction = log.direction,
            disposition = disposition,
            timestampMs = log.timestampMs,
            durationSec = log.durationSec,
            billSec = log.durationSec,
            codec = log.codec,
            costText = "",
            hangupCause = log.endReason,
            isRemote = false
        )
    }

    fun estimateTalkTime(amountText: String, ratePerMinute: Double): String? {
        val numeric = amountText.replace(",", "").toDoubleOrNull() ?: return null
        if (ratePerMinute <= 0.0 || numeric < 0.0) return null
        val totalSec = ((numeric / ratePerMinute) * 60.0).toLong()
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return "≈ $mins min ${"%02d".format(secs)} sec"
    }

    fun parseBalanceResponse(rawBody: String, fallbackCurrency: String = ""): Pair<String, String>? {
        val body = rawBody.trim()
        if (body.isEmpty()) return null

        // JSON response check
        if (body.startsWith("{")) {
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val targetObj = json.optJSONObject("data")
                ?: json.optJSONObject("account")
                ?: json.optJSONObject("user")
                ?: json
            val amount = listOf("balance", "credit", "amount", "available_balance", "wallet")
                .firstNotNullOfOrNull { key ->
                    if (targetObj.has(key) && !targetObj.isNull(key)) targetObj.optString(key).takeIf { it.isNotBlank() } else null
                } ?: return null
            val currency = listOf("currency", "unit", "symbol")
                .firstNotNullOfOrNull { key ->
                    if (targetObj.has(key) && !targetObj.isNull(key)) targetObj.optString(key).takeIf { it.isNotBlank() } else null
                } ?: fallbackCurrency
            return amount.trim() to currency.trim()
        }

        // Avoid matching random HTML meta/tag numbers when a web page URL is configured
        if (looksLikeHtml(body)) {
            val labeledHtml = Regex("""(?i)(?:balance|credit|wallet)\s*[:=]\s*(?:<[^>]+>\s*)*([A-Za-z$€£৳]{1,4})?\s*(-?\d+(?:[.,]\d{1,4})?)""").find(body)
            if (labeledHtml != null && labeledHtml.groupValues[2].isNotEmpty()) {
                val cur = labeledHtml.groupValues[1].ifBlank { fallbackCurrency }
                return labeledHtml.groupValues[2] to cur
            }
            val jsonSnippet = Regex(""""(?:balance|credit|available_balance)"\s*:\s*"?(-?\d+(?:[.,]\d{1,4})?)"?""").find(body)
            if (jsonSnippet != null && jsonSnippet.groupValues[1].isNotEmpty()) {
                return jsonSnippet.groupValues[1] to fallbackCurrency
            }
            return null
        }

        // Plain text response like "12.50" or "USD 12.50" or "120.00 BDT"
        val plainMatch = Regex("""([A-Za-z$€£৳]{1,4})?\s*(-?\d+(?:[.,]\d{1,4})?)\s*([A-Za-z]{2,4})?""").find(body)
        if (plainMatch != null && plainMatch.groupValues[2].isNotEmpty()) {
            val num = plainMatch.groupValues[2]
            val cur = plainMatch.groupValues[1].ifBlank { plainMatch.groupValues[3] }.ifBlank { fallbackCurrency }
            return num to cur
        }
        return null
    }

    fun parseCdrJson(rawBody: String, localUser: String): List<CdrRecord> {
        val trimmed = rawBody.trim()
        val array: JSONArray = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull() ?: return emptyList()
            trimmed.startsWith("{") -> {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
                obj.optJSONArray("cdrs")
                    ?: obj.optJSONArray("cdr")
                    ?: obj.optJSONArray("records")
                    ?: obj.optJSONArray("data")
                    ?: obj.optJSONArray("calls")
                    ?: return emptyList()
            }
            else -> return emptyList()
        }

        val out = mutableListOf<CdrRecord>()
        for (i in 0 until minOf(array.length(), 100)) {
            val item = array.optJSONObject(i) ?: continue
            val src = firstNonBlank(item, "src", "caller", "from", "source")
            val dst = firstNonBlank(item, "dst", "callee", "to", "destination", "number")
            if (src.isEmpty() && dst.isEmpty()) continue
            val callId = firstNonBlank(item, "call_id", "callid", "uniqueid", "id").ifBlank { "cdr_$i" }
            val duration = item.optInt("duration", item.optInt("total_sec", 0))
            val billSec = item.optInt("billsec", item.optInt("bill_sec", duration))
            val disposition = firstNonBlank(item, "disposition", "status", "result").uppercase().ifBlank {
                if (billSec > 0) "ANSWERED" else "NO ANSWER"
            }
            val cost = firstNonBlank(item, "cost", "charge", "amount", "price")
            val codec = firstNonBlank(item, "codec", "format").ifBlank { "SIP" }
            val cause = firstNonBlank(item, "hangup_cause", "reason", "cause")
            val ts = parseTimestamp(item)
            val direction = firstNonBlank(item, "direction").uppercase().ifBlank {
                when {
                    localUser.isNotEmpty() && src.contains(localUser, ignoreCase = true) -> "OUTGOING"
                    disposition.contains("NO ANSWER") || disposition.contains("MISS") -> "MISSED"
                    disposition.contains("BUSY") || disposition.contains("REJECT") -> "REJECTED"
                    else -> "INCOMING"
                }
            }

            out.add(
                CdrRecord(
                    id = "remote_${callId}_$i",
                    callId = callId,
                    source = src.ifBlank { "Unknown" },
                    destination = dst.ifBlank { "Unknown" },
                    direction = direction,
                    disposition = disposition,
                    timestampMs = ts,
                    durationSec = duration.coerceAtLeast(0),
                    billSec = billSec.coerceAtLeast(0),
                    codec = codec,
                    costText = cost,
                    hangupCause = cause,
                    isRemote = true
                )
            )
        }
        return out.sortedByDescending { it.timestampMs }
    }

    private fun looksLikeHtml(body: String): Boolean {
        return body.startsWith("<") ||
            body.contains("<html", ignoreCase = true) ||
            body.contains("<!doctype", ignoreCase = true)
    }

    private fun applyPlaceholders(template: String, config: SipAccountConfig): String {
        val u = URLEncoder.encode(config.username.trim(), "UTF-8")
        val p = URLEncoder.encode(config.password, "UTF-8")
        val d = URLEncoder.encode(config.domain.trim(), "UTF-8")
        return template
            .replace("{username}", u)
            .replace("{user}", u)
            .replace("{password}", p)
            .replace("{pass}", p)
            .replace("{domain}", d)
    }

    private fun buildBasicAuthHeader(config: SipAccountConfig): String? {
        val user = config.username.trim()
        val pass = config.password
        if (user.isEmpty() || pass.isEmpty()) return null
        val encoded = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "Basic $encoded"
    }

    private fun isValidHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("https://") || lower.startsWith("http://")) && url.length > 10
    }

    private fun configureTlsIfRawIp(conn: HttpURLConnection, urlString: String) {
        if (conn !is javax.net.ssl.HttpsURLConnection) return
        val host = runCatching { URL(urlString).host }.getOrNull().orEmpty()
        if (!PortalSyncHelper.isRawIpHost(host)) return
        runCatching {
            val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            })
            val sc = javax.net.ssl.SSLContext.getInstance("TLS")
            sc.init(null, trustAllCerts, java.security.SecureRandom())
            conn.sslSocketFactory = sc.socketFactory
            conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
        }
    }

    private fun httpGet(urlString: String, authHeader: String? = null): Result<String> = runCatching {
        var currentUrl = urlString
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            val cookie = runCatching { CookieManager.getInstance().getCookie(currentUrl) }.getOrNull()
            conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json, text/plain, text/html")
                setRequestProperty("User-Agent", "DialSip-Android/1.1")
                if (!cookie.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookie)
                }
                if (!authHeader.isNullOrBlank()) {
                    setRequestProperty("Authorization", authHeader)
                }
            }
            configureTlsIfRawIp(conn, currentUrl)
            val code = conn.responseCode
            if (code in listOf(HttpURLConnection.HTTP_MOVED_TEMP, HttpURLConnection.HTTP_MOVED_PERM, HttpURLConnection.HTTP_SEE_OTHER, 307, 308)) {
                val location = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                val nextUrl = URL(URL(currentUrl), location).toString()
                conn.disconnect()
                if (++redirects > 5) error("Too many redirects")
                currentUrl = nextUrl
                continue
            }
            break
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("HTTP $code from server")
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val v = obj.optString(k).trim()
                if (v.isNotEmpty()) return v
            }
        }
        return ""
    }

    private fun parseTimestamp(obj: JSONObject): Long {
        val num = obj.optLong("timestamp", obj.optLong("timestamp_ms", 0L))
        if (num > 1_000_000_000_000L) return num
        if (num > 1_000_000_000L) return num * 1000L
        val str = firstNonBlank(obj, "calldate", "start_time", "date", "created_at")
        val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (fmt in formats) {
            val parsed = runCatching { SimpleDateFormat(fmt, Locale.US).parse(str)?.time }.getOrNull()
            if (parsed != null) return parsed
        }
        return System.currentTimeMillis()
    }
}
