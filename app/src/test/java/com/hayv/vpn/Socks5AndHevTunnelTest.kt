package com.hayv.vpn

import com.hayv.vpn.vpn.HevTunForwarder
import com.hayv.vpn.vpn.Socks5ProxyServer
import com.hayv.vpn.vpn.TunnelMuxStream
import com.hayv.vpn.vpn.TunnelStreamOpener
import kotlinx.coroutines.channels.Channel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class Socks5AndHevTunnelTest {

    private var proxy: Socks5ProxyServer? = null

    @After
    fun tearDown() {
        proxy?.stop()
    }

    private class FakeEchoAndDnsOpener : TunnelStreamOpener {
        data class OpenedTarget(val atyp: Byte, val addr: ByteArray, val port: Int)

        val opened = mutableListOf<OpenedTarget>()

        override suspend fun openRemoteStream(
            atyp: Byte,
            addressBytes: ByteArray,
            port: Int,
        ): TunnelMuxStream {
            opened.add(OpenedTarget(atyp, addressBytes.copyOf(), port))
            val ch = Channel<ByteArray>(capacity = 16)
            val closed = AtomicBoolean(false)

            return object : TunnelMuxStream {
                override val incoming = ch

                override fun write(data: ByteArray, length: Int): Boolean {
                    if (closed.get()) return false
                    val slice = data.copyOfRange(0, length)
                    if (port == 53 && slice.size > 2) {
                        // RFC 7766 DNS-over-TCP response: mirror transaction ID + QR=1 flag
                        val query = slice.copyOfRange(2, slice.size)
                        val reply = query.copyOf()
                        if (reply.size >= 3) {
                            reply[2] = (reply[2].toInt() or 0x80).toByte()
                        }
                        val framed = ByteArray(2 + reply.size)
                        framed[0] = ((reply.size ushr 8) and 0xFF).toByte()
                        framed[1] = (reply.size and 0xFF).toByte()
                        System.arraycopy(reply, 0, framed, 2, reply.size)
                        ch.trySend(framed)
                    } else {
                        ch.trySend(slice)
                    }
                    return true
                }

                override fun close() {
                    if (closed.compareAndSet(false, true)) {
                        ch.close()
                    }
                }
            }
        }
    }

    @Test
    fun socks5_tcpConnect_supportsIpv4Ipv6AndDomainStreams() {
        val opener = FakeEchoAndDnsOpener()
        val server = Socks5ProxyServer(opener).also { proxy = it }
        val port = server.start()

        // 1. IPv4 TCP CONNECT
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 3_000
            val out = sock.getOutputStream()
            val inp = sock.getInputStream()
            handshakeNoAuth(inp, out)

            val ipv4 = byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)
            connectTarget(inp, out, atyp = 0x01, addr = ipv4, port = 443)

            val msg = "HAYV-IPV4-TCP".toByteArray()
            out.write(msg)
            out.flush()
            val echoed = ByteArray(msg.size)
            readExact(inp, echoed)
            assertArrayEquals(msg, echoed)
        }

        // 2. IPv6 TCP CONNECT
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 3_000
            val out = sock.getOutputStream()
            val inp = sock.getInputStream()
            handshakeNoAuth(inp, out)

            val ipv6 = InetAddress.getByName("2606:4700:4700::1111").address
            connectTarget(inp, out, atyp = 0x04, addr = ipv6, port = 443)

            val msg = "HAYV-IPV6-TCP".toByteArray()
            out.write(msg)
            out.flush()
            val echoed = ByteArray(msg.size)
            readExact(inp, echoed)
            assertArrayEquals(msg, echoed)
        }

        // 3. Domain TCP CONNECT
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 3_000
            val out = sock.getOutputStream()
            val inp = sock.getInputStream()
            handshakeNoAuth(inp, out)

            val hostBytes = "example.com".toByteArray(Charsets.UTF_8)
            val addr = byteArrayOf(hostBytes.size.toByte()) + hostBytes
            connectTarget(inp, out, atyp = 0x03, addr = addr, port = 80)

            val msg = "GET / HTTP/1.1\r\n".toByteArray()
            out.write(msg)
            out.flush()
            val echoed = ByteArray(msg.size)
            readExact(inp, echoed)
            assertArrayEquals(msg, echoed)
        }

        assertEquals(listOf<Byte>(0x01, 0x04, 0x03), opener.opened.map { it.atyp })
    }

    @Test
    fun socks5_udpAssociate_relaysIpv4AndIpv6DnsOverTcpAndDropsNonDnsUdp() {
        val opener = FakeEchoAndDnsOpener()
        val server = Socks5ProxyServer(opener).also { proxy = it }
        val port = server.start()

        Socket("127.0.0.1", port).use { ctrl ->
            ctrl.soTimeout = 3_000
            val out = ctrl.getOutputStream()
            val inp = ctrl.getInputStream()
            handshakeNoAuth(inp, out)

            // CMD = 0x03 (UDP ASSOCIATE)
            out.write(byteArrayOf(0x05, 0x03, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            out.flush()
            val rep = ByteArray(10)
            readExact(inp, rep)
            assertEquals(0x00.toByte(), rep[1])
            val udpPort = ((rep[8].toInt() and 0xFF) shl 8) or (rep[9].toInt() and 0xFF)
            assertTrue(udpPort > 0)

            DatagramSocket().use { udp ->
                udp.soTimeout = 3_000
                val relayAddr = InetAddress.getByName("127.0.0.1")

                // IPv4 DNS query to 1.1.1.1:53
                val dnsQuery = byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0)
                val v4Req = byteArrayOf(0x00, 0x00, 0x00, 0x01, 1, 1, 1, 1, 0x00, 53) + dnsQuery
                udp.send(DatagramPacket(v4Req, v4Req.size, relayAddr, udpPort))

                val rxBuf = ByteArray(512)
                val rxPkt = DatagramPacket(rxBuf, rxBuf.size)
                udp.receive(rxPkt)
                val v4Resp = rxBuf.copyOfRange(0, rxPkt.length)
                assertEquals(10 + dnsQuery.size, v4Resp.size)
                assertEquals(0x12.toByte(), v4Resp[10])
                assertEquals(0x81.toByte(), v4Resp[12]) // QR bit set in DNS response

                // IPv6 DNS query to 2606:4700:4700::1111:53
                val dnsV6 = InetAddress.getByName("2606:4700:4700::1111").address
                val v6Req = byteArrayOf(0x00, 0x00, 0x00, 0x04) + dnsV6 + byteArrayOf(0x00, 53) + dnsQuery
                udp.send(DatagramPacket(v6Req, v6Req.size, relayAddr, udpPort))

                val rxPkt6 = DatagramPacket(rxBuf, rxBuf.size)
                udp.receive(rxPkt6)
                val v6Resp = rxBuf.copyOfRange(0, rxPkt6.length)
                assertEquals(22 + dnsQuery.size, v6Resp.size)
                assertEquals(0x81.toByte(), v6Resp[24])

                // Non-DNS UDP (e.g. QUIC UDP:443) is dropped safely
                val quicReq = byteArrayOf(0x00, 0x00, 0x00, 0x01, 1, 1, 1, 1, 0x01, 0xBB.toByte(), 0xAA.toByte(), 0xBB.toByte())
                udp.send(DatagramPacket(quicReq, quicReq.size, relayAddr, udpPort))
                Thread.sleep(150)
                assertEquals(1L, server.droppedNonDnsUdpCount.get())
            }
        }
    }

    @Test
    fun hevTunForwarder_generatesDualStackConfigWithUdpAssociate() {
        val yaml = HevTunForwarder.buildHevYamlConfig(socksPort = 10888, mtu = 1500)
        assertTrue(yaml.contains("mtu: 1500"))
        assertTrue(yaml.contains("ipv4: 10.8.0.2"))
        assertTrue(yaml.contains("ipv6: 'fd00:8::2'"))
        assertTrue(yaml.contains("port: 10888"))
        assertTrue(yaml.contains("udp: 'udp'"))
    }

    private fun handshakeNoAuth(inp: InputStream, out: OutputStream) {
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greet = ByteArray(2)
        readExact(inp, greet)
        assertEquals(0x05.toByte(), greet[0])
        assertEquals(0x00.toByte(), greet[1])
    }

    private fun connectTarget(inp: InputStream, out: OutputStream, atyp: Byte, addr: ByteArray, port: Int) {
        val req = byteArrayOf(0x05, 0x01, 0x00, atyp) +
            addr +
            byteArrayOf(((port ushr 8) and 0xFF).toByte(), (port and 0xFF).toByte())
        out.write(req)
        out.flush()
        val rep = ByteArray(10)
        readExact(inp, rep)
        assertEquals(0x00.toByte(), rep[1])
    }

    private fun readExact(inp: InputStream, dest: ByteArray) {
        var off = 0
        while (off < dest.size) {
            val n = inp.read(dest, off, dest.size - off)
            assertTrue("Unexpected EOF at $off/${dest.size}", n >= 0)
            off += n
        }
    }
}
