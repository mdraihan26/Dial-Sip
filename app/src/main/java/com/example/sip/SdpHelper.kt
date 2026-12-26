package com.example.sip

/**
 * RFC 4566 SDP builder & parser for audio session negotiation.
 */
object SdpHelper {
    data class RemoteMedia(
        val host: String,
        val port: Int,
        val payloadTypes: List<Int>,
        val codecNamesByPt: Map<Int, String>,
        val dtmfPt: Int,
        val direction: String
    )

    fun buildAudioSdp(
        localIp: String,
        localRtpPort: Int,
        codecs: List<SipCodec>,
        hold: Boolean = false,
        sessionId: Long = System.currentTimeMillis() / 1000L
    ): String {
        // Always include natively supported audio codecs so RTP audio works reliably.
        val supportedCodecs = codecs.filter { it.nativelySupported }.ifEmpty {
            listOf(SipCodec.PCMU, SipCodec.PCMA)
        }
        val pts = supportedCodecs.map { it.payloadType.toString() } + "101"
        val direction = if (hold) "sendonly" else "sendrecv"

        val sb = StringBuilder()
        sb.append("v=0\r\n")
        sb.append("o=DialSip $sessionId $sessionId IN IP4 $localIp\r\n")
        sb.append("s=Dial Sip Audio Call\r\n")
        sb.append("c=IN IP4 $localIp\r\n")
        sb.append("t=0 0\r\n")
        sb.append("m=audio $localRtpPort RTP/AVP ${pts.joinToString(" ")}\r\n")
        supportedCodecs.forEach { codec ->
            sb.append("a=rtpmap:${codec.payloadType} ${codec.sdpName}/${codec.clockRate}\r\n")
        }
        sb.append("a=rtpmap:101 telephone-event/8000\r\n")
        sb.append("a=fmtp:101 0-16\r\n")
        sb.append("a=ptime:20\r\n")
        sb.append("a=$direction\r\n")
        return sb.toString()
    }

    fun parseRemoteMedia(sdp: String): RemoteMedia? {
        if (sdp.isBlank()) return null
        val lines = sdp.replace("\r\n", "\n").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        var sessionHost = ""
        var mediaHost = ""
        var rtpPort = 0
        val pts = mutableListOf<Int>()
        val codecMap = mutableMapOf<Int, String>()
        var dtmfPt = 101
        var direction = "sendrecv"
        var inAudioSection = false

        for (line in lines) {
            when {
                line.startsWith("c=IN IP4 ") -> {
                    val ip = line.removePrefix("c=IN IP4 ").trim().substringBefore('/')
                    if (inAudioSection) mediaHost = ip else sessionHost = ip
                }
                line.startsWith("m=audio ") -> {
                    inAudioSection = true
                    val parts = line.split(Regex("\\s+"))
                    rtpPort = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    pts.clear()
                    for (i in 3 until parts.size) {
                        parts[i].toIntOrNull()?.let { pts.add(it) }
                    }
                }
                line.startsWith("m=") -> {
                    inAudioSection = false
                }
                inAudioSection && line.startsWith("a=rtpmap:") -> {
                    val payload = line.removePrefix("a=rtpmap:").trim()
                    val pt = payload.substringBefore(' ').toIntOrNull()
                    val encoding = payload.substringAfter(' ', "").substringBefore('/').trim()
                    if (pt != null && encoding.isNotEmpty()) {
                        codecMap[pt] = encoding.uppercase()
                        if (encoding.equals("telephone-event", ignoreCase = true)) {
                            dtmfPt = pt
                        }
                    }
                }
                inAudioSection && (line == "a=sendonly" || line == "a=recvonly" || line == "a=inactive" || line == "a=sendrecv") -> {
                    direction = line.removePrefix("a=")
                }
            }
        }

        val resolvedHost = mediaHost.ifBlank { sessionHost }
        if (resolvedHost.isBlank() || rtpPort <= 0) return null
        return RemoteMedia(
            host = resolvedHost,
            port = rtpPort,
            payloadTypes = pts,
            codecNamesByPt = codecMap,
            dtmfPt = dtmfPt,
            direction = direction
        )
    }

    fun chooseNegotiatedCodec(remote: RemoteMedia, preferred: List<SipCodec>): SipCodec {
        val enabled = preferred.filter { it.nativelySupported }.ifEmpty {
            listOf(SipCodec.PCMU, SipCodec.PCMA)
        }
        for (codec in enabled) {
            if (remote.payloadTypes.contains(codec.payloadType)) return codec
        }
        return if (remote.payloadTypes.contains(SipCodec.PCMA.payloadType)) SipCodec.PCMA else SipCodec.PCMU
    }
}
