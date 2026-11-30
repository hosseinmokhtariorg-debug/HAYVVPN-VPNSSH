package com.hayv.vpn.vpn

import android.content.Context
import android.os.ParcelFileDescriptor
import com.hayv.vpn.data.security.DiagnosticLogStore
import org.amnezia.awg.hevtunnel.TProxyService
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Maintained native tun2socks implementation backed by hev-socks5-tunnel (libhev-socks5-tunnel.so).
 * Supports IPv4 and IPv6 TCP streams and SOCKS5 UDP Associate via the local Socks5ProxyServer.
 */
class HevTunForwarder(
    private val context: Context,
    private val tunFd: ParcelFileDescriptor,
    private val socksPort: Int,
) : TunForwarder {

    private val running = AtomicBoolean(false)
    private var configFile: File? = null

    companion object {
        fun buildHevYamlConfig(
            socksPort: Int,
            mtu: Int = 1500,
            ipv4: String = "10.8.0.2",
            ipv6: String = "fd00:8::2",
        ): String = buildString {
            appendLine("tunnel:")
            appendLine("  mtu: $mtu")
            appendLine("  ipv4: $ipv4")
            appendLine("  ipv6: '$ipv6'")
            appendLine("socks5:")
            appendLine("  port: $socksPort")
            appendLine("  address: 127.0.0.1")
            appendLine("  udp: 'udp'")
            appendLine("misc:")
            appendLine("  task-stack-size: 81920")
            appendLine("  connect-timeout: 10000")
            appendLine("  read-write-timeout: 300000")
            appendLine("  log-level: warn")
        }
    }

    override fun start() {
        if (!running.compareAndSet(false, true)) return
        val cfg = File(context.filesDir, "hev_tunnel.yml")
        cfg.writeText(buildHevYamlConfig(socksPort = socksPort), Charsets.UTF_8)
        configFile = cfg
        TProxyService.TProxyStartService(cfg.absolutePath, tunFd.fd)
        DiagnosticLogStore.info("TUN", "hev-socks5-tunnel started on 127.0.0.1:$socksPort (IPv4+IPv6)")
    }

    override fun updateSocksPort(port: Int) {
        // hev-socks5-tunnel reads config at start; HayvVpnService swaps TUN atomically on port change
    }

    override fun setDropAllTraffic(enabled: Boolean) {
        if (enabled) {
            stop()
        }
    }

    override fun stop() {
        if (running.compareAndSet(true, false)) {
            runCatching { TProxyService.TProxyStopService() }
            runCatching { configFile?.delete() }
            configFile = null
            DiagnosticLogStore.info("TUN", "hev-socks5-tunnel stopped")
        }
        runCatching { tunFd.close() }
    }
}
