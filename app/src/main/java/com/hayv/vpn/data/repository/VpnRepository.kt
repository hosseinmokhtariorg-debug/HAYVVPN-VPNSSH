package com.hayv.vpn.data.repository

import com.hayv.vpn.data.preferences.SettingsDataStore
import com.hayv.vpn.data.remote.AdminOverviewDto
import com.hayv.vpn.data.remote.AdminServerUpsertDto
import com.hayv.vpn.data.remote.ApiClientFactory
import com.hayv.vpn.data.remote.DeviceAuthRequestDto
import com.hayv.vpn.data.remote.HayvApiService
import com.hayv.vpn.data.remote.ReserveSessionRequestDto
import com.hayv.vpn.data.remote.ServerDto
import com.hayv.vpn.data.remote.SessionReservationResponseDto
import com.hayv.vpn.data.remote.SmartConnectRequestDto
import com.hayv.vpn.data.security.DiagnosticLogStore
import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.SessionReservation
import com.hayv.vpn.domain.model.VpnServer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

sealed interface SyncState {
    data object Unconfigured : SyncState
    data object Syncing : SyncState
    data class Live(val onlineCount: Int, val totalCount: Int) : SyncState
    data class Error(val message: String) : SyncState
}

class SessionRevokedOrExpiredException(message: String) : IllegalStateException(message)

class VpnRepository(
    private val settingsStore: SettingsDataStore,
) {
    private val _rawServers = MutableStateFlow(PlannedServerCatalog.servers)
    private val _syncState = MutableStateFlow<SyncState>(SyncState.Unconfigured)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    val serversFlow: Flow<List<VpnServer>> = combine(
        _rawServers,
        settingsStore.favoriteIdsFlow,
    ) { servers, favorites ->
        servers.map { it.copy(isFavorite = it.id in favorites) }
    }

    suspend fun refreshServers(): Result<List<VpnServer>> {
        val settings = settingsStore.settingsFlow.first()
        val baseUrl = settings.backendBaseUrl
        if (baseUrl.isBlank()) {
            _rawServers.value = PlannedServerCatalog.servers
            _syncState.value = SyncState.Unconfigured
            return Result.failure(IllegalStateException("Backend HTTPS URL is not configured"))
        }

        val api = ApiClientFactory.create(baseUrl)
            ?: run {
                val msg = "Backend URL must be a valid https:// endpoint"
                _syncState.value = SyncState.Error(msg)
                return Result.failure(IllegalArgumentException(msg))
            }

        _syncState.value = SyncState.Syncing
        return runCatching {
            val response = api.getServers()
            val mapped = response.servers.map { it.toDomain() }
            _rawServers.value = mapped
            _syncState.value = SyncState.Live(
                onlineCount = response.onlineCount,
                totalCount = response.total,
            )
            DiagnosticLogStore.info("API", "Synced ${mapped.size} servers (${response.onlineCount} online)")
            mapped
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to reach backend"
            _syncState.value = SyncState.Error(msg)
            DiagnosticLogStore.warn("API", "Server sync failed: $msg")
        }
    }

    private suspend fun ensureClientBearer(api: HayvApiService, deviceHash: String): String {
        val cached = settingsStore.getValidClientToken()
        if (!cached.isNullOrBlank()) return "Bearer $cached"
        val enrollmentKey = settingsStore.getDecryptedEnrollmentKey()
            ?.trim()
            .orEmpty()
        if (enrollmentKey.isBlank()) {
            throw IllegalStateException("Client enrollment key not configured (set in Settings -> Server Management)")
        }
        val authResp = api.registerDevice(
            enrollmentKey = enrollmentKey,
            request = DeviceAuthRequestDto(deviceHash = deviceHash),
        )
        settingsStore.saveClientToken(authResp.clientToken, authResp.expiresAtEpochMs)
        return "Bearer ${authResp.clientToken}"
    }

    suspend fun reserveManualSession(serverId: String): Result<SessionReservation> {
        val settings = settingsStore.settingsFlow.first()
        val baseUrl = settings.backendBaseUrl.trimEnd('/')
        val api = ApiClientFactory.create(baseUrl)
            ?: return Result.failure(IllegalStateException("Backend HTTPS URL is not configured"))

        val deviceHash = settingsStore.getOrCreateAnonymousDeviceHash()
        return runCatching {
            val bearer = ensureClientBearer(api, deviceHash)
            val dto = api.reserveSession(
                bearerToken = bearer,
                request = ReserveSessionRequestDto(
                    serverId = serverId,
                    deviceHash = deviceHash,
                ),
            )
            dto.toSessionReservation(baseUrl)
        }
    }

    suspend fun reserveSmartConnectSession(excludeServerIds: Set<String>): Result<SessionReservation> {
        val settings = settingsStore.settingsFlow.first()
        val baseUrl = settings.backendBaseUrl.trimEnd('/')
        val api = ApiClientFactory.create(baseUrl)
            ?: return Result.failure(IllegalStateException("Backend HTTPS URL is not configured"))

        val deviceHash = settingsStore.getOrCreateAnonymousDeviceHash()
        return runCatching {
            val bearer = ensureClientBearer(api, deviceHash)
            val dto = api.smartConnectReserve(
                bearerToken = bearer,
                request = SmartConnectRequestDto(
                    deviceHash = deviceHash,
                    excludeServerIds = excludeServerIds.toList(),
                ),
            )
            dto.toSessionReservation(baseUrl)
        }
    }

    suspend fun sendHeartbeat(sessionId: String, sessionToken: String): Result<Unit> {
        val settings = settingsStore.settingsFlow.first()
        val api = ApiClientFactory.create(settings.backendBaseUrl)
            ?: return Result.failure(IllegalStateException("Backend URL unavailable"))
        return runCatching {
            val resp = api.heartbeatSession("Bearer $sessionToken", sessionId)
            if (resp.code() in listOf(401, 403, 404, 410)) {
                throw SessionRevokedOrExpiredException("Session rejected by backend (${resp.code()})")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Heartbeat HTTP ${resp.code()}")
            }
        }
    }

    suspend fun releaseSession(sessionId: String, sessionToken: String): Result<Unit> {
        val settings = settingsStore.settingsFlow.first()
        val api = ApiClientFactory.create(settings.backendBaseUrl)
            ?: return Result.failure(IllegalStateException("Backend URL unavailable"))
        return runCatching {
            api.releaseSession("Bearer $sessionToken", sessionId)
            Unit
        }
    }

    suspend fun adminOverview(): Result<AdminOverviewDto> {
        val settings = settingsStore.settingsFlow.first()
        val api = ApiClientFactory.create(settings.backendBaseUrl)
            ?: return Result.failure(IllegalStateException("Invalid HTTPS backend URL"))
        val token = settingsStore.getDecryptedAdminToken()
            ?: return Result.failure(IllegalStateException("Admin Bearer token not set"))
        return runCatching { api.adminOverview("Bearer $token") }
    }

    suspend fun adminCreateServer(payload: AdminServerUpsertDto): Result<VpnServer> {
        val settings = settingsStore.settingsFlow.first()
        val api = ApiClientFactory.create(settings.backendBaseUrl)
            ?: return Result.failure(IllegalStateException("Invalid HTTPS backend URL"))
        val token = settingsStore.getDecryptedAdminToken()
            ?: return Result.failure(IllegalStateException("Admin Bearer token not set"))
        return runCatching {
            api.adminCreateServer("Bearer $token", payload).toDomain()
        }
    }

    suspend fun adminDeleteServer(serverId: String): Result<Unit> {
        val settings = settingsStore.settingsFlow.first()
        val api = ApiClientFactory.create(settings.backendBaseUrl)
            ?: return Result.failure(IllegalStateException("Invalid HTTPS backend URL"))
        val token = settingsStore.getDecryptedAdminToken()
            ?: return Result.failure(IllegalStateException("Admin Bearer token not set"))
        return runCatching {
            api.adminDeleteServer("Bearer $token", serverId)
        }
    }

    private fun ServerDto.toDomain(): VpnServer {
        val mappedStatus = when (status.lowercase()) {
            "online" -> ServerStatus.ONLINE
            "degraded", "weak" -> ServerStatus.DEGRADED
            "full" -> ServerStatus.FULL
            else -> ServerStatus.OFFLINE
        }
        return VpnServer(
            id = id,
            name = name,
            countryCode = countryCode,
            countryNameEn = countryNameEn,
            countryNameFa = countryNameFa,
            region = region,
            maxSessions = maxSessions,
            activeSessions = activeSessions,
            latencyMs = latencyMs,
            reliabilityScore = reliabilityScore,
            status = mappedStatus,
            isFavorite = false,
            isSyncedFromBackend = true,
        )
    }

    private fun SessionReservationResponseDto.toSessionReservation(httpsBaseUrl: String): SessionReservation {
        val wsBase = httpsBaseUrl.replaceFirst("https://", "wss://", ignoreCase = true)
        val normalizedPath = tunnelWsPath.trimStart('/')
        return SessionReservation(
            sessionId = sessionId,
            server = server.toDomain(),
            sessionTokenChars = sessionToken.toCharArray(),
            tunnelWsUrl = "$wsBase/$normalizedPath",
            expiresAtEpochMs = expiresAtEpochMs,
        )
    }
}
