package com.hayv.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.hayv.vpn.data.preferences.SettingsDataStore
import com.hayv.vpn.data.repository.SessionRevokedOrExpiredException
import com.hayv.vpn.data.repository.VpnRepository
import com.hayv.vpn.data.security.DiagnosticLogStore
import com.hayv.vpn.domain.model.ConnectionState
import com.hayv.vpn.domain.model.SessionReservation
import com.hayv.vpn.domain.model.TrafficStats
import com.hayv.vpn.domain.model.VpnServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HayvVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.hayv.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "com.hayv.vpn.action.DISCONNECT"
        const val ACTION_UPDATE_KILL_SWITCH = "com.hayv.vpn.action.UPDATE_KILL_SWITCH"
        const val EXTRA_SMART_CONNECT = "extra_smart_connect"
        const val EXTRA_SERVER_ID = "extra_server_id"
        const val EXTRA_APP_TRIGGERED = "extra_app_triggered"
        const val EXTRA_KILL_SWITCH_ENABLED = "extra_kill_switch_enabled"

        private const val CHANNEL_ID = "hayv_vpn_tunnel_channel"
        private const val NOTIFICATION_ID = 4101
        private const val MAX_FAILOVER_ATTEMPTS = 3

        fun startConnectIntent(context: Context, smartConnect: Boolean, serverId: String?): Intent {
            return Intent(context, HayvVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_SMART_CONNECT, smartConnect)
                putExtra(EXTRA_SERVER_ID, serverId)
                putExtra(EXTRA_APP_TRIGGERED, true)
            }
        }

        fun stopIntent(context: Context): Intent {
            return Intent(context, HayvVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
        }

        fun updateKillSwitchIntent(context: Context, enabled: Boolean): Intent {
            return Intent(context, HayvVpnService::class.java).apply {
                action = ACTION_UPDATE_KILL_SWITCH
                putExtra(EXTRA_KILL_SWITCH_ENABLED, enabled)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsStore: SettingsDataStore
    private lateinit var repository: VpnRepository

    private var gatewayClient: TunnelGatewayClient? = null
    private var tunForwarder: TunForwarder? = null
    private var tunFd: ParcelFileDescriptor? = null

    private var connectJob: Job? = null
    private var statsJob: Job? = null
    private var heartbeatJob: Job? = null

    @Volatile
    private var activeSessionId: String? = null

    @Volatile
    private var activeSessionToken: String? = null

    @Volatile
    private var currentServer: VpnServer? = null

    @Volatile
    private var killSwitchEnabled: Boolean = true

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsDataStore(applicationContext)
        repository = VpnRepository(settingsStore)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnectAndStop()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_KILL_SWITCH -> {
                val updated = intent.getBooleanExtra(EXTRA_KILL_SWITCH_ENABLED, true)
                killSwitchEnabled = updated
                val state = VpnStateHolder.connectionState.value
                if (!updated && state is ConnectionState.KillSwitchBlocking) {
                    disconnectAndStop()
                }
                return START_STICKY
            }
            ACTION_CONNECT, null -> {
                val appTriggered = intent?.getBooleanExtra(EXTRA_APP_TRIGGERED, false) ?: false
                serviceScope.launch {
                    val settings = settingsStore.settingsFlow.first()
                    killSwitchEnabled = settings.killSwitchEnabled
                    val smartConnect = if (appTriggered) {
                        intent?.getBooleanExtra(EXTRA_SMART_CONNECT, settings.smartConnectEnabled)
                            ?: settings.smartConnectEnabled
                    } else {
                        settings.smartConnectEnabled
                    }
                    val serverId = if (appTriggered) {
                        intent?.getStringExtra(EXTRA_SERVER_ID)
                    } else {
                        settings.selectedServerId
                    }
                    startForegroundCompat(getString(R.string.vpn_notification_title_connecting), "")

                    // Engage Kill Switch TUN lock immediately BEFORE reservation/handshake if enabled,
                    // preventing any clear traffic leaks during connection setup or failures.
                    if (killSwitchEnabled) {
                        ensureBlockingTunInterface("Connecting")
                    }
                    beginConnectionFlow(smartConnect = smartConnect, manualServerId = serverId)
                }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun ensureBlockingTunInterface(label: String): Boolean {
        if (tunForwarder is BlockingTunSink && tunFd != null) {
            return true
        }
        val previousForwarder = tunForwarder
        val blockingPfd = buildTunInterface(label) ?: return false
        val sink = BlockingTunSink(blockingPfd)
        sink.start()
        tunFd = blockingPfd
        tunForwarder = sink
        // Stop old forwarder AFTER establishing new TUN interface so there is zero clear-traffic gap
        runCatching { previousForwarder?.stop() }
        DiagnosticLogStore.info("KILLSWITCH", "Kill Switch TUN barrier engaged")
        return true
    }

    private fun beginConnectionFlow(smartConnect: Boolean, manualServerId: String?) {
        connectJob?.cancel()
        connectJob = serviceScope.launch {
            val excludedServers = mutableSetOf<String>()
            var lastError = "Unable to establish verified SSH VPN tunnel"

            val maxAttempts = if (smartConnect) MAX_FAILOVER_ATTEMPTS else 1
            for (attempt in 1..maxAttempts) {
                if (!isActive) return@launch

                VpnStateHolder.updateConnectionState(
                    ConnectionState.Reserving(
                        serverName = currentServer?.name,
                        attempt = attempt,
                        maxAttempts = maxAttempts,
                    )
                )

                val reserveResult = if (smartConnect || manualServerId.isNullOrBlank()) {
                    repository.reserveSmartConnectSession(excludedServers)
                } else {
                    repository.reserveManualSession(manualServerId)
                }

                val reservation = reserveResult.getOrElse { err ->
                    lastError = err.localizedMessage ?: "Backend reservation failed"
                    DiagnosticLogStore.warn("VPN", "Reservation attempt $attempt failed: $lastError")
                    if (!smartConnect) break
                    continue
                }

                currentServer = reservation.server
                activeSessionId = reservation.sessionId
                activeSessionToken = reservation.peekSessionToken()
                excludedServers.add(reservation.server.id)

                val verifiedRtt = tryEstablishTunnel(reservation)
                if (verifiedRtt != null) {
                    onTunnelVerifiedAndActive(reservation.server, reservation.sessionId, verifiedRtt)
                    return@launch
                } else {
                    lastError = "Tunnel verification failed on ${reservation.server.name}"
                    releaseSessionSafe(reservation.sessionId, activeSessionToken)
                    activeSessionId = null
                    activeSessionToken = null
                }
            }

            // All attempts failed
            if (killSwitchEnabled && ensureBlockingTunInterface("Kill Switch")) {
                tunForwarder?.setDropAllTraffic(true)
                VpnStateHolder.updateConnectionState(ConnectionState.KillSwitchBlocking(lastError))
                updateNotification(getString(R.string.vpn_notification_title_killswitch), lastError)
            } else {
                tearDownTunnelOnly()
                VpnStateHolder.updateConnectionState(ConnectionState.Error(lastError))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun tryEstablishTunnel(reservation: SessionReservation): Int? {
        return try {
            VpnStateHolder.updateConnectionState(ConnectionState.Connecting(reservation.server))
            val client = TunnelGatewayClient(this)
            VpnStateHolder.updateConnectionState(ConnectionState.Verifying(reservation.server))
            val rttMs = client.connectAndVerify(reservation)
            gatewayClient = client

            val previousForwarder = tunForwarder
            val pfd = buildTunInterface(reservation.server.name)
            if (pfd == null) {
                client.shutdown()
                DiagnosticLogStore.error("TUN", "VpnService.Builder.establish() returned null")
                return null
            }

            // Atomically replace any pre-connect BlockingTunSink with maintained hev-socks5-tunnel
            runCatching { previousForwarder?.stop() }
            val engine = HevTunForwarder(applicationContext, pfd, client.socksPort)
            engine.start()
            tunFd = pfd
            tunForwarder = engine
            rttMs
        } catch (t: Throwable) {
            DiagnosticLogStore.warn("VPN", "Tunnel establish failed: ${t.localizedMessage ?: t.javaClass.simpleName}")
            runCatching { gatewayClient?.shutdown() }
            gatewayClient = null
            null
        }
    }

    private fun buildTunInterface(serverName: String): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("HAYV VPN · $serverName")
            .setMtu(1500)
            .addAddress("10.8.0.2", 32)
            .addRoute("0.0.0.0", 0)
            // Route IPv6 into TUN so dual-stack TCP/DNS traffic is tunneled or blocked cleanly
            .addAddress("fd00:8::2", 128)
            .addRoute("::", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
            .addDnsServer("2606:4700:4700::1111")
            // Exclude our own app so OkHttp backend API & WSS tunnel socket never loop into TUN
            .addDisallowedApplication(packageName)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }
        return builder.establish()
    }

    private fun onTunnelVerifiedAndActive(server: VpnServer, sessionId: String, verifiedRttMs: Int) {
        VpnStateHolder.updateConnectionState(
            ConnectionState.Connected(
                server = server,
                sessionId = sessionId,
                verifiedLatencyMs = verifiedRttMs,
            )
        )
        updateNotification(
            getString(R.string.vpn_notification_title_connected),
            "SSH · ${server.name} (${verifiedRttMs} ms)"
        )
        startHeartbeatLoop(sessionId)
        startStatsLoop(server, verifiedRttMs)
    }

    private fun startHeartbeatLoop(sessionId: String) {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                delay(30_000)
                val client = gatewayClient
                val token = activeSessionToken
                if (client == null || !client.isConnected || token.isNullOrBlank()) {
                    handleUnexpectedTunnelDrop("Tunnel transport lost")
                    break
                }
                repository.sendHeartbeat(sessionId, token).onFailure { err ->
                    if (err is SessionRevokedOrExpiredException) {
                        handleUnexpectedTunnelDrop(err.message ?: "Session expired")
                        return@launch
                    }
                    DiagnosticLogStore.warn("API", "Heartbeat warning: ${err.localizedMessage}")
                }
            }
        }
    }

    private fun startStatsLoop(server: VpnServer, initialRttMs: Int) {
        statsJob?.cancel()
        statsJob = serviceScope.launch {
            val startedAtMs = System.currentTimeMillis()
            var prevUp = 0L
            var prevDown = 0L
            var currentLatency = initialRttMs
            val history = ArrayDeque<Float>(30)
            var ticks = 0

            while (isActive) {
                delay(1_000)
                val client = gatewayClient
                if (client == null || !client.isConnected) {
                    handleUnexpectedTunnelDrop("Tunnel connection interrupted")
                    break
                }

                val up = client.uploadBytes.get()
                val down = client.downloadBytes.get()
                val upBps = (up - prevUp).coerceAtLeast(0L)
                val downBps = (down - prevDown).coerceAtLeast(0L)
                prevUp = up
                prevDown = down

                val totalKbps = (upBps + downBps) / 1024f
                if (history.size >= 24) history.removeFirst()
                history.addLast(totalKbps)

                ticks++
                if (ticks % 10 == 0) {
                    runCatching { client.measureTunnelProbeLatencyMs() }
                        .onSuccess { currentLatency = it }
                }

                val durationSec = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0L)
                val stats = TrafficStats(
                    uploadBytes = up,
                    downloadBytes = down,
                    uploadSpeedBps = upBps,
                    downloadSpeedBps = downBps,
                    durationSeconds = durationSec,
                    latencyMs = currentLatency,
                    throughputHistoryKbps = history.toList(),
                )
                VpnStateHolder.updateTrafficStats(stats)

                if (ticks % 3 == 0) {
                    updateNotification(
                        getString(R.string.vpn_notification_title_connected),
                        "SSH · ${server.name} · ${currentLatency} ms"
                    )
                }
            }
        }
    }

    private suspend fun handleUnexpectedTunnelDrop(reason: String) {
        DiagnosticLogStore.warn("VPN", reason)
        if (killSwitchEnabled) {
            ensureBlockingTunInterface("Kill Switch")
            tunForwarder?.setDropAllTraffic(true)
            VpnStateHolder.updateConnectionState(
                ConnectionState.Reconnecting(reason = reason, killSwitchActive = true)
            )
            updateNotification(getString(R.string.vpn_notification_title_killswitch), reason)
        } else {
            VpnStateHolder.updateConnectionState(
                ConnectionState.Reconnecting(reason = reason, killSwitchActive = false)
            )
        }
        val sid = activeSessionId
        val tok = activeSessionToken
        activeSessionId = null
        activeSessionToken = null
        if (sid != null) releaseSessionSafe(sid, tok)

        val settings = settingsStore.settingsFlow.first()
        beginConnectionFlow(
            smartConnect = settings.smartConnectEnabled,
            manualServerId = currentServer?.id ?: settings.selectedServerId,
        )
    }

    private fun releaseSessionSafe(sessionId: String, token: String?) {
        if (token.isNullOrBlank()) return
        serviceScope.launch {
            repository.releaseSession(sessionId, token)
        }
    }

    private fun tearDownTunnelOnly() {
        heartbeatJob?.cancel()
        statsJob?.cancel()
        runCatching { tunForwarder?.stop() }
        tunForwarder = null
        runCatching { tunFd?.close() }
        tunFd = null
        runCatching { gatewayClient?.shutdown() }
        gatewayClient = null
    }

    private fun disconnectAndStop() {
        VpnStateHolder.updateConnectionState(ConnectionState.Disconnecting)
        connectJob?.cancel()
        val sessionToRelease = activeSessionId
        val tokenToRelease = activeSessionToken
        activeSessionId = null
        activeSessionToken = null
        tearDownTunnelOnly()
        VpnStateHolder.resetTraffic()
        VpnStateHolder.updateConnectionState(ConnectionState.Disconnected)

        if (sessionToRelease != null && !tokenToRelease.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { repository.releaseSession(sessionToRelease, tokenToRelease) }
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        DiagnosticLogStore.warn("VPN", "VPN permission revoked by system")
        disconnectAndStop()
        super.onRevoke()
    }

    override fun onDestroy() {
        val sessionToRelease = activeSessionId
        val tokenToRelease = activeSessionToken
        activeSessionId = null
        activeSessionToken = null
        tearDownTunnelOnly()
        if (sessionToRelease != null && !tokenToRelease.isNullOrBlank()) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { repository.releaseSession(sessionToRelease, tokenToRelease) }
            }
        }
        VpnStateHolder.updateConnectionState(ConnectionState.Disconnected)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.vpn_notification_disconnect), stopPendingIntent)
            .build()
    }

    private fun startForegroundCompat(title: String, subtitle: String) {
        val notification = buildNotification(title, subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, subtitle: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(title, subtitle))
    }
}
