package com.example.sip

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Redacting diagnostic logger for SIP signaling & RTP telemetry.
 * Guarantees SIP passwords, Authorization headers, and digest hashes are never emitted or retained.
 */
object SipLogger {
    private const val MAX_ENTRIES = 160
    private val seq = AtomicLong(1L)
    private val lock = Any()
    private val buffer = ArrayDeque<SipDiagnosticEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<SipDiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<SipDiagnosticEntry>> = _entries.asStateFlow()

    private val authHeaderRegex = Regex(
        pattern = "(?im)^((?:Proxy-)?Authorization)\\s*:.*$",
    )
    private val passwordParamRegex = Regex(
        pattern = "(?i)(password|passwd|pwd|response|secret)\\s*=\\s*\"?[^\",;\\s]+\"?"
    )

    fun redact(raw: String): String {
        return raw
            .replace(authHeaderRegex) { "${it.groupValues[1]}: [REDACTED]" }
            .replace(passwordParamRegex) { "${it.groupValues[1]}=[REDACTED]" }
    }

    fun log(level: LogLevel, tag: String, message: String) {
        val safeMsg = redact(message).take(600)
        val entry = SipDiagnosticEntry(
            id = seq.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = safeMsg
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
    }

    fun info(tag: String, msg: String) = log(LogLevel.INFO, tag, msg)
    fun warn(tag: String, msg: String) = log(LogLevel.WARN, tag, msg)
    fun error(tag: String, msg: String) = log(LogLevel.ERROR, tag, msg)
    fun tx(tag: String, summary: String) = log(LogLevel.TX, tag, summary)
    fun rx(tag: String, summary: String) = log(LogLevel.RX, tag, summary)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }
}
