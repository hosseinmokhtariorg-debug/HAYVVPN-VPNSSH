package com.hayv.vpn.domain.model

enum class ServerStatus {
    ONLINE,
    DEGRADED,
    OFFLINE,
    FULL
}

enum class AppLanguage(val code: String, val isRtl: Boolean) {
    FA("fa", true),
    EN("en", false);

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: FA
    }
}

data class VpnServer(
    val id: String,
    val name: String,
    val countryCode: String,
    val countryNameEn: String,
    val countryNameFa: String,
    val region: String,
    val host: String = "",
    val sshPort: Int = 22,
    val maxSessions: Int = 5,
    val activeSessions: Int = 0,
    val latencyMs: Int? = null,
    val reliabilityScore: Double = 0.99,
    val status: ServerStatus = ServerStatus.ONLINE,
    val isFavorite: Boolean = false,
    val isSyncedFromBackend: Boolean = false,
) {
    val remainingCapacity: Int
        get() = (maxSessions - activeSessions).coerceAtLeast(0)

    val effectiveStatus: ServerStatus
        get() = when {
            status == ServerStatus.OFFLINE -> ServerStatus.OFFLINE
            remainingCapacity <= 0 -> ServerStatus.FULL
            status == ServerStatus.DEGRADED || (latencyMs != null && latencyMs >= 160) -> ServerStatus.DEGRADED
            else -> ServerStatus.ONLINE
        }

    fun localizedCountry(language: AppLanguage): String =
        if (language == AppLanguage.FA) countryNameFa else countryNameEn
}

sealed interface ConnectionState {
    data object Disconnected : ConnectionState

    data class Reserving(
        val serverName: String? = null,
        val attempt: Int = 1,
        val maxAttempts: Int = 3,
    ) : ConnectionState

    data class Connecting(
        val server: VpnServer,
    ) : ConnectionState

    data class Verifying(
        val server: VpnServer,
    ) : ConnectionState

    data class Connected(
        val server: VpnServer,
        val sessionId: String,
        val verifiedLatencyMs: Int,
    ) : ConnectionState

    data class Reconnecting(
        val reason: String,
        val killSwitchActive: Boolean,
    ) : ConnectionState

    data class KillSwitchBlocking(
        val reason: String,
    ) : ConnectionState

    data object Disconnecting : ConnectionState

    data class Error(
        val message: String,
    ) : ConnectionState
}

data class TrafficStats(
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val durationSeconds: Long = 0L,
    val latencyMs: Int? = null,
    val throughputHistoryKbps: List<Float> = emptyList(),
) {
    val totalSpeedKbps: Float
        get() = (uploadSpeedBps + downloadSpeedBps) / 1024f
}

data class AppSettings(
    val language: AppLanguage = AppLanguage.FA,
    val killSwitchEnabled: Boolean = true,
    val autoConnectEnabled: Boolean = false,
    val smartConnectEnabled: Boolean = true,
    val backendBaseUrl: String = "",
    val hasAdminPin: Boolean = false,
    val hasAdminToken: Boolean = false,
    val hasEnrollmentKey: Boolean = false,
    val keepDiagnosticLogs: Boolean = true,
    val selectedServerId: String? = null,
)

enum class LogLevel { INFO, WARN, ERROR }

data class DiagnosticLogEntry(
    val id: Long,
    val timestampMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
)

/**
 * Credential-free session lease issued by the backend.
 * SSH credentials and host keys remain strictly on the backend.
 */
class SessionReservation(
    val sessionId: String,
    val server: VpnServer,
    var sessionTokenChars: CharArray?,
    val tunnelWsUrl: String,
    val expiresAtEpochMs: Long,
) {
    fun peekSessionToken(): String =
        sessionTokenChars?.let { String(it) } ?: ""

    fun wipeSecrets() {
        sessionTokenChars?.fill('\u0000')
        sessionTokenChars = null
    }
}
