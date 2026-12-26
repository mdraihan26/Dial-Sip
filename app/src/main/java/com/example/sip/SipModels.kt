package com.example.sip

enum class SipTransport(val sipValue: String, val label: String, val defaultPortHint: Int) {
    AUTO("AUTO", "Auto (UDP / TCP failover)", 5060),
    UDP("UDP", "UDP (Lowest latency / 2G friendly)", 5060),
    TCP("TCP", "TCP (Reliable signaling)", 5060),
    TLS("TLS", "TLS (Encrypted signaling)", 5061)
}

enum class SipCodec(
    val sdpName: String,
    val payloadType: Int,
    val clockRate: Int,
    val label: String,
    val bandwidthKbps: Int,
    val nativelySupported: Boolean,
    val note: String
) {
    PCMU(
        sdpName = "PCMU",
        payloadType = 0,
        clockRate = 8000,
        label = "G.711 μ-law (PCMU)",
        bandwidthKbps = 64,
        nativelySupported = true,
        note = "Built-in real-time codec • Wide PBX compatibility"
    ),
    PCMA(
        sdpName = "PCMA",
        payloadType = 8,
        clockRate = 8000,
        label = "G.711 A-law (PCMA)",
        bandwidthKbps = 64,
        nativelySupported = true,
        note = "Built-in real-time codec • Preferred in Asia/Europe"
    ),
    G729(
        sdpName = "G729",
        payloadType = 18,
        clockRate = 8000,
        label = "G.729 (Low Bandwidth)",
        bandwidthKbps = 8,
        nativelySupported = false,
        note = "Best for 2G — requires licensed native module or server transcoding"
    ),
    OPUS(
        sdpName = "opus",
        payloadType = 111,
        clockRate = 48000,
        label = "Opus (HD Adaptive)",
        bandwidthKbps = 24,
        nativelySupported = false,
        note = "Requires native libopus module or compatible server support"
    )
}

data class SipAccountConfig(
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val serverHost: String = "",
    val port: String = "5060",
    val transport: SipTransport = SipTransport.AUTO,
    val displayName: String = "",
    val authUsername: String = "",
    val registrationExpirySec: Int = 120,
    val keepAliveIntervalSec: Int = 25,
    val enabledCodecs: List<SipCodec> = listOf(SipCodec.PCMU, SipCodec.PCMA),
    val autoCodecByNetwork: Boolean = true,
    val lowBandwidthMode: Boolean = true,
    val balanceApiUrl: String = "",
    val cdrApiUrl: String = "",
    val rechargeUrl: String = "",
    val balanceCurrency: String = "৳",
    val ratePerMinute: Double = 0.30,
    val initialBalanceText: String = "",
    val isActiveAccount: Boolean = true
) {
    val effectiveHost: String
        get() = serverHost.trim().ifBlank { domain.trim() }

    val effectivePort: Int?
        get() = port.trim().ifBlank { "5060" }.toIntOrNull()?.takeIf { it in 1..65535 }

    val effectiveAuthUser: String
        get() = authUsername.trim().ifBlank { username.trim() }

    val isConfigured: Boolean
        get() = isActiveAccount &&
            username.trim().isNotEmpty() &&
            domain.trim().isNotEmpty() &&
            effectivePort != null

    val hasBalanceApi: Boolean
        get() = balanceApiUrl.trim().isNotEmpty()

    val hasCdrApi: Boolean
        get() = cdrApiUrl.trim().isNotEmpty()

    val maskedSummary: String
        get() = if (username.isBlank()) "Not configured" else "${username.trim()}@${domain.trim()}"
}

enum class BalancePhase {
    UNCONFIGURED,
    LOADING,
    LOADED,
    ERROR
}

data class LiveBalanceState(
    val phase: BalancePhase = BalancePhase.UNCONFIGURED,
    val amountText: String = "",
    val currency: String = "",
    val updatedAtMs: Long? = null,
    val sourceNote: String = "",
    val errorMessage: String? = null,
    val needsPortalAuth: Boolean = false
)

data class CdrRecord(
    val id: String,
    val callId: String,
    val source: String,
    val destination: String,
    val direction: String, // "INCOMING", "OUTGOING", "MISSED", "REJECTED"
    val disposition: String, // "ANSWERED", "NO ANSWER", "BUSY", "FAILED"
    val timestampMs: Long,
    val durationSec: Int,
    val billSec: Int,
    val codec: String = "PCMU",
    val costText: String = "",
    val hangupCause: String = "",
    val isRemote: Boolean = false
)

enum class RegistrationPhase {
    UNCONFIGURED,
    OFFLINE,
    CONNECTING,
    REGISTERED,
    AUTH_FAILED,
    ERROR
}

data class SipRegistrationState(
    val phase: RegistrationPhase = RegistrationPhase.UNCONFIGURED,
    val statusMessage: String = "Account not configured",
    val lastResponseCode: Int? = null,
    val lastRegisteredAtMs: Long? = null,
    val nextRefreshInSec: Int? = null,
    val reconnectAttempt: Int = 0,
    val activeTransport: SipTransport? = null,
    val activeEndpoint: String = "",
    val rttMs: Long? = null,
    val lastError: String? = null
) {
    val isOnline: Boolean get() = phase == RegistrationPhase.REGISTERED
}

enum class SipCallDirection { INCOMING, OUTGOING }

enum class SipCallState {
    IDLE,
    DIALING,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    ACTIVE,
    ON_HOLD,
    TRANSFERRING,
    ENDED
}

enum class AudioRoute(val label: String) {
    EARPIECE("Earpiece"),
    WIRED_HEADSET("Headset"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth")
}

data class SipCallSession(
    val callId: String,
    val remoteUri: String,
    val remoteNumber: String,
    val remoteDisplayName: String,
    val direction: SipCallDirection,
    val state: SipCallState,
    val startedAtMs: Long = System.currentTimeMillis(),
    val connectedAtMs: Long? = null,
    val isMuted: Boolean = false,
    val isOnHold: Boolean = false,
    val isRecording: Boolean = false,
    val recordingPath: String? = null,
    val activeCodec: String = "PCMU",
    val audioRoute: AudioRoute = AudioRoute.EARPIECE,
    val packetsSent: Long = 0,
    val packetsReceived: Long = 0,
    val jitterMs: Int = 0,
    val lastSipCode: Int? = null,
    val statusNote: String? = null,
    val isSpamFlagged: Boolean = false,
    val localTag: String = "",
    val remoteTag: String = "",
    val remoteRtpHost: String = "",
    val remoteRtpPort: Int = 0,
    val negotiatedPt: Int = 0,
    val dtmfPt: Int = 101,
    val inviteBranch: String = "",
    val inviteCSeq: Int = 1,
    val inviteFromHeader: String = "",
    val inviteToHeader: String = "",
    val inviteViaHeaders: List<String> = emptyList(),
    val inviteRecordRoute: List<String> = emptyList(),
    val inviteContactUri: String = ""
) {
    val isRinging: Boolean
        get() = state == SipCallState.INCOMING_RINGING || state == SipCallState.OUTGOING_RINGING

    val isLive: Boolean
        get() = state != SipCallState.IDLE && state != SipCallState.ENDED
}

enum class NetworkTier(val label: String, val recommendedKeepAliveSec: Int, val recommendedExpirySec: Int) {
    NONE("No Internet", 0, 120),
    GEN_2G("2G / Slow Cellular", 20, 180),
    GEN_3G("3G Cellular", 25, 150),
    GEN_4G_5G("4G / 5G", 28, 120),
    WIFI("Wi-Fi", 25, 120),
    OTHER("Mobile / Ethernet", 25, 120)
}

enum class LogLevel { INFO, TX, RX, WARN, ERROR }

data class SipDiagnosticEntry(
    val id: Long,
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
)

enum class CarrierAnnouncement(
    val title: String,
    val bnText: String,
    val enText: String
) {
    ON_ANOTHER_CALL(
        title = "Currently on another call",
        bnText = "দুঃখিত, আপনি যাকে কল করেছেন, তিনি এই মুহূর্তে অন্য একটি কলে কথা বলছেন।",
        enText = "Sorry, the number you have dialed is currently on another call."
    ),
    BUSY_NOW(
        title = "Busy now",
        bnText = "দুঃখিত, আপনি যাকে কল করেছেন, তিনি এই মুহূর্তে ব্যস্ত আছেন।",
        enText = "Sorry, the number you have dialed is busy now."
    ),
    SWITCHED_OFF(
        title = "Currently switched off",
        bnText = "দুঃখিত, আপনি যাকে কল করেছেন, তার ফোনটি এই মুহূর্তে বন্ধ রয়েছে।",
        enText = "Sorry, the number you are trying to reach is currently switched off."
    )
}

object SipErrorMapper {
    fun resolveCarrierAnnouncement(
        code: Int,
        reason: String? = null,
        reasonHeaders: String = ""
    ): CarrierAnnouncement? {
        val combined = listOf(reason.orEmpty(), reasonHeaders).joinToString(" ").lowercase()
        if (code == 182 ||
            combined.contains("another call") ||
            combined.contains("on-another-call") ||
            combined.contains("in a call") ||
            combined.contains("on a call") ||
            combined.contains("call waiting")
        ) {
            return CarrierAnnouncement.ON_ANOTHER_CALL
        }
        if (code == 486 || code == 600 || code == 603 ||
            combined.contains("busy") ||
            combined.contains("decline") ||
            combined.contains("cause=17") ||
            combined.contains("cause=21")
        ) {
            return CarrierAnnouncement.BUSY_NOW
        }
        if (code == 480 || code == 404 || code == 408 || code == 410 || code == 503 || code == 504 ||
            combined.contains("unavailable") ||
            combined.contains("switched off") ||
            combined.contains("offline") ||
            combined.contains("not found") ||
            combined.contains("unreachable") ||
            combined.contains("absent") ||
            combined.contains("timeout") ||
            combined.contains("cause=18") ||
            combined.contains("cause=19") ||
            combined.contains("cause=20") ||
            combined.contains("cause=27")
        ) {
            return CarrierAnnouncement.SWITCHED_OFF
        }
        return null
    }

    fun describeStatusCode(code: Int, reason: String? = null): String {
        val detail = reason?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return when (code) {
            401 -> "401 Unauthorized — check SIP username or password$detail"
            403 -> "403 Forbidden — server rejected credentials or IP$detail"
            404 -> "404 Not Found — destination number or user unavailable$detail"
            405 -> "405 Method Not Allowed — feature not supported by server$detail"
            407 -> "407 Proxy Auth Required — authentication failed$detail"
            408 -> "408 Request Timeout — server did not respond in time$detail"
            480 -> "480 Temporarily Unavailable — user offline or unreachable$detail"
            486 -> "486 Busy Here — line is busy$detail"
            487 -> "487 Request Terminated — call cancelled$detail"
            488 -> "488 Not Acceptable Here — codec mismatch$detail"
            500 -> "500 Server Internal Error$detail"
            501 -> "501 Not Implemented — feature not supported by server$detail"
            503 -> "503 Service Unavailable — SIP server overloaded or down$detail"
            603 -> "603 Decline — call rejected by remote party$detail"
            else -> "$code ${reason.orEmpty()}".trim()
        }
    }
}
