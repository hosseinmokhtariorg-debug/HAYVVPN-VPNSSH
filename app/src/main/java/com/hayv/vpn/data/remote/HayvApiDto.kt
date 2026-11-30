package com.hayv.vpn.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class DeviceAuthRequestDto(
    @Json(name = "device_hash") val deviceHash: String,
)

@JsonClass(generateAdapter = true)
data class DeviceAuthResponseDto(
    @Json(name = "client_token") val clientToken: String,
    @Json(name = "expires_at_epoch_ms") val expiresAtEpochMs: Long,
)

@JsonClass(generateAdapter = true)
data class ServerDto(
    @Json(name = "id") val id: String,
    @Json(name = "name") val name: String,
    @Json(name = "country_code") val countryCode: String,
    @Json(name = "country_name_en") val countryNameEn: String,
    @Json(name = "country_name_fa") val countryNameFa: String,
    @Json(name = "region") val region: String,
    @Json(name = "max_sessions") val maxSessions: Int,
    @Json(name = "active_sessions") val activeSessions: Int,
    @Json(name = "remaining_capacity") val remainingCapacity: Int,
    @Json(name = "latency_ms") val latencyMs: Int?,
    @Json(name = "reliability_score") val reliabilityScore: Double,
    @Json(name = "status") val status: String,
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class ServerListResponseDto(
    @Json(name = "servers") val servers: List<ServerDto>,
    @Json(name = "total") val total: Int,
    @Json(name = "online_count") val onlineCount: Int,
)

@JsonClass(generateAdapter = true)
data class ReserveSessionRequestDto(
    @Json(name = "server_id") val serverId: String,
    @Json(name = "device_hash") val deviceHash: String,
)

@JsonClass(generateAdapter = true)
data class SmartConnectRequestDto(
    @Json(name = "device_hash") val deviceHash: String,
    @Json(name = "exclude_server_ids") val excludeServerIds: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class SessionReservationResponseDto(
    @Json(name = "session_id") val sessionId: String,
    @Json(name = "session_token") val sessionToken: String,
    @Json(name = "tunnel_ws_path") val tunnelWsPath: String,
    @Json(name = "server") val server: ServerDto,
    @Json(name = "expires_at_epoch_ms") val expiresAtEpochMs: Long,
)

@JsonClass(generateAdapter = true)
data class SessionActionResponseDto(
    @Json(name = "session_id") val sessionId: String,
    @Json(name = "status") val status: String,
    @Json(name = "expires_at_epoch_ms") val expiresAtEpochMs: Long? = null,
)

@JsonClass(generateAdapter = true)
data class AdminServerUpsertDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "name") val name: String,
    @Json(name = "country_code") val countryCode: String,
    @Json(name = "country_name_en") val countryNameEn: String,
    @Json(name = "country_name_fa") val countryNameFa: String,
    @Json(name = "region") val region: String,
    @Json(name = "host") val host: String,
    @Json(name = "ssh_port") val sshPort: Int = 22,
    @Json(name = "ssh_username") val sshUsername: String,
    @Json(name = "ssh_password") val sshPassword: String? = null,
    @Json(name = "ssh_private_key") val sshPrivateKey: String? = null,
    @Json(name = "ssh_host_fingerprint") val sshHostFingerprint: String,
    @Json(name = "max_sessions") val maxSessions: Int = 5,
    @Json(name = "is_enabled") val isEnabled: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class AdminOverviewDto(
    @Json(name = "total_servers") val totalServers: Int,
    @Json(name = "online_servers") val onlineServers: Int,
    @Json(name = "active_sessions") val activeSessions: Int,
    @Json(name = "total_capacity") val totalCapacity: Int,
)
