package com.hayv.vpn.vpn

import com.hayv.vpn.data.security.DiagnosticLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.atomic.AtomicLong

/**
 * Local RFC 1928 SOCKS5 server bound strictly to 127.0.0.1:<ephemeralPort>.
 * - TCP CONNECT (0x01) supports IPv4, IPv6, and Domain targets multiplexed over TunnelStreamOpener.
 * - UDP ASSOCIATE (0x03) supports IPv4 & IPv6 DNS (port 53) queries relayed as RFC 7766 DNS-over-TCP
 *   through the SSH tunnel. Non-DNS UDP datagrams are dropped because standard SSH direct-tcpip
 *   provides TCP streams only.
 */
class Socks5ProxyServer(
    private val streamOpener: TunnelStreamOpener,
    private val uploadBytes: AtomicLong = AtomicLong(0L),
    private val downloadBytes: AtomicLong = AtomicLong(0L),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val droppedNonDnsUdpCount = AtomicLong(0L)

    val port: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): Int {
        val sock = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
        serverSocket = sock
        val boundPort = sock.localPort
        DiagnosticLogStore.info("SOCKS5", "Local SOCKS5 listener bound to 127.0.0.1:$boundPort")

        acceptJob = scope.launch {
            while (isActive && !sock.isClosed) {
                val client = runCatching { sock.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
        return boundPort
    }

    private suspend fun handleClient(client: Socket) {
        var muxStream: TunnelMuxStream? = null
        try {
            client.soTimeout = 30_000
            client.tcpNoDelay = true
            val input = client.getInputStream()
            val output = client.getOutputStream()

            val version = input.readByteChecked()
            if (version != 0x05) return
            val nMethods = input.readByteChecked()
            val methods = ByteArray(nMethods)
            input.readFullyChecked(methods)
            if (!methods.contains(0x00.toByte())) {
                output.write(byteArrayOf(0x05, 0xFF.toByte()))
                output.flush()
                return
            }
            output.write(byteArrayOf(0x05, 0x00))
            output.flush()

            val reqVer = input.readByteChecked()
            val cmd = input.readByteChecked()
            input.readByteChecked() // RSV
            val atyp = input.readByteChecked()
            if (reqVer != 0x05) {
                sendReply(output, 0x01)
                return
            }

            val addrBytes: ByteArray = when (atyp) {
                0x01 -> ByteArray(4).also { input.readFullyChecked(it) }
                0x03 -> {
                    val len = input.readByteChecked()
                    ByteArray(len).also { input.readFullyChecked(it) }
                }
                0x04 -> ByteArray(16).also { input.readFullyChecked(it) }
                else -> {
                    sendReply(output, 0x08)
                    return
                }
            }

            val portHi = input.readByteChecked()
            val portLo = input.readByteChecked()
            val destPort = (portHi shl 8) or portLo

            when (cmd) {
                0x01 -> {
                    muxStream = streamOpener.openRemoteStream(atyp.toByte(), addrBytes, destPort)
                    if (muxStream == null) {
                        sendReply(output, 0x01)
                        return
                    }
                    sendReply(output, 0x00)
                    client.soTimeout = 0

                    val downstreamJob = scope.launch {
                        for (chunk in muxStream.incoming) {
                            output.write(chunk)
                            output.flush()
                            downloadBytes.addAndGet(chunk.size.toLong())
                        }
                        runCatching { client.shutdownOutput() }
                    }

                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = runCatching { input.read(buf) }.getOrElse { -1 }
                        if (read <= 0) break
                        if (!muxStream.write(buf, read)) break
                        uploadBytes.addAndGet(read.toLong())
                    }
                    muxStream.close()
                    downstreamJob.join()
                }
                0x03 -> {
                    handleUdpAssociate(client, input, output)
                }
                else -> {
                    sendReply(output, 0x07)
                }
            }
        } catch (_: Exception) {
            // Stream closed
        } finally {
            runCatching { muxStream?.close() }
            runCatching { client.close() }
        }
    }

    private suspend fun handleUdpAssociate(
        controlSocket: Socket,
        input: InputStream,
        output: OutputStream,
    ) {
        val udpSocket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val udpPort = udpSocket.localPort
        try {
            controlSocket.soTimeout = 0
            sendReply(output, 0x00, bindPort = udpPort)

            val relayJob = scope.launch {
                val buf = ByteArray(8192)
                while (isActive && !udpSocket.isClosed) {
                    val pkt = DatagramPacket(buf, buf.size)
                    val received = runCatching { udpSocket.receive(pkt); true }.getOrDefault(false)
                    if (!received) break
                    val frame = buf.copyOfRange(0, pkt.length)
                    val replyFrom = pkt.socketAddress
                    launch { processUdpAssociatePacket(udpSocket, replyFrom, frame) }
                }
            }

            // Per RFC 1928, UDP association terminates when TCP control connection closes
            while (true) {
                val b = runCatching { input.read() }.getOrElse { -1 }
                if (b < 0) break
            }
            relayJob.cancel()
        } finally {
            runCatching { udpSocket.close() }
        }
    }

    private suspend fun processUdpAssociatePacket(
        udpSocket: DatagramSocket,
        clientAddr: SocketAddress,
        frame: ByteArray,
    ) {
        if (frame.size < 8) return
        val frag = frame[2].toInt() and 0xFF
        if (frag != 0) return // Fragmented SOCKS5 UDP not supported

        val atyp = frame[3].toInt() and 0xFF
        var pos = 4
        val addrBytes: ByteArray = when (atyp) {
            0x01 -> {
                if (frame.size < pos + 6) return
                frame.copyOfRange(pos, pos + 4).also { pos += 4 }
            }
            0x04 -> {
                if (frame.size < pos + 18) return
                frame.copyOfRange(pos, pos + 16).also { pos += 16 }
            }
            0x03 -> {
                if (frame.size < pos + 1) return
                val len = frame[pos].toInt() and 0xFF
                pos += 1
                if (frame.size < pos + len + 2) return
                frame.copyOfRange(pos, pos + len).also { pos += len }
            }
            else -> return
        }

        val dstPort = ((frame[pos].toInt() and 0xFF) shl 8) or (frame[pos + 1].toInt() and 0xFF)
        pos += 2
        val payload = frame.copyOfRange(pos, frame.size)
        if (payload.isEmpty()) return

        if (dstPort != 53) {
            droppedNonDnsUdpCount.incrementAndGet()
            return
        }

        val stream = streamOpener.openRemoteStream(atyp.toByte(), addrBytes, 53) ?: return
        try {
            val dnsTcpReq = ByteArray(2 + payload.size)
            dnsTcpReq[0] = ((payload.size ushr 8) and 0xFF).toByte()
            dnsTcpReq[1] = (payload.size and 0xFF).toByte()
            System.arraycopy(payload, 0, dnsTcpReq, 2, payload.size)
            if (!stream.write(dnsTcpReq, dnsTcpReq.size)) return
            uploadBytes.addAndGet(payload.size.toLong())

            val acc = ByteArrayOutputStream()
            var expectedLen = -1
            for (chunk in stream.incoming) {
                acc.write(chunk)
                val raw = acc.toByteArray()
                if (expectedLen < 0 && raw.size >= 2) {
                    expectedLen = ((raw[0].toInt() and 0xFF) shl 8) or (raw[1].toInt() and 0xFF)
                }
                if (expectedLen in 1..4096 && raw.size >= 2 + expectedLen) {
                    val dnsResp = raw.copyOfRange(2, 2 + expectedLen)
                    downloadBytes.addAndGet(dnsResp.size.toLong())
                    val headerLen = pos
                    val udpResp = ByteArray(headerLen + dnsResp.size)
                    System.arraycopy(frame, 0, udpResp, 0, headerLen)
                    System.arraycopy(dnsResp, 0, udpResp, headerLen, dnsResp.size)
                    udpSocket.send(DatagramPacket(udpResp, udpResp.size, clientAddr))
                    break
                }
            }
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun sendReply(output: OutputStream, rep: Int, bindPort: Int = 0) {
        output.write(
            byteArrayOf(
                0x05,
                rep.toByte(),
                0x00,
                0x01,
                127,
                0,
                0,
                1,
                ((bindPort ushr 8) and 0xFF).toByte(),
                (bindPort and 0xFF).toByte(),
            )
        )
        output.flush()
    }

    private fun InputStream.readByteChecked(): Int {
        val v = read()
        if (v < 0) throw EOFException("Unexpected EOF in SOCKS5 handshake")
        return v
    }

    private fun InputStream.readFullyChecked(dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val count = read(dest, offset, dest.size - offset)
            if (count < 0) throw EOFException("Unexpected EOF reading SOCKS5 frame")
            offset += count
        }
    }

    fun stop() {
        runCatching { acceptJob?.cancel() }
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope.cancel()
    }
}
