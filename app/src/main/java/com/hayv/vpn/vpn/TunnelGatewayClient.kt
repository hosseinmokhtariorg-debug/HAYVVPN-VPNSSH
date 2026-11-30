package com.hayv.vpn.vpn

import android.net.VpnService
import com.hayv.vpn.data.security.DiagnosticLogStore
import com.hayv.vpn.domain.model.SessionReservation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory

/**
 * Credential-free authenticated TLS WebSocket tunnel client.
 * Connects to the FastAPI backend's SSH gateway (/api/v1/sessions/{id}/tunnel)
 * using only a short-lived session Bearer token; SSH server credentials and
 * strict SSH host-key verification remain strictly on the backend.
 */
class TunnelGatewayClient(
    private val vpnService: VpnService,
) : TunnelStreamOpener {
    companion object {
        private const val FRAME_OPEN: Byte = 0x01
        private const val FRAME_OPEN_ACK: Byte = 0x02
        private const val FRAME_DATA: Byte = 0x03
        private const val FRAME_CLOSE: Byte = 0x04
        private const val FRAME_PING: Byte = 0x05
        private const val FRAME_PONG: Byte = 0x06
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextStreamId = AtomicInteger(1)
    private val pendingOpens = ConcurrentHashMap<Int, CompletableDeferred<Boolean>>()
    private val streams = ConcurrentHashMap<Int, MuxStream>()
    private val pendingPings = ConcurrentHashMap<Long, CompletableDeferred<Long>>()
    private val connectedFlag = AtomicBoolean(false)

    private var ws: WebSocket? = null
    private var socks5Server: Socks5ProxyServer? = null

    val uploadBytes = AtomicLong(0L)
    val downloadBytes = AtomicLong(0L)

    val socksPort: Int
        get() = socks5Server?.port ?: -1

    val isConnected: Boolean
        get() = connectedFlag.get() && ws != null && socksPort > 0

    class MuxStream(
        val id: Int,
        private val sendFrame: (ByteArray) -> Boolean,
        private val onCloseLocal: (Int) -> Unit,
    ) : TunnelMuxStream {
        override val incoming = Channel<ByteArray>(capacity = 64)
        private val closed = AtomicBoolean(false)

        override fun write(data: ByteArray, length: Int): Boolean {
            if (closed.get()) return false
            val frame = ByteArray(5 + length)
            frame[0] = FRAME_DATA
            ByteBuffer.wrap(frame, 1, 4).putInt(id)
            System.arraycopy(data, 0, frame, 5, length)
            return sendFrame(frame)
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                incoming.close()
                val frame = ByteArray(5)
                frame[0] = FRAME_CLOSE
                ByteBuffer.wrap(frame, 1, 4).putInt(id)
                sendFrame(frame)
                onCloseLocal(id)
            }
        }

        fun closeFromRemote() {
            if (closed.compareAndSet(false, true)) {
                incoming.close()
                onCloseLocal(id)
            }
        }
    }

    suspend fun connectAndVerify(reservation: SessionReservation): Int {
        disconnect()
        uploadBytes.set(0L)
        downloadBytes.set(0L)

        val token = reservation.peekSessionToken()
        if (token.isBlank()) throw IllegalStateException("Missing session token")
        if (!reservation.tunnelWsUrl.startsWith("wss://", ignoreCase = true)) {
            throw IllegalArgumentException("Tunnel endpoint must use wss:// TLS")
        }

        val client = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .socketFactory(ProtectedSocketFactory(vpnService))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        val wsReady = CompletableDeferred<Unit>()
        val request = Request.Builder()
            .url(reservation.tunnelWsUrl)
            .header("Authorization", "Bearer $token")
            .build()

        DiagnosticLogStore.info("TUNNEL", "Opening authenticated TLS tunnel for ${reservation.server.name}")
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connectedFlag.set(true)
                wsReady.complete(Unit)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingFrame(bytes.toByteArray())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connectedFlag.set(false)
                if (!wsReady.isCompleted) {
                    wsReady.completeExceptionally(t)
                }
                failAllStreams()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connectedFlag.set(false)
                if (!wsReady.isCompleted) {
                    wsReady.completeExceptionally(IllegalStateException("Tunnel closed ($code): $reason"))
                }
                failAllStreams()
            }
        })

        try {
            withTimeout(14_000) { wsReady.await() }
            val socks = Socks5ProxyServer(this, uploadBytes, downloadBytes)
            socks.start()
            socks5Server = socks

            val rttMs = measureTunnelProbeLatencyMs()
            DiagnosticLogStore.info(
                "TUNNEL",
                "Verified backend SSH relay for ${reservation.server.name} (RTT ${rttMs}ms)"
            )
            return rttMs
        } finally {
            reservation.wipeSecrets()
        }
    }

    override suspend fun openRemoteStream(atyp: Byte, addressBytes: ByteArray, port: Int): TunnelMuxStream? {
        if (!isConnected) return null
        val streamId = nextStreamId.getAndIncrement()
        val deferred = CompletableDeferred<Boolean>()
        pendingOpens[streamId] = deferred

        val stream = MuxStream(
            id = streamId,
            sendFrame = { bytes -> ws?.send(bytes.toByteString()) == true },
            onCloseLocal = { id -> streams.remove(id) },
        )
        streams[streamId] = stream

        val out = ByteArrayOutputStream()
        out.write(FRAME_OPEN.toInt())
        out.write(ByteBuffer.allocate(4).putInt(streamId).array())
        out.write(atyp.toInt())
        if (atyp == 0x03.toByte()) {
            out.write(addressBytes.size)
        }
        out.write(addressBytes)
        out.write((port ushr 8) and 0xFF)
        out.write(port and 0xFF)

        if (ws?.send(out.toByteArray().toByteString()) != true) {
            pendingOpens.remove(streamId)
            streams.remove(streamId)
            return null
        }

        val accepted = runCatching { withTimeout(10_000) { deferred.await() } }.getOrDefault(false)
        pendingOpens.remove(streamId)
        if (!accepted) {
            streams.remove(streamId)
            stream.closeFromRemote()
            return null
        }
        return stream
    }

    suspend fun measureTunnelProbeLatencyMs(): Int {
        val currentWs = ws ?: throw IllegalStateException("Tunnel WebSocket is inactive")
        if (!connectedFlag.get()) throw IllegalStateException("Tunnel is not connected")

        val pingId = System.nanoTime()
        val pongDeferred = CompletableDeferred<Long>()
        pendingPings[pingId] = pongDeferred
        val pingFrame = ByteArray(9)
        pingFrame[0] = FRAME_PING
        ByteBuffer.wrap(pingFrame, 1, 8).putLong(pingId)
        if (!currentWs.send(pingFrame.toByteString())) {
            pendingPings.remove(pingId)
            throw IllegalStateException("Failed to send tunnel ping")
        }
        withTimeout(6_000) { pongDeferred.await() }

        val startNs = System.nanoTime()
        val probe = openRemoteStream(
            atyp = 0x01,
            addressBytes = InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)).address,
            port = 443,
        ) ?: throw IllegalStateException("End-to-end SSH outbound verification failed")
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
        probe.close()
        return elapsedMs
    }

    private fun handleIncomingFrame(raw: ByteArray) {
        if (raw.isEmpty()) return
        when (raw[0]) {
            FRAME_PONG -> {
                if (raw.size >= 9) {
                    val pingId = ByteBuffer.wrap(raw, 1, 8).long
                    pendingPings.remove(pingId)?.complete(System.nanoTime())
                }
            }
            FRAME_OPEN_ACK -> {
                if (raw.size >= 6) {
                    val sid = ByteBuffer.wrap(raw, 1, 4).int
                    val ok = raw[5].toInt() == 1
                    pendingOpens.remove(sid)?.complete(ok)
                }
            }
            FRAME_DATA -> {
                if (raw.size > 5) {
                    val sid = ByteBuffer.wrap(raw, 1, 4).int
                    val payload = raw.copyOfRange(5, raw.size)
                    streams[sid]?.incoming?.trySend(payload)
                }
            }
            FRAME_CLOSE -> {
                if (raw.size >= 5) {
                    val sid = ByteBuffer.wrap(raw, 1, 4).int
                    streams.remove(sid)?.closeFromRemote()
                }
            }
        }
    }

    private fun failAllStreams() {
        pendingOpens.values.forEach { it.complete(false) }
        pendingOpens.clear()
        pendingPings.values.forEach { it.cancel() }
        pendingPings.clear()
        streams.values.forEach { it.closeFromRemote() }
        streams.clear()
    }

    fun disconnect() {
        connectedFlag.set(false)
        runCatching { socks5Server?.stop() }
        socks5Server = null
        runCatching { ws?.close(1000, "Disconnect") }
        ws = null
        failAllStreams()
    }

    fun shutdown() {
        disconnect()
        scope.cancel()
    }

    private class ProtectedSocketFactory(
        private val vpnService: VpnService,
    ) : SocketFactory() {
        override fun createSocket(): Socket = Socket().also { vpnService.protect(it) }
        override fun createSocket(host: String, port: Int): Socket =
            Socket().also {
                vpnService.protect(it)
                it.connect(java.net.InetSocketAddress(host, port), 12_000)
            }
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            createSocket(host, port)
        override fun createSocket(host: InetAddress, port: Int): Socket =
            Socket().also {
                vpnService.protect(it)
                it.connect(java.net.InetSocketAddress(host, port), 12_000)
            }
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            createSocket(address, port)
    }
}
