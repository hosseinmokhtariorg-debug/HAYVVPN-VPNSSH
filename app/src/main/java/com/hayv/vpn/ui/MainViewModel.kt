package com.hayv.vpn.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hayv.vpn.HayvApplication
import com.hayv.vpn.data.remote.AdminOverviewDto
import com.hayv.vpn.data.remote.AdminServerUpsertDto
import com.hayv.vpn.data.repository.SyncState
import com.hayv.vpn.data.security.DiagnosticLogStore
import com.hayv.vpn.domain.model.AppLanguage
import com.hayv.vpn.domain.model.AppSettings
import com.hayv.vpn.domain.model.ConnectionState
import com.hayv.vpn.domain.model.DiagnosticLogEntry
import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.TrafficStats
import com.hayv.vpn.domain.model.VpnServer
import com.hayv.vpn.domain.usecase.SmartConnectSelector
import com.hayv.vpn.vpn.HayvVpnService
import com.hayv.vpn.vpn.VpnStateHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ServerFilter { ALL, FAVORITES, SMART }

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val servers: List<VpnServer> = emptyList(),
    val selectedServer: VpnServer? = null,
    val quickServers: List<VpnServer> = emptyList(),
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val trafficStats: TrafficStats = TrafficStats(),
    val syncState: SyncState = SyncState.Unconfigured,
    val onlineCount: Int = 0,
    val logs: List<DiagnosticLogEntry> = emptyList(),
    val adminOverview: AdminOverviewDto? = null,
    val adminMessage: String? = null,
    val isAdminBusy: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HayvApplication
    private val settingsStore = app.settingsStore
    private val repository = app.vpnRepository

    private val _adminOverview = MutableStateFlow<AdminOverviewDto?>(null)
    private val _adminMessage = MutableStateFlow<String?>(null)
    private val _isAdminBusy = MutableStateFlow(false)

    val uiState: StateFlow<MainUiState> = combine(
        settingsStore.settingsFlow,
        repository.serversFlow,
        VpnStateHolder.connectionState,
        VpnStateHolder.trafficStats,
        repository.syncState,
        DiagnosticLogStore.logs,
        _adminOverview,
        _adminMessage,
        _isAdminBusy,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val settings = values[0] as AppSettings
        @Suppress("UNCHECKED_CAST")
        val servers = values[1] as List<VpnServer>
        val connState = values[2] as ConnectionState
        val traffic = values[3] as TrafficStats
        val sync = values[4] as SyncState
        @Suppress("UNCHECKED_CAST")
        val logs = values[5] as List<DiagnosticLogEntry>
        val adminOv = values[6] as AdminOverviewDto?
        val adminMsg = values[7] as String?
        val adminBusy = values[8] as Boolean

        val selected = when (connState) {
            is ConnectionState.Connected -> connState.server
            is ConnectionState.Connecting -> connState.server
            is ConnectionState.Verifying -> connState.server
            else -> servers.firstOrNull { it.id == settings.selectedServerId }
                ?: SmartConnectSelector.rankCandidates(servers).firstOrNull()
                ?: servers.firstOrNull()
        }

        val quick = buildList {
            selected?.let { add(it) }
            val candidates = servers.filter { it.id != selected?.id }
            addAll(candidates.take(3 - size))
        }.take(3)

        val online = servers.count { it.effectiveStatus == ServerStatus.ONLINE }

        MainUiState(
            settings = settings,
            servers = servers,
            selectedServer = selected,
            quickServers = quick,
            connectionState = connState,
            trafficStats = traffic,
            syncState = sync,
            onlineCount = online,
            logs = logs,
            adminOverview = adminOv,
            adminMessage = adminMsg,
            isAdminBusy = adminBusy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(),
    )

    init {
        viewModelScope.launch {
            repository.refreshServers()
            val settings = settingsStore.settingsFlow.first()
            if (settings.autoConnectEnabled &&
                settings.backendBaseUrl.isNotBlank() &&
                VpnStateHolder.connectionState.value is ConnectionState.Disconnected
            ) {
                val prepareIntent = VpnService.prepare(app)
                if (prepareIntent == null) {
                    startVpnTunnel(smartConnect = true, serverId = settings.selectedServerId)
                }
            }
        }
    }

    fun refreshServers() {
        viewModelScope.launch {
            repository.refreshServers()
        }
    }

    fun selectServer(server: VpnServer) {
        viewModelScope.launch {
            settingsStore.setSelectedServerId(server.id)
            settingsStore.setSmartConnect(false)
        }
    }

    fun enableSmartConnect() {
        viewModelScope.launch {
            settingsStore.setSmartConnect(true)
        }
    }

    fun toggleFavorite(serverId: String) {
        viewModelScope.launch {
            settingsStore.toggleFavorite(serverId)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsStore.setLanguage(language)
        }
    }

    fun setKillSwitch(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setKillSwitch(enabled)
            val state = VpnStateHolder.connectionState.value
            if (state !is ConnectionState.Disconnected && state !is ConnectionState.Error) {
                runCatching {
                    app.startService(HayvVpnService.updateKillSwitchIntent(app, enabled))
                }
            }
        }
    }

    fun setAutoConnect(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setAutoConnect(enabled)
        }
    }

    fun setKeepLogs(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setKeepLogs(enabled)
        }
    }

    fun clearLogs() {
        DiagnosticLogStore.clear()
    }

    fun toggleConnection(
        onNeedVpnPermission: (Intent) -> Unit,
        onNeedBackendConfig: () -> Unit,
    ) {
        val current = VpnStateHolder.connectionState.value
        val isActive = current !is ConnectionState.Disconnected && current !is ConnectionState.Error
        if (isActive) {
            stopVpnTunnel()
            return
        }

        val state = uiState.value
        if (state.settings.backendBaseUrl.isBlank()) {
            onNeedBackendConfig()
            return
        }

        val prepareIntent = VpnService.prepare(app)
        if (prepareIntent != null) {
            onNeedVpnPermission(prepareIntent)
            return
        }

        startVpnTunnel(
            smartConnect = state.settings.smartConnectEnabled,
            serverId = state.selectedServer?.id,
        )
    }

    fun startVpnAfterPermissionGranted() {
        val state = uiState.value
        if (state.settings.backendBaseUrl.isBlank()) return
        startVpnTunnel(
            smartConnect = state.settings.smartConnectEnabled,
            serverId = state.selectedServer?.id,
        )
    }

    fun triggerSmartConnect(
        onNeedVpnPermission: (Intent) -> Unit,
        onNeedBackendConfig: () -> Unit,
    ) {
        viewModelScope.launch {
            settingsStore.setSmartConnect(true)
            val state = uiState.value
            if (state.settings.backendBaseUrl.isBlank()) {
                onNeedBackendConfig()
                return@launch
            }
            val prepareIntent = VpnService.prepare(app)
            if (prepareIntent != null) {
                onNeedVpnPermission(prepareIntent)
                return@launch
            }
            startVpnTunnel(smartConnect = true, serverId = null)
        }
    }

    private fun startVpnTunnel(smartConnect: Boolean, serverId: String?) {
        val intent = HayvVpnService.startConnectIntent(
            context = app,
            smartConnect = smartConnect,
            serverId = serverId,
        )
        ContextCompat.startForegroundService(app, intent)
    }

    fun stopVpnTunnel() {
        val intent = HayvVpnService.stopIntent(app)
        app.startService(intent)
    }

    fun saveBackendConfig(url: String, adminToken: String, enrollmentKey: String) {
        viewModelScope.launch {
            _isAdminBusy.value = true
            _adminMessage.value = null
            settingsStore.setBackendBaseUrl(url)
            if (adminToken.isNotBlank()) {
                settingsStore.setAdminToken(adminToken)
            }
            if (enrollmentKey.isNotBlank()) {
                settingsStore.setClientEnrollmentKey(enrollmentKey)
            }
            val res = repository.refreshServers()
            res.onSuccess {
                _adminMessage.value = "Synced ${it.size} servers via HTTPS"
                repository.adminOverview().onSuccess { ov -> _adminOverview.value = ov }
            }.onFailure { err ->
                _adminMessage.value = err.localizedMessage ?: "Sync error"
            }
            _isAdminBusy.value = false
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        return settingsStore.verifyAdminPin(pin.toCharArray())
    }

    fun setAdminPin(pin: String) {
        viewModelScope.launch {
            if (pin.length in 4..8) {
                settingsStore.setAdminPin(pin.toCharArray())
                _adminMessage.value = "PIN updated"
            }
        }
    }

    fun clearAdminPin() {
        viewModelScope.launch {
            settingsStore.clearAdminPin()
            _adminMessage.value = "PIN cleared"
        }
    }

    fun createServer(payload: AdminServerUpsertDto) {
        viewModelScope.launch {
            _isAdminBusy.value = true
            repository.adminCreateServer(payload).onSuccess {
                _adminMessage.value = "Server added: ${it.name}"
                repository.refreshServers()
                repository.adminOverview().onSuccess { ov -> _adminOverview.value = ov }
            }.onFailure { err ->
                _adminMessage.value = err.localizedMessage ?: "Failed to create server"
            }
            _isAdminBusy.value = false
        }
    }

    fun deleteServer(serverId: String) {
        viewModelScope.launch {
            _isAdminBusy.value = true
            repository.adminDeleteServer(serverId).onSuccess {
                _adminMessage.value = "Server removed"
                repository.refreshServers()
                repository.adminOverview().onSuccess { ov -> _adminOverview.value = ov }
            }.onFailure { err ->
                _adminMessage.value = err.localizedMessage ?: "Failed to delete server"
            }
            _isAdminBusy.value = false
        }
    }

    fun clearAdminMessage() {
        _adminMessage.value = null
    }
}
