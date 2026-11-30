package com.hayv.vpn.data.security

import com.hayv.vpn.domain.model.DiagnosticLogEntry
import com.hayv.vpn.domain.model.LogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * In-memory privacy-preserving diagnostic logger.
 * Strips tokens, passwords, private keys, and authorization headers before recording.
 */
object DiagnosticLogStore {
    private const val MAX_ENTRIES = 250
    private val idCounter = AtomicLong(1L)

    @Volatile
    var loggingEnabled: Boolean = true

    private val _logs = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticLogEntry>> = _logs.asStateFlow()

    private val secretPatterns = listOf(
        Regex("(?i)(bearer\\s+)[A-Za-z0-9._\\-+/=]+"),
        Regex("(?i)(password|passwd|secret|token|ssh_password|ssh_private_key)\\s*[:=]\\s*[^\\s,;\"']+"),
        Regex("-----BEGIN [A-Z ]+PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]+PRIVATE KEY-----")
    )

    fun log(level: LogLevel, tag: String, rawMessage: String) {
        if (!loggingEnabled) return
        val sanitized = sanitize(rawMessage)
        val entry = DiagnosticLogEntry(
            id = idCounter.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = sanitized,
        )
        synchronized(this) {
            val next = (_logs.value + entry).takeLast(MAX_ENTRIES)
            _logs.value = next
        }
    }

    fun info(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun warn(tag: String, message: String) = log(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = log(LogLevel.ERROR, tag, message)

    fun clear() {
        synchronized(this) {
            _logs.value = emptyList()
        }
    }

    fun sanitize(input: String): String {
        var result = input
        for (pattern in secretPatterns) {
            result = pattern.replace(result) { match ->
                if (match.groups.size > 1 && match.groups[1] != null) {
                    "${match.groups[1]!!.value}[REDACTED]"
                } else {
                    "[REDACTED]"
                }
            }
        }
        return result
    }
}
