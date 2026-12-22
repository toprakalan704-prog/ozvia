package dev.ozvia.app.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DnsTcpTest {
    private val hooks = object : SocketHooks {
        override fun newTcp() = Socket()
        override fun newUdp() = DatagramSocket()
        override fun setTtl(socket: Socket, ttl: Int) = false
    }

    private fun query(id: Int, name: String, edns: Int? = null): ByteArray {
        val o = ByteArrayOutputStream()
        fun w16(v: Int) { o.write(v shr 8); o.write(v) }
        w16(id); w16(0x0100); w16(1); w16(0); w16(0); w16(if (edns == null) 0 else 1)
        name.split('.').forEach { o.write(it.length); o.write(it.toByteArray()) }
        o.write(0); w16(16); w16(1)
        if (edns != null) { o.write(0); w16(41); w16(edns); w16(0); w16(0); w16(0) }
        return o.toByteArray()
    }

    /** A valid answer with one TXT-typed record padded to [rdata] bytes. */
    private fun answer(q: ByteArray, rdata: Int): ByteArray {
        val end = DnsWire.question(q)!!.end
        val rec = ByteArray(12 + rdata)
        rec.put16(0, 0xC00C); rec.put16(2, 16); rec.put16(4, 1); rec.put32(6, 300); rec.put16(10, rdata)
        val out = q.copyOf(end) + rec
        out[2] = 0x81.toByte(); out[3] = 0x80.toByte()
        out.put16(6, 1); out.put16(10, 0)
        return out
    }

    private fun framed(m: ByteArray) = ByteArray(2).also { it.put16(0, m.size) } + m

    @Test fun answersSplitAndPipelinedQueriesInOrder() {
        val s = DnsTcpSocket { answer(it, 3000) }
        val q1 = query(1, "one.example"); val q2 = query(2, "two.example")
        val wire = framed(q1) + framed(q2)
        wire.forEach { s.getOutputStream().write(it.toInt()) } // worst case: one byte at a time
        s.shutdownOutput()
        val d = DataInputStream(s.getInputStream())
        for (q in listOf(q1, q2)) {
            val body = ByteArray(d.readUnsignedShort()).also { d.readFully(it) }
            assertArrayEquals(answer(q, 3000), body)
        }
        assertEquals(-1, d.read())
    }

    @Test(expected = IOException::class) fun malformedQueryClosesTheConnection() {
        DnsTcpSocket { null }.getOutputStream().write(framed(ByteArray(3)))
    }

    @Test fun closeUnblocksAWaitingReader() {
        val s = DnsTcpSocket { it }
        val result = LinkedBlockingQueue<String>()
        thread { result.add(try { s.getInputStream().read(); "read" } catch (_: IOException) { "closed" }) }
        Thread.sleep(100); s.close()
        assertEquals("closed", result.poll(3, TimeUnit.SECONDS))
    }

    @Test fun udpLimitFollowsEdns() {
        assertEquals(512, DnsWire.udpLimit(query(1, "a.example")))
        assertEquals(1232, DnsWire.udpLimit(query(1, "a.example", 1232)))
        assertEquals(512, DnsWire.udpLimit(query(1, "a.example", 100)))
        assertEquals(4096, DnsWire.udpLimit(query(1, "a.example", 65535)))
        assertEquals(512, DnsWire.udpLimit(query(1, "a.example", 1232).copyOf(29)))
    }

    @Test fun oversizedUdpAnswerIsTruncatedNotDropped() {
        val q = query(9, "big.example", 1232)
        val big = answer(q, 2000)
        val cut = DnsWire.fitUdp(q, big)
        assertTrue(DnsWire.isTruncated(cut))
        assertEquals(9, DnsWire.id(cut)); assertEquals(0, cut.u16(6)); assertEquals(0, DnsWire.rcode(cut))
        assertEquals("big.example", DnsWire.question(cut)!!.name)
        val small = answer(q, 100)
        assertSame(small, DnsWire.fitUdp(q, small))
        DnsCache().let { it.put(q, cut); assertNull(it.get(q)) }
    }

    @Test fun plainUpstreamRetriesTruncatedAnswerOverTcp() {
        val lo = InetAddress.getByName("127.0.0.1")
        val tcp = ServerSocket(0, 5, lo)
        val udp = DatagramSocket(tcp.localPort, lo)
        val q = query(77, "big.example")
        val full = answer(q, 2500)
        thread { val p = DatagramPacket(ByteArray(600), 600); udp.receive(p); val c = DnsWire.fitUdp(q, full); udp.send(DatagramPacket(c, c.size, p.socketAddress)) }
        thread { tcp.accept().use { s -> val d = DataInputStream(s.getInputStream()); d.readFully(ByteArray(d.readUnsignedShort())); s.getOutputStream().write(framed(full)) } }
        val got = PlainUpstream(listOf("127.0.0.1"), hooks, tcp.localPort).query(q)
        udp.close(); tcp.close()
        assertArrayEquals(full, got)
        assertFalse(DnsWire.isTruncated(got))
    }

    /** The whole path: TCP packets from an app, through TcpRelay, to the resolver and back. */
    @Test fun relayServesDnsWithoutDialingOut() {
        val out = LinkedBlockingQueue<TcpSegment>()
        val tun = object : TunSink { override fun write(packet: ByteArray) { TcpSegment.parse(IpPacket.parse(packet, packet.size)!!)?.let { out.add(it) } } }
        val noDial = object : SocketHooks by hooks { override fun newTcp(): Socket = throw IOException("must not dial") }
        val relay = TcpRelay(tun, noDial, EngineStats(), { RelayPolicy() }, { _, _ -> }, localSocket = { if (it.dstPort == 53) DnsTcpSocket { q -> answer(q, 5000) } else null })
        val app = byteArrayOf(10, 111, 222.toByte(), 1); val dns = byteArrayOf(10, 111, 222.toByte(), 2)
        fun send(flags: Int, seq: Long, ack: Long, data: ByteArray? = null) {
            val p = PacketBuilder.tcp(app, dns, 40000, 53, seq, ack, flags, 65535, data, mss = 1400)
            relay.handle(TcpSegment.parse(IpPacket.parse(p, p.size)!!)!!)
        }
        try {
            send(TCP_SYN, 100, 0)
            val synAck = out.poll(3, TimeUnit.SECONDS)!!
            assertTrue(synAck.has(TCP_SYN) && synAck.has(TCP_ACK))
            var srv = Seq.add(synAck.seq, 1)
            send(TCP_ACK, 101, srv)
            val q = query(5, "big.example")
            send(TCP_ACK or TCP_PSH, 101, srv, framed(q))
            val want = framed(answer(q, 5000))
            val got = ByteArrayOutputStream()
            while (got.size() < want.size) {
                val seg = out.poll(3, TimeUnit.SECONDS) ?: error("relay went quiet at ${got.size()} bytes")
                if (seg.dataLength == 0 || seg.seq != srv) continue
                got.write(seg.payload()); srv = Seq.add(srv, seg.dataLength.toLong())
                send(TCP_ACK, Seq.add(101, framed(q).size.toLong()), srv)
            }
            assertArrayEquals(want, got.toByteArray())
        } finally { relay.shutdown() }
    }
}
