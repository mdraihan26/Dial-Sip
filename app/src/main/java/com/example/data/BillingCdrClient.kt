package com.example.data

import com.example.sip.BalancePhase
import com.example.sip.CdrRecord
import com.example.sip.LiveBalanceState
import com.example.sip.SipAccountConfig
import com.example.sip.SipLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Real HTTP/HTTPS client for user-configured SIP provider Live Balance & CDR API endpoints.
 * Never invents URLs, credentials, or fake balances, and never logs passwords or query secrets.
 */
object BillingCdrClient {

    suspend fun fetchLiveBalance(config: SipAccountConfig): LiveBalanceState = withContext(Dispatchers.IO) {
        val template = config.balanceApiUrl.trim()
        if (template.isEmpty()) {
            return@withContext LiveBalanceState(
                phase = BalancePhase.UNCONFIGURED,
                sourceNote = "Add your amarip.net Balance API URL to show live credit"
            )
        }
        val resolvedUrl = applyPlaceholders(template, config)
        if (!isValidHttpUrl(resolvedUrl)) {
            return@withContext LiveBalanceState(
                phase = BalancePhase.ERROR,
                errorMessage = "Balance API URL must start with https:// or http://"
            )
        }

        val result = httpGet(resolvedUrl)
        result.fold(
            onSuccess = { body ->
                val parsed = parseBalanceResponse(body, config.balanceCurrency)
                if (parsed != null) {
                    SipLogger.info("BILLING", "Live balance refreshed successfully")
                    LiveBalanceState(
                        phase = BalancePhase.LOADED,
                        amountText = parsed.first,
                        currency = parsed.second,
                        updatedAtMs = System.currentTimeMillis(),
                        sourceNote = "Live from configured API"
                    )
                } else {
                    SipLogger.warn("BILLING", "Unrecognized balance response format")
                    LiveBalanceState(
                        phase = BalancePhase.ERROR,
                        errorMessage = "Could not parse balance from API response"
                    )
                }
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
        val template = config.cdrApiUrl.trim()
        if (template.isEmpty()) return@withContext Result.success(emptyList())
        val resolvedUrl = applyPlaceholders(template, config)
        if (!isValidHttpUrl(resolvedUrl)) {
            return@withContext Result.failure(IllegalArgumentException("CDR API URL must start with https:// or http://"))
        }

        httpGet(resolvedUrl).mapCatching { body ->
            val records = parseCdrJson(body, config.username.trim())
            SipLogger.info("CDR", "Loaded ${records.size} remote CDR records")
            records
        }.onFailure { err ->
            SipLogger.error("CDR", "Remote CDR fetch failed: ${err.message}")
        }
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
            val targetObj = json.optJSONObject("data") ?: json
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
        val looksLikeHtml = body.startsWith("<") || body.contains("<html", ignoreCase = true) || body.contains("<!doctype", ignoreCase = true)
        if (looksLikeHtml) {
            val labeledHtml = Regex("(?i)(?:balance|credit|wallet)\\s*[:=]\\s*(?:<[^>]+>\\s*)*([A-Za-z$€£৳]{1,4})?\\s*(-?\\d+(?:[.,]\\d{1,4})?)").find(body)
            if (labeledHtml != null && labeledHtml.groupValues[2].isNotEmpty()) {
                val cur = labeledHtml.groupValues[1].ifBlank { fallbackCurrency }
                return labeledHtml.groupValues[2] to cur
            }
            return null
        }

        // Plain text response like "12.50" or "USD 12.50" or "120.00 BDT"
        val plainMatch = Regex("([A-Za-z$€£৳]{1,4})?\\s*(-?\\d+(?:[.,]\\d{1,4})?)\\s*([A-Za-z]{2,4})?").find(body)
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
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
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

    private fun isValidHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("https://") || lower.startsWith("http://")) && url.length > 10
    }

    private fun configureTls(conn: HttpURLConnection) {
        if (conn is javax.net.ssl.HttpsURLConnection) {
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
    }

    private fun httpGet(urlString: String): Result<String> = runCatching {
        var currentUrl = urlString
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json, text/plain")
                setRequestProperty("User-Agent", "DialSip-Android/1.1")
            }
            configureTls(conn)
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
