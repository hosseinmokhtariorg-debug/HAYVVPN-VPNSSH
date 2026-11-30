package com.hayv.vpn.vpn

/**
 * IPv4 / IPv6 / TCP / UDP / ICMPv4 / ICMPv6 packet parser, builder, and RFC 1071/4443 checksum codec.
 */
object PacketCodec {
    const val PROTO_ICMPV4 = 1
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17
    const val PROTO_ICMPV6 = 58

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    data class IpPacket(
        val version: Int,
        val ihlBytes: Int,
        val totalLength: Int,
        val protocol: Int,
        val srcIp: Int,
        val dstIp: Int,
        val isFragmented: Boolean = false,
    )

    data class Ipv6Packet(
        val nextHeader: Int,
        val payloadLength: Int,
        val headerLengthBytes: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
    )

    data class TcpSegment(
        val srcPort: Int,
        val dstPort: Int,
        val seqNum: Long,
        val ackNum: Long,
        val flags: Int,
        val windowSize: Int,
        val headerLengthBytes: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
        val mss: Int?,
    )

    data class UdpDatagram(
        val srcPort: Int,
        val dstPort: Int,
        val length: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
    )

    fun parseIpHeader(buf: ByteArray, len: Int): IpPacket? {
        if (len < 20) return null
        val verIhl = buf[0].toInt() and 0xFF
        val version = verIhl ushr 4
        if (version != 4) return IpPacket(version, 0, len, 0, 0, 0)
        val ihlBytes = (verIhl and 0x0F) * 4
        if (ihlBytes < 20 || len < ihlBytes) return null
        val totalLength = readU16(buf, 2).coerceAtMost(len)
        val flagsAndOffset = readU16(buf, 6)
        val isFragmented = (flagsAndOffset and 0x3FFF) != 0
        val protocol = buf[9].toInt() and 0xFF
        val srcIp = readI32(buf, 12)
        val dstIp = readI32(buf, 16)
        return IpPacket(version, ihlBytes, totalLength, protocol, srcIp, dstIp, isFragmented)
    }

    fun parseIpv6Header(buf: ByteArray, len: Int): Ipv6Packet? {
        if (len < 40) return null
        val version = (buf[0].toInt() and 0xFF) ushr 4
        if (version != 6) return null
        val payloadLen = readU16(buf, 4)
        if (len < 40 + payloadLen) return null
        val nextHeader = buf[6].toInt() and 0xFF
        val srcIp = buf.copyOfRange(8, 24)
        val dstIp = buf.copyOfRange(24, 40)
        return Ipv6Packet(
            nextHeader = nextHeader,
            payloadLength = payloadLen,
            headerLengthBytes = 40,
            srcIp = srcIp,
            dstIp = dstIp,
        )
    }

    fun parseTcp(buf: ByteArray, ip: IpPacket): TcpSegment? {
        val off = ip.ihlBytes
        if (ip.totalLength < off + 20) return null
        val srcPort = readU16(buf, off)
        val dstPort = readU16(buf, off + 2)
        val seqNum = readU32(buf, off + 4)
        val ackNum = readU32(buf, off + 8)
        val dataOffsetBytes = ((buf[off + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffsetBytes < 20 || ip.totalLength < off + dataOffsetBytes) return null
        val flags = buf[off + 13].toInt() and 0x3F
        val windowSize = readU16(buf, off + 14)
        val mss = if (dataOffsetBytes > 20) parseMssOption(buf, off + 20, off + dataOffsetBytes) else null
        val payloadOffset = off + dataOffsetBytes
        val payloadLength = (ip.totalLength - payloadOffset).coerceAtLeast(0)
        return TcpSegment(
            srcPort = srcPort,
            dstPort = dstPort,
            seqNum = seqNum,
            ackNum = ackNum,
            flags = flags,
            windowSize = windowSize,
            headerLengthBytes = dataOffsetBytes,
            payloadOffset = payloadOffset,
            payloadLength = payloadLength,
            mss = mss,
        )
    }

    private fun parseMssOption(buf: ByteArray, start: Int, end: Int): Int? {
        var i = start
        while (i < end) {
            val kind = buf[i].toInt() and 0xFF
            if (kind == 0) break
            if (kind == 1) {
                i++
                continue
            }
            if (i + 1 >= end) break
            val optLen = buf[i + 1].toInt() and 0xFF
            if (optLen < 2 || i + optLen > end) break
            if (kind == 2 && optLen == 4) {
                return readU16(buf, i + 2)
            }
            i += optLen
        }
        return null
    }

    fun parseUdp(buf: ByteArray, headerBytes: Int, totalLength: Int): UdpDatagram? {
        if (totalLength < headerBytes + 8) return null
        val srcPort = readU16(buf, headerBytes)
        val dstPort = readU16(buf, headerBytes + 2)
        val udpLen = readU16(buf, headerBytes + 4)
        if (udpLen < 8 || totalLength < headerBytes + udpLen) return null
        return UdpDatagram(
            srcPort = srcPort,
            dstPort = dstPort,
            length = udpLen,
            payloadOffset = headerBytes + 8,
            payloadLength = udpLen - 8,
        )
    }

    fun buildTcpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        windowSize: Int = 65535,
        mssOption: Int? = null,
        payload: ByteArray? = null,
        payloadOffset: Int = 0,
        payloadLength: Int = payload?.size ?: 0,
    ): ByteArray {
        val optionsLen = if (mssOption != null && (flags and TCP_SYN) != 0) 4 else 0
        val tcpHeaderLen = 20 + optionsLen
        val totalLen = 20 + tcpHeaderLen + payloadLength
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45.toByte()
        out[1] = 0x00
        writeU16(out, 2, totalLen)
        writeU16(out, 4, 0)
        writeU16(out, 6, 0x4000)
        out[8] = 64.toByte()
        out[9] = PROTO_TCP.toByte()
        writeU16(out, 10, 0)
        writeI32(out, 12, srcIp)
        writeI32(out, 16, dstIp)
        writeU16(out, 10, checksum(out, 0, 20))

        // TCP header
        val t = 20
        writeU16(out, t, srcPort)
        writeU16(out, t + 2, dstPort)
        writeU32(out, t + 4, seqNum)
        writeU32(out, t + 8, ackNum)
        out[t + 12] = ((tcpHeaderLen / 4) shl 4).toByte()
        out[t + 13] = (flags and 0x3F).toByte()
        writeU16(out, t + 14, windowSize.coerceIn(0, 65535))
        writeU16(out, t + 16, 0)
        writeU16(out, t + 18, 0)

        if (optionsLen == 4 && mssOption != null) {
            out[t + 20] = 0x02
            out[t + 21] = 0x04
            writeU16(out, t + 22, mssOption.coerceIn(536, 1460))
        }

        if (payload != null && payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, out, t + tcpHeaderLen, payloadLength)
        }

        val tcpCsum = transportChecksum(srcIp, dstIp, PROTO_TCP, out, t, tcpHeaderLen + payloadLength)
        writeU16(out, t + 16, tcpCsum)
        return out
    }

    fun buildUdpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
    ): ByteArray {
        val udpLen = 8 + payload.size
        val totalLen = 20 + udpLen
        val out = ByteArray(totalLen)

        out[0] = 0x45.toByte()
        out[1] = 0x00
        writeU16(out, 2, totalLen)
        writeU16(out, 4, 0)
        writeU16(out, 6, 0x4000)
        out[8] = 64.toByte()
        out[9] = PROTO_UDP.toByte()
        writeU16(out, 10, 0)
        writeI32(out, 12, srcIp)
        writeI32(out, 16, dstIp)
        writeU16(out, 10, checksum(out, 0, 20))

        val u = 20
        writeU16(out, u, srcPort)
        writeU16(out, u + 2, dstPort)
        writeU16(out, u + 4, udpLen)
        writeU16(out, u + 6, 0)
        System.arraycopy(payload, 0, out, u + 8, payload.size)

        val udpCsum = transportChecksum(srcIp, dstIp, PROTO_UDP, out, u, udpLen)
        writeU16(out, u + 6, if (udpCsum == 0) 0xFFFF else udpCsum)
        return out
    }

    fun buildIpv6UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
    ): ByteArray {
        val udpLen = 8 + payload.size
        val totalLen = 40 + udpLen
        val out = ByteArray(totalLen)

        out[0] = 0x60.toByte()
        writeU16(out, 4, udpLen)
        out[6] = PROTO_UDP.toByte()
        out[7] = 64.toByte()
        System.arraycopy(srcIp, 0, out, 8, 16)
        System.arraycopy(dstIp, 0, out, 24, 16)

        val u = 40
        writeU16(out, u, srcPort)
        writeU16(out, u + 2, dstPort)
        writeU16(out, u + 4, udpLen)
        writeU16(out, u + 6, 0)
        System.arraycopy(payload, 0, out, u + 8, payload.size)

        val csum = ipv6TransportChecksum(srcIp, dstIp, PROTO_UDP, out, u, udpLen)
        writeU16(out, u + 6, if (csum == 0) 0xFFFF else csum)
        return out
    }

    /**
     * Builds ICMPv4 Type 3 Code 3 (Port Unreachable) so non-DNS UDP like QUIC fails fast to TCP.
     */
    fun buildIcmpv4PortUnreachable(originalPacket: ByteArray, originalLen: Int, ip: IpPacket): ByteArray {
        val quotedLen = (ip.ihlBytes + 8).coerceAtMost(originalLen)
        val icmpLen = 8 + quotedLen
        val totalLen = 20 + icmpLen
        val out = ByteArray(totalLen)

        out[0] = 0x45.toByte()
        writeU16(out, 2, totalLen)
        writeU16(out, 6, 0x4000)
        out[8] = 64.toByte()
        out[9] = PROTO_ICMPV4.toByte()
        writeI32(out, 12, ip.dstIp)
        writeI32(out, 16, ip.srcIp)
        writeU16(out, 10, checksum(out, 0, 20))

        out[20] = 3.toByte() // Destination Unreachable
        out[21] = 3.toByte() // Port Unreachable
        writeU16(out, 22, 0)
        System.arraycopy(originalPacket, 0, out, 28, quotedLen)
        writeU16(out, 22, checksum(out, 20, icmpLen))
        return out
    }

    /**
     * Builds ICMPv6 Type 1 Code 1 (Administratively Prohibited) so dual-stack apps fall back to IPv4 immediately.
     */
    fun buildIcmpv6AdminProhibited(originalPacket: ByteArray, originalLen: Int, ip6: Ipv6Packet): ByteArray {
        val quotedLen = originalLen.coerceAtMost(512)
        val icmpLen = 8 + quotedLen
        val totalLen = 40 + icmpLen
        val out = ByteArray(totalLen)

        out[0] = 0x60.toByte()
        writeU16(out, 4, icmpLen)
        out[6] = PROTO_ICMPV6.toByte()
        out[7] = 64.toByte()
        System.arraycopy(ip6.dstIp, 0, out, 8, 16)
        System.arraycopy(ip6.srcIp, 0, out, 24, 16)

        out[40] = 1.toByte() // Destination Unreachable
        out[41] = 1.toByte() // Communication Administratively Prohibited
        writeU16(out, 42, 0)
        System.arraycopy(originalPacket, 0, out, 48, quotedLen)

        val csum = ipv6TransportChecksum(ip6.dstIp, ip6.srcIp, PROTO_ICMPV6, out, 40, icmpLen)
        writeU16(out, 42, csum)
        return out
    }

    fun ipv4Bytes(ip: Int): ByteArray = byteArrayOf(
        ((ip ushr 24) and 0xFF).toByte(),
        ((ip ushr 16) and 0xFF).toByte(),
        ((ip ushr 8) and 0xFF).toByte(),
        (ip and 0xFF).toByte(),
    )

    fun checksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    fun transportChecksum(
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        segment: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        var sum = 0L
        sum += (srcIp ushr 16) and 0xFFFF
        sum += srcIp and 0xFFFF
        sum += (dstIp ushr 16) and 0xFFFF
        sum += dstIp and 0xFFFF
        sum += protocol and 0xFF
        sum += length and 0xFFFF
        return foldChecksum(sum, segment, offset, length)
    }

    fun ipv6TransportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        nextHeader: Int,
        segment: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        var sum = 0L
        for (i in 0 until 16 step 2) {
            sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
            sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
        }
        sum += (length ushr 16) and 0xFFFF
        sum += length and 0xFFFF
        sum += nextHeader and 0xFF
        return foldChecksum(sum, segment, offset, length)
    }

    private fun foldChecksum(initialSum: Long, segment: ByteArray, offset: Int, length: Int): Int {
        var sum = initialSum
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((segment[i].toInt() and 0xFF) shl 8) or (segment[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (segment[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun readU16(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    private fun readI32(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 24) or
            ((buf[off + 1].toInt() and 0xFF) shl 16) or
            ((buf[off + 2].toInt() and 0xFF) shl 8) or
            (buf[off + 3].toInt() and 0xFF)

    private fun readU32(buf: ByteArray, off: Int): Long =
        readI32(buf, off).toLong() and 0xFFFFFFFFL

    private fun writeU16(buf: ByteArray, off: Int, value: Int) {
        buf[off] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 1] = (value and 0xFF).toByte()
    }

    private fun writeI32(buf: ByteArray, off: Int, value: Int) {
        buf[off] = ((value ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 3] = (value and 0xFF).toByte()
    }

    private fun writeU32(buf: ByteArray, off: Int, value: Long) {
        writeI32(buf, off, value.toInt())
    }
}
