package com.example.sip

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Parsed RFC 3261 SIP request or response message.
 */
data class SipMessage(
    val startLine: String,
    val isResponse: Boolean,
    val statusCode: Int = 0,
    val reasonPhrase: String = "",
    val method: String = "",
    val requestUri: String = "",
    val headers: Map<String, List<String>>,
    val body: String = ""
) {
    fun header(name: String): String? {
        val canonical = normalizeHeaderName(name)
        return headers[canonical]?.firstOrNull()
    }

    fun headerValues(name: String): List<String> {
        val canonical = normalizeHeaderName(name)
        return headers[canonical].orEmpty()
    }

    val callId: String get() = header("call-id").orEmpty().trim()
    val from: String get() = header("from").orEmpty().trim()
    val to: String get() = header("to").orEmpty().trim()
    val cSeqRaw: String get() = header("cseq").orEmpty().trim()
    val cSeqNumber: Int get() = cSeqRaw.substringBefore(' ').trim().toIntOrNull() ?: 1
    val cSeqMethod: String get() = cSeqRaw.substringAfter(' ', "").trim().uppercase()
    val contact: String get() = header("contact").orEmpty().trim()
    val viaList: List<String> get() = headerValues("via")
    val recordRouteList: List<String> get() = headerValues("record-route")
    val expires: Int? get() = header("expires")?.trim()?.toIntOrNull()

    fun summary(): String {
        return "$startLine | Call-ID=${callId.take(18)} | CSeq=$cSeqRaw"
    }

    companion object {
        private val compactMap = mapOf(
            "i" to "call-id",
            "f" to "from",
            "t" to "to",
            "v" to "via",
            "m" to "contact",
            "l" to "content-length",
            "c" to "content-type",
            "k" to "supported",
            "s" to "subject",
            "e" to "content-encoding",
            "o" to "event"
        )

        fun normalizeHeaderName(name: String): String {
            val lower = name.trim().lowercase()
            return compactMap[lower] ?: lower
        }

        fun parse(raw: String): SipMessage? {
            val normalized = raw.replace("\r\n", "\n")
            val sepIdx = normalized.indexOf("\n\n")
            val headerSection = if (sepIdx >= 0) normalized.substring(0, sepIdx) else normalized
            val bodySection = if (sepIdx >= 0) normalized.substring(sepIdx + 2) else ""
            val lines = headerSection.split("\n").filter { it.isNotBlank() }
            if (lines.isEmpty()) return null

            val startLine = lines.first().trim()
            val headerMap = LinkedHashMap<String, MutableList<String>>()
            var lastKey: String? = null
            for (i in 1 until lines.size) {
                val line = lines[i]
                if ((line.startsWith(' ') || line.startsWith('\t')) && lastKey != null) {
                    val list = headerMap[lastKey]!!
                    list[list.lastIndex] = list.last() + " " + line.trim()
                } else {
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val key = normalizeHeaderName(line.substring(0, colon))
                    val value = line.substring(colon + 1).trim()
                    headerMap.getOrPut(key) { mutableListOf() }.add(value)
                    lastKey = key
                }
            }

            return if (startLine.startsWith("SIP/2.0", ignoreCase = true)) {
                val parts = startLine.split(" ", limit = 3)
                val code = parts.getOrNull(1)?.toIntOrNull() ?: return null
                val reason = parts.getOrNull(2).orEmpty()
                SipMessage(
                    startLine = startLine,
                    isResponse = true,
                    statusCode = code,
                    reasonPhrase = reason,
                    headers = headerMap,
                    body = bodySection
                )
            } else {
                val parts = startLine.split(" ", limit = 3)
                if (parts.size < 2) return null
                SipMessage(
                    startLine = startLine,
                    isResponse = false,
                    method = parts[0].uppercase(),
                    requestUri = parts[1],
                    headers = headerMap,
                    body = bodySection
                )
            }
        }

        fun extractTag(headerValue: String): String {
            val match = Regex(";\\s*tag=([^;>\\s]+)", RegexOption.IGNORE_CASE).find(headerValue)
            return match?.groupValues?.get(1).orEmpty()
        }

        fun extractUri(headerValue: String): String {
            val angle = Regex("<([^>]+)>").find(headerValue)
            if (angle != null) return angle.groupValues[1].trim()
            return headerValue.substringBefore(';').trim()
        }

        fun extractDisplayName(headerValue: String): String {
            val beforeAngle = headerValue.substringBefore('<').trim()
            return beforeAngle.trim('"').trim()
        }

        fun extractUserFromUri(uri: String): String {
            val cleaned = uri.removePrefix("sip:").removePrefix("sips:")
            return cleaned.substringBefore('@').substringBefore(';').substringBefore(':').trim()
        }

        fun extractContactExpires(contactHeader: String): Int? {
            val match = Regex(";\\s*expires=(\\d+)", RegexOption.IGNORE_CASE).find(contactHeader)
            return match?.groupValues?.get(1)?.toIntOrNull()
        }

        fun extractViaReceived(viaHeader: String): String? {
            val match = Regex(";\\s*received=([^;\\s]+)", RegexOption.IGNORE_CASE).find(viaHeader)
            return match?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        }

        fun extractViaRport(viaHeader: String): Int? {
            val match = Regex(";\\s*rport=(\\d+)", RegexOption.IGNORE_CASE).find(viaHeader)
            return match?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..65535 }
        }

        fun formatHostForUri(host: String): String {
            val trimmed = host.trim()
            return if (trimmed.contains(':') && !trimmed.startsWith('[')) "[$trimmed]" else trimmed
        }

        fun generateToken(bytes: Int = 8): String {
            val arr = ByteArray(bytes)
            SecureRandom().nextBytes(arr)
            return arr.joinToString("") { "%02x".format(it) }
        }

        fun generateBranch(): String = "z9hG4bK${generateToken(8)}"

        fun formatRequest(
            method: String,
            requestUri: String,
            headers: List<Pair<String, String>>,
            body: String = ""
        ): String {
            val sb = StringBuilder()
            sb.append("$method $requestUri SIP/2.0\r\n")
            headers.forEach { (k, v) ->
                if (!k.equals("Content-Length", ignoreCase = true)) {
                    sb.append("$k: $v\r\n")
                }
            }
            val bodyBytes = body.toByteArray(Charsets.UTF_8)
            sb.append("Content-Length: ${bodyBytes.size}\r\n\r\n")
            if (body.isNotEmpty()) sb.append(body)
            return sb.toString()
        }

        fun formatResponse(
            statusCode: Int,
            reasonPhrase: String,
            headers: List<Pair<String, String>>,
            body: String = ""
        ): String {
            val sb = StringBuilder()
            sb.append("SIP/2.0 $statusCode $reasonPhrase\r\n")
            headers.forEach { (k, v) ->
                if (!k.equals("Content-Length", ignoreCase = true)) {
                    sb.append("$k: $v\r\n")
                }
            }
            val bodyBytes = body.toByteArray(Charsets.UTF_8)
            sb.append("Content-Length: ${bodyBytes.size}\r\n\r\n")
            if (body.isNotEmpty()) sb.append(body)
            return sb.toString()
        }
    }
}

/**
 * RFC 2617 / RFC 7616 SIP Digest Authentication helper.
 */
object SipDigestAuth {
    data class Challenge(
        val realm: String,
        val nonce: String,
        val qop: String?,
        val opaque: String?,
        val algorithm: String,
        val isProxy: Boolean,
        val stale: Boolean = false
    )

    fun parseChallenge(response: SipMessage): Challenge? {
        val proxyHeader = response.header("proxy-authenticate")
        val wwwHeader = response.header("www-authenticate")
        val raw = wwwHeader ?: proxyHeader ?: return null
        val isProxy = wwwHeader == null && proxyHeader != null
        if (!raw.trimStart().startsWith("Digest", ignoreCase = true)) return null

        val params = parseParams(raw.substringAfter(' ', ""))
        val realm = params["realm"] ?: return null
        val nonce = params["nonce"] ?: return null
        return Challenge(
            realm = realm,
            nonce = nonce,
            qop = params["qop"],
            opaque = params["opaque"],
            algorithm = params["algorithm"] ?: "MD5",
            isProxy = isProxy,
            stale = params["stale"].equals("true", ignoreCase = true)
        )
    }

    fun buildAuthorizationHeader(
        challenge: Challenge,
        username: String,
        password: String,
        method: String,
        uri: String,
        ncValue: Int = 1,
        cnonceValue: String = SipMessage.generateToken(6)
    ): Pair<String, String> {
        val headerName = if (challenge.isProxy) "Proxy-Authorization" else "Authorization"
        val useMd5Sess = challenge.algorithm.equals("MD5-sess", ignoreCase = true)
        val supportsAuthQop = challenge.qop
            ?.split(',')
            ?.map { it.trim().lowercase() }
            ?.contains("auth") == true

        val ha1Base = md5("$username:${challenge.realm}:$password")
        val ha1 = if (useMd5Sess) md5("$ha1Base:${challenge.nonce}:$cnonceValue") else ha1Base
        val ha2 = md5("${method.uppercase()}:$uri")
        val nc = "%08x".format(ncValue)

        val responseHash = if (supportsAuthQop) {
            md5("$ha1:${challenge.nonce}:$nc:$cnonceValue:auth:$ha2")
        } else {
            md5("$ha1:${challenge.nonce}:$ha2")
        }

        val parts = mutableListOf(
            "username=\"$username\"",
            "realm=\"${challenge.realm}\"",
            "nonce=\"${challenge.nonce}\"",
            "uri=\"$uri\"",
            "response=\"$responseHash\"",
            "algorithm=${challenge.algorithm}"
        )
        if (!challenge.opaque.isNullOrEmpty()) {
            parts.add("opaque=\"${challenge.opaque}\"")
        }
        if (supportsAuthQop) {
            parts.add("qop=auth")
            parts.add("nc=$nc")
            parts.add("cnonce=\"$cnonceValue\"")
        }
        return headerName to "Digest ${parts.joinToString(", ")}"
    }

    private fun parseParams(input: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val regex = Regex("([a-zA-Z0-9_-]+)\\s*=\\s*(?:\"([^\"]*)\"|([^,\\s]+))")
        regex.findAll(input).forEach { m ->
            val key = m.groupValues[1].lowercase()
            val value = if (m.groupValues[2].isNotEmpty() || m.value.contains('"')) {
                m.groupValues[2]
            } else {
                m.groupValues[3]
            }
            result[key] = value
        }
        return result
    }

    fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
