package com.hayv.vpn

import com.hayv.vpn.data.security.DiagnosticLogStore
import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.VpnServer
import com.hayv.vpn.domain.usecase.SmartConnectSelector
import com.hayv.vpn.vpn.PacketCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HayvCoreUnitTest {

    @Test
    fun packetCodec_roundTripsTcpPacketAndValidatesChecksum() {
        val srcIp = (10 shl 24) or (8 shl 16) or (0 shl 8) or 2
        val dstIp = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1
        val payload = "HAYV-PROBE".toByteArray(Charsets.UTF_8)

        val packet = PacketCodec.buildTcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 54321,
            dstPort = 443,
            seqNum = 1000L,
            ackNum = 2000L,
            flags = PacketCodec.TCP_PSH or PacketCodec.TCP_ACK,
            payload = payload,
        )

        val ip = PacketCodec.parseIpHeader(packet, packet.size)
        assertNotNull(ip)
        assertEquals(4, ip!!.version)
        assertEquals(PacketCodec.PROTO_TCP, ip.protocol)
        assertEquals(srcIp, ip.srcIp)
        assertEquals(dstIp, ip.dstIp)
        // Valid IPv4 header checksum evaluates to 0 across header
        assertEquals(0, PacketCodec.checksum(packet, 0, ip.ihlBytes))

        val tcp = PacketCodec.parseTcp(packet, ip)
        assertNotNull(tcp)
        assertEquals(54321, tcp!!.srcPort)
        assertEquals(443, tcp.dstPort)
        assertEquals(1000L, tcp.seqNum)
        assertEquals(2000L, tcp.ackNum)
        assertEquals(payload.size, tcp.payloadLength)
        assertEquals(
            0,
            PacketCodec.transportChecksum(
                srcIp,
                dstIp,
                PacketCodec.PROTO_TCP,
                packet,
                ip.ihlBytes,
                packet.size - ip.ihlBytes
            )
        )
    }

    @Test
    fun packetCodec_roundTripsUdpDnsPacket() {
        val srcIp = (10 shl 24) or (8 shl 16) or (0 shl 8) or 2
        val dstIp = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1
        val dnsPayload = byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01)

        val packet = PacketCodec.buildUdpPacket(srcIp, dstIp, 41000, 53, dnsPayload)
        val ip = PacketCodec.parseIpHeader(packet, packet.size)!!
        val udp = PacketCodec.parseUdp(packet, ip.ihlBytes, ip.totalLength)!!

        assertEquals(41000, udp.srcPort)
        assertEquals(53, udp.dstPort)
        assertEquals(dnsPayload.size, udp.payloadLength)
    }

    @Test
    fun packetCodec_detectsIpv4FragmentsAndParsesTcpMssOption() {
        val srcIp = (10 shl 24) or (8 shl 16) or (0 shl 8) or 2
        val dstIp = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1

        val synAck = PacketCodec.buildTcpPacket(
            srcIp = dstIp,
            dstIp = srcIp,
            srcPort = 443,
            dstPort = 54321,
            seqNum = 900L,
            ackNum = 1001L,
            flags = PacketCodec.TCP_SYN or PacketCodec.TCP_ACK,
            mssOption = 1460,
        )
        val ip = PacketCodec.parseIpHeader(synAck, synAck.size)!!
        assertFalse(ip.isFragmented)
        val tcp = PacketCodec.parseTcp(synAck, ip)!!
        assertEquals(1460, tcp.mss)

        // Flip MF (More Fragments) bit in flags/offset field and verify detection
        val fragmented = synAck.copyOf()
        fragmented[6] = (fragmented[6].toInt() or 0x20).toByte()
        val fragIp = PacketCodec.parseIpHeader(fragmented, fragmented.size)!!
        assertTrue(fragIp.isFragmented)
    }

    @Test
    fun packetCodec_buildsValidIcmpv4PortUnreachable() {
        val srcIp = (10 shl 24) or (8 shl 16) or (0 shl 8) or 2
        val dstIp = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1
        val originalUdp = PacketCodec.buildUdpPacket(srcIp, dstIp, 50000, 443, byteArrayOf(1, 2, 3, 4))
        val origIp = PacketCodec.parseIpHeader(originalUdp, originalUdp.size)!!

        val icmpPkt = PacketCodec.buildIcmpv4PortUnreachable(originalUdp, originalUdp.size, origIp)
        val icmpIp = PacketCodec.parseIpHeader(icmpPkt, icmpPkt.size)!!
        assertEquals(PacketCodec.PROTO_ICMPV4, icmpIp.protocol)
        assertEquals(dstIp, icmpIp.srcIp)
        assertEquals(srcIp, icmpIp.dstIp)
        assertEquals(0, PacketCodec.checksum(icmpPkt, 0, icmpIp.ihlBytes))
        assertEquals(3, icmpPkt[20].toInt() and 0xFF) // Type 3
        assertEquals(3, icmpPkt[21].toInt() and 0xFF) // Code 3
        assertEquals(0, PacketCodec.checksum(icmpPkt, 20, icmpPkt.size - 20))
    }

    @Test
    fun packetCodec_buildsValidIpv6UdpAndIcmpv6AdminProhibited() {
        val srcIp = ByteArray(16).apply { this[0] = 0xfd.toByte(); this[15] = 2 }
        val dstIp = ByteArray(16).apply { this[0] = 0x26; this[1] = 0x06; this[15] = 1 }
        val dnsPayload = byteArrayOf(0x00, 0x01, 0x01, 0x00)

        val v6Udp = PacketCodec.buildIpv6UdpPacket(srcIp, dstIp, 5353, 53, dnsPayload)
        val ip6 = PacketCodec.parseIpv6Header(v6Udp, v6Udp.size)
        assertNotNull(ip6)
        assertEquals(PacketCodec.PROTO_UDP, ip6!!.nextHeader)
        val udp = PacketCodec.parseUdp(v6Udp, ip6.headerLengthBytes, ip6.headerLengthBytes + ip6.payloadLength)!!
        assertEquals(5353, udp.srcPort)
        assertEquals(53, udp.dstPort)
        assertEquals(
            0,
            PacketCodec.ipv6TransportChecksum(srcIp, dstIp, PacketCodec.PROTO_UDP, v6Udp, 40, v6Udp.size - 40)
        )

        val icmp6 = PacketCodec.buildIcmpv6AdminProhibited(v6Udp, v6Udp.size, ip6)
        val icmp6Header = PacketCodec.parseIpv6Header(icmp6, icmp6.size)!!
        assertEquals(PacketCodec.PROTO_ICMPV6, icmp6Header.nextHeader)
        assertEquals(1, icmp6[40].toInt() and 0xFF)
        assertEquals(1, icmp6[41].toInt() and 0xFF)
        assertEquals(
            0,
            PacketCodec.ipv6TransportChecksum(
                icmp6Header.srcIp,
                icmp6Header.dstIp,
                PacketCodec.PROTO_ICMPV6,
                icmp6,
                40,
                icmp6.size - 40
            )
        )
    }

    @Test
    fun smartConnectSelector_prefersHealthyLowLatencyAvailableServersAndRespectsExclusions() {
        val servers = listOf(
            VpnServer("offline", "Offline", "DE", "Germany", "آلمان", "EU", "1.1.1.1", 22, 5, 0, 12, 0.99, ServerStatus.OFFLINE),
            VpnServer("full", "Full", "NL", "Netherlands", "هلند", "EU", "1.1.1.2", 22, 5, 5, 15, 0.99, ServerStatus.ONLINE),
            VpnServer("slow", "Slow", "US", "USA", "آمریکا", "US", "1.1.1.3", 22, 5, 3, 210, 0.90, ServerStatus.DEGRADED),
            VpnServer("best", "Best", "FI", "Finland", "فنلاند", "EU", "1.1.1.4", 22, 5, 1, 22, 0.99, ServerStatus.ONLINE),
        )

        val ranked = SmartConnectSelector.rankCandidates(servers)
        assertEquals(listOf("best", "slow"), ranked.map { it.id })

        val failover = SmartConnectSelector.rankCandidates(servers, excludeServerIds = setOf("best"))
        assertEquals(listOf("slow"), failover.map { it.id })
    }

    @Test
    fun sessionReservation_wipesTokenFromMemory() {
        val server = VpnServer("s1", "Node1", "DE", "Germany", "آلمان", "EU")
        val reservation = com.hayv.vpn.domain.model.SessionReservation(
            sessionId = "sess-1",
            server = server,
            sessionTokenChars = "secret-session-token".toCharArray(),
            tunnelWsUrl = "wss://vpn.example.com/api/v1/sessions/sess-1/tunnel",
            expiresAtEpochMs = System.currentTimeMillis() + 60_000L,
        )
        assertEquals("secret-session-token", reservation.peekSessionToken())
        reservation.wipeSecrets()
        assertEquals("", reservation.peekSessionToken())
    }

    @Test
    fun diagnosticLogStore_redactsSecretsAndTokens() {
        val sanitized = DiagnosticLogStore.sanitize(
            "Authorization: Bearer super_secret_jwt_123 ssh_password=myPass99 -----BEGIN OPENSSH PRIVATE KEY-----\nabc\n-----END OPENSSH PRIVATE KEY-----"
        )
        assertFalse(sanitized.contains("super_secret_jwt_123"))
        assertFalse(sanitized.contains("myPass99"))
        assertFalse(sanitized.contains("BEGIN OPENSSH PRIVATE KEY"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }
}
