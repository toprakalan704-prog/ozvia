package dev.ozvia.app.engine

/**
 * Minimal IPv4/IPv6 + TCP/UDP/ICMP codec for the TUN device.
 * Pure Kotlin (no Android types) so it runs in JVM unit tests.
 */

const val PROTO_ICMP = 1
const val PROTO_TCP = 6
const val PROTO_UDP = 17
const val PROTO_ICMPV6 = 58

const val TCP_FIN = 0x01
const val TCP_SYN = 0x02
const val TCP_RST = 0x04
const val TCP_PSH = 0x08
const val TCP_ACK = 0x10

internal fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
internal fun ByteArray.u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
internal fun ByteArray.u32(i: Int): Long =
    ((u8(i).toLong() shl 24) or (u8(i + 1).toLong() shl 16) or (u8(i + 2).toLong() shl 8) or u8(i + 3).toLong())

internal fun ByteArray.put16(i: Int, v: Int) { this[i] = (v ushr 8).toByte(); this[i + 1] = v.toByte() }
internal fun ByteArray.put32(i: Int, v: Long) {
    this[i] = (v ushr 24).toByte(); this[i + 1] = (v ushr 16).toByte(); this[i + 2] = (v ushr 8).toByte(); this[i + 3] = v.toByte()
}

object Checksum {
    fun sum(buf: ByteArray, off: Int, len: Int, initial: Long = 0L): Long {
        var s = initial
        var i = off
        val end = off + len
        while (i + 1 < end) { s += buf.u16(i).toLong(); i += 2 }
        if (i < end) s += (buf.u8(i) shl 8).toLong()
        return s
    }

    fun fold(sum: Long): Int {
        var s = sum
        while (s ushr 16 != 0L) s = (s and 0xFFFF) + (s ushr 16)
        return (s.inv() and 0xFFFF).toInt()
    }

    /** Pseudo-header sum for TCP/UDP/ICMPv6 over IPv4 or IPv6. */
    fun pseudo(src: ByteArray, dst: ByteArray, proto: Int, length: Int): Long {
        var s = sum(src, 0, src.size) + sum(dst, 0, dst.size)
        s += if (src.size == 4) (proto + length).toLong() else (length.toLong() + proto)
        return s
    }
}

/** A parsed IP packet. Addresses are 4 (IPv4) or 16 (IPv6) bytes. */
class IpPacket(
    val raw: ByteArray,
    val version: Int,
    val protocol: Int,
    val src: ByteArray,
    val dst: ByteArray,
    val payloadOffset: Int,
    val payloadLength: Int,
) {
    companion object {
        /** Returns null for anything we do not handle (fragments, extension headers, junk). */
        fun parse(buf: ByteArray, length: Int): IpPacket? {
            if (length < 20) return null
            return when (buf.u8(0) ushr 4) {
                4 -> parse4(buf, length)
                6 -> parse6(buf, length)
                else -> null
            }
        }

        private fun parse4(buf: ByteArray, length: Int): IpPacket? {
            val ihl = (buf.u8(0) and 0x0F) * 4
            val total = buf.u16(2)
            if (ihl < 20 || total < ihl || total > length) return null
            val fragField = buf.u16(6)
            if ((fragField and 0x1FFF) != 0 || (fragField and 0x2000) != 0) return null // fragments
            val raw = buf.copyOf(total)
            return IpPacket(raw, 4, raw.u8(9), raw.copyOfRange(12, 16), raw.copyOfRange(16, 20), ihl, total - ihl)
        }

        private fun parse6(buf: ByteArray, length: Int): IpPacket? {
            if (length < 40) return null
            val payloadLen = buf.u16(4)
            if (40 + payloadLen > length) return null
            val next = buf.u8(6)
            // Extension headers are rare from apps; we skip such packets.
            if (next != PROTO_TCP && next != PROTO_UDP && next != PROTO_ICMPV6) return null
            val raw = buf.copyOf(40 + payloadLen)
            return IpPacket(raw, 6, next, raw.copyOfRange(8, 24), raw.copyOfRange(24, 40), 40, payloadLen)
        }
    }
}

class TcpSegment(
    val ip: IpPacket,
    val srcPort: Int,
    val dstPort: Int,
    val seq: Long,
    val ack: Long,
    val flags: Int,
    val window: Int,
    val mss: Int,
    val dataOffset: Int,
    val dataLength: Int,
) {
    fun has(flag: Int) = flags and flag != 0
    fun payload(): ByteArray = ip.raw.copyOfRange(dataOffset, dataOffset + dataLength)

    companion object {
        fun parse(ip: IpPacket): TcpSegment? {
            if (ip.protocol != PROTO_TCP || ip.payloadLength < 20) return null
            val b = ip.raw
            val o = ip.payloadOffset
            val hl = (b.u8(o + 12) ushr 4) * 4
            if (hl < 20 || hl > ip.payloadLength) return null
            var mss = -1
            var i = o + 20
            val end = o + hl
            while (i < end) {
                val kind = b.u8(i)
                if (kind == 0) break
                if (kind == 1) { i++; continue }
                if (i + 1 >= end) break
                val len = b.u8(i + 1)
                if (len < 2 || i + len > end) break
                if (kind == 2 && len == 4) mss = b.u16(i + 2)
                i += len
            }
            return TcpSegment(
                ip, b.u16(o), b.u16(o + 2), b.u32(o + 4), b.u32(o + 8), b.u8(o + 13), b.u16(o + 14), mss,
                o + hl, ip.payloadLength - hl,
            )
        }
    }
}

class UdpDatagram(val ip: IpPacket, val srcPort: Int, val dstPort: Int, val dataOffset: Int, val dataLength: Int) {
    fun payload(): ByteArray = ip.raw.copyOfRange(dataOffset, dataOffset + dataLength)

    companion object {
        fun parse(ip: IpPacket): UdpDatagram? {
            if (ip.protocol != PROTO_UDP || ip.payloadLength < 8) return null
            val o = ip.payloadOffset
            val len = ip.raw.u16(o + 4)
            if (len < 8 || len > ip.payloadLength) return null
            return UdpDatagram(ip, ip.raw.u16(o), ip.raw.u16(o + 2), o + 8, len - 8)
        }
    }
}

object PacketBuilder {
    private var ipId = 0

    @Synchronized private fun nextId(): Int { ipId = (ipId + 1) and 0xFFFF; return ipId }

    private fun ipHeader(out: ByteArray, src: ByteArray, dst: ByteArray, proto: Int, payloadLen: Int): Int {
        if (src.size == 4) {
            val total = 20 + payloadLen
            out[0] = 0x45
            out.put16(2, total)
            out.put16(4, nextId())
            out.put16(6, 0x4000) // don't fragment
            out[8] = 64
            out[9] = proto.toByte()
            System.arraycopy(src, 0, out, 12, 4)
            System.arraycopy(dst, 0, out, 16, 4)
            out.put16(10, Checksum.fold(Checksum.sum(out, 0, 20)))
            return 20
        }
        out[0] = 0x60
        out.put16(4, payloadLen)
        out[6] = proto.toByte()
        out[7] = 64
        System.arraycopy(src, 0, out, 8, 16)
        System.arraycopy(dst, 0, out, 24, 16)
        return 40
    }

    fun tcp(
        src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int,
        seq: Long, ack: Long, flags: Int, window: Int,
        data: ByteArray? = null, dataOff: Int = 0, dataLen: Int = data?.size ?: 0,
        mss: Int = -1,
    ): ByteArray {
        val optLen = if (mss > 0) 4 else 0
        val tcpLen = 20 + optLen + dataLen
        val ipLen = if (src.size == 4) 20 else 40
        val out = ByteArray(ipLen + tcpLen)
        ipHeader(out, src, dst, PROTO_TCP, tcpLen)
        val o = ipLen
        out.put16(o, srcPort)
        out.put16(o + 2, dstPort)
        out.put32(o + 4, seq and 0xFFFFFFFFL)
        out.put32(o + 8, ack and 0xFFFFFFFFL)
        out[o + 12] = (((20 + optLen) / 4) shl 4).toByte()
        out[o + 13] = flags.toByte()
        out.put16(o + 14, window.coerceIn(0, 0xFFFF))
        if (mss > 0) { out[o + 20] = 2; out[o + 21] = 4; out.put16(o + 22, mss) }
        if (dataLen > 0) System.arraycopy(data!!, dataOff, out, o + 20 + optLen, dataLen)
        val cs = Checksum.fold(Checksum.sum(out, o, tcpLen, Checksum.pseudo(src, dst, PROTO_TCP, tcpLen)))
        out.put16(o + 16, cs)
        return out
    }

    /** Builds UDP packet(s). Large IPv4 datagrams are split into IP fragments so they fit the TUN MTU. */
    fun udp(src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int, data: ByteArray, mtu: Int = 1500): List<ByteArray> {
        val udpLen = 8 + data.size
        val udp = ByteArray(udpLen)
        udp.put16(0, srcPort)
        udp.put16(2, dstPort)
        udp.put16(4, udpLen)
        System.arraycopy(data, 0, udp, 8, data.size)
        var cs = Checksum.fold(Checksum.sum(udp, 0, udpLen, Checksum.pseudo(src, dst, PROTO_UDP, udpLen)))
        if (cs == 0) cs = 0xFFFF
        udp.put16(6, cs)
        val ipLen = if (src.size == 4) 20 else 40
        if (ipLen + udpLen <= mtu || src.size != 4) {
            val out = ByteArray(ipLen + udpLen)
            ipHeader(out, src, dst, PROTO_UDP, udpLen)
            System.arraycopy(udp, 0, out, ipLen, udpLen)
            return listOf(out)
        }
        // IPv4 fragmentation: fragment payload sizes must be multiples of 8.
        val maxFrag = ((mtu - 20) / 8) * 8
        val id = nextId()
        val result = ArrayList<ByteArray>()
        var off = 0
        while (off < udpLen) {
            val len = minOf(maxFrag, udpLen - off)
            val more = off + len < udpLen
            val out = ByteArray(20 + len)
            out[0] = 0x45
            out.put16(2, 20 + len)
            out.put16(4, id)
            out.put16(6, (if (more) 0x2000 else 0) or (off / 8))
            out[8] = 64
            out[9] = PROTO_UDP.toByte()
            System.arraycopy(src, 0, out, 12, 4)
            System.arraycopy(dst, 0, out, 16, 4)
            out.put16(10, Checksum.fold(Checksum.sum(out, 0, 20)))
            System.arraycopy(udp, off, out, 20, len)
            result.add(out)
            off += len
        }
        return result
    }

    /** ICMP "port unreachable" back to the sender of [original]. Used to make QUIC fall back to TCP instantly. */
    fun portUnreachable(original: IpPacket): ByteArray {
        val quoteLen = minOf(original.raw.size, if (original.version == 4) 28 else 1232)
        val icmpLen = 8 + quoteLen
        val ipLen = if (original.version == 4) 20 else 40
        val out = ByteArray(ipLen + icmpLen)
        val proto = if (original.version == 4) PROTO_ICMP else PROTO_ICMPV6
        ipHeader(out, original.dst, original.src, proto, icmpLen)
        val o = ipLen
        if (original.version == 4) { out[o] = 3; out[o + 1] = 3 } else { out[o] = 1; out[o + 1] = 4 }
        System.arraycopy(original.raw, 0, out, o + 8, quoteLen)
        val initial = if (original.version == 4) 0L else Checksum.pseudo(original.dst, original.src, PROTO_ICMPV6, icmpLen)
        out.put16(o + 2, Checksum.fold(Checksum.sum(out, o, icmpLen, initial)))
        return out
    }
}

/** 32-bit sequence arithmetic. */
object Seq {
    fun add(a: Long, n: Long): Long = (a + n) and 0xFFFFFFFFL
    /** Signed distance a - b in sequence space. */
    fun diff(a: Long, b: Long): Int = (a - b).toInt()
}
