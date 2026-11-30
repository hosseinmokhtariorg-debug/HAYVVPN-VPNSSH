package com.hayv.vpn.vpn

import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fail-closed Kill Switch packet drain bound to a blocking TUN interface.
 * Reads and discards all IPv4/IPv6 packets while waiting for tunnel setup or recovery.
 */
class BlockingTunSink(
    private val tunFd: ParcelFileDescriptor,
) : TunForwarder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private var drainJob: Job? = null

    override fun start() {
        if (!running.compareAndSet(false, true)) return
        val input = FileInputStream(tunFd.fileDescriptor)
        drainJob = scope.launch {
            val buf = ByteArray(4096)
            while (isActive && running.get()) {
                val n = runCatching { input.read(buf) }.getOrElse { -1 }
                if (n < 0) break
            }
        }
    }

    override fun updateSocksPort(port: Int) = Unit

    override fun setDropAllTraffic(enabled: Boolean) = Unit

    override fun stop() {
        running.set(false)
        runCatching { drainJob?.cancel() }
        runCatching { tunFd.close() }
        scope.cancel()
    }
}
