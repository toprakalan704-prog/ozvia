package dev.ozvia.app.engine

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Drives TcpRelay like a phone app would: packets in from the "TUN", real sockets out to a local server.
 */
class TcpRelayTest {
    private val out = LinkedBlockingQueue<TcpSegment>()
    private val tun = object : TunSink {
        override fun write(packet: ByteArray) {
            val ip = IpPacket.parse(packet, packet.size) ?: return
            TcpSegment.parse(ip)?.let { out.add(it) }
        }
    }
    private val hooks = object : SocketHooks {
        override fun newTcp() = Socket()
        override fun newUdp() = DatagramSocket()
        override fun setTtl(socket: Socket, ttl: Int) = false
    }
    private val stats = EngineStats()
    private var policy = RelayPolicy(DesyncConfig(DesyncMethod.NONE))
    private val relay = TcpRelay(tun, hooks, stats, { policy }, { _, _ -> })
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val client = byteArrayOf(10, 111, 222.toByte(), 1)
    private val remote = InetAddress.getLoopbackAddress().address
    private val port = 41234

    @After fun tearDown() { relay.shutdown(); server.close() }

    private fun send(flags: Int, seq: Long, ack: Long, data: ByteArray? = null, window: Int = 65535, mss: Int = -1) {
        val pkt = PacketBuilder.tcp(client, remote, port, server.localPort, seq, ack, flags, window, data, mss = mss)
        relay.handle(TcpSegment.parse(IpPacket.parse(pkt, pkt.size)!!)!!)
    }

    private fun next(timeoutMs: Long = 3000): TcpSegment = out.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: error("no packet from relay")

    private fun handshake(clientIsn: Long, window: Int = 65535): Long {
        send(TCP_SYN, clientIsn, 0, window = window, mss = 1400)
        val synAck = next()
        assertTrue(synAck.has(TCP_SYN) && synAck.has(TCP_ACK))
        assertEquals(Seq.add(clientIsn, 1), synAck.ack)
        assertEquals(1400, minOf(synAck.mss, 1400))
        send(TCP_ACK, Seq.add(clientIsn, 1), Seq.add(synAck.seq, 1), window = window)
        return Seq.add(synAck.seq, 1)
    }

    @Test fun echoesDataAndClosesCleanly() {
        thread {
            server.accept().use { s ->
                val buf = ByteArray(100)
                val n = s.getInputStream().read(buf)
                s.getOutputStream().write(buf, 0, n)
                s.shutdownOutput()
                while (s.getInputStream().read(buf) >= 0) { }
            }
        }
        val isn = 0xFFFFFFF0L // exercises sequence wrap
        var srvSeq = handshake(isn)
        var cliSeq = Seq.add(isn, 1)
        send(TCP_ACK or TCP_PSH, cliSeq, srvSeq, "hello".toByteArray())
        cliSeq = Seq.add(cliSeq, 5)
        val got = ByteArrayOutputStream()
        var finSeen = false
        while (!finSeen) {
            val seg = next()
            if (seg.dataLength > 0) {
                assertEquals(srvSeq, seg.seq)
                got.write(seg.payload()); srvSeq = Seq.add(srvSeq, seg.dataLength.toLong())
                send(TCP_ACK, cliSeq, srvSeq)
            }
            if (seg.has(TCP_FIN)) { finSeen = true; srvSeq = Seq.add(srvSeq, 1); send(TCP_ACK, cliSeq, srvSeq) }
        }
        assertEquals("hello", got.toString())
        send(TCP_FIN or TCP_ACK, cliSeq, srvSeq)
        val last = next()
        assertEquals(Seq.add(cliSeq, 1), last.ack)
        Thread.sleep(300)
        assertEquals(0, relay.activeCount)
        assertEquals(5L, stats.bytesUp.get()); assertEquals(5L, stats.bytesDown.get())
    }

    @Test fun neverExceedsClientWindowAndRecoversAfterAck() {
        val payload = ByteArray(20_000) { (it % 256).toByte() }
        thread { server.accept().use { s -> s.getOutputStream().write(payload); s.getOutputStream().flush(); Thread.sleep(3000) } }
        val window = 3000
        val isn = 1000L
        var acked = handshake(isn, window)
        val cliSeq = Seq.add(isn, 1)
        val received = ByteArrayOutputStream()
        var rounds = 0
        while (received.size() < payload.size && rounds++ < 200) {
            // Collect everything sent for the current window, then check it fits.
            var inFlight = 0
            while (true) {
                val seg = out.poll(400, TimeUnit.MILLISECONDS) ?: break
                if (seg.dataLength == 0) continue
                if (seg.seq != Seq.add(acked, inFlight.toLong())) continue // retransmission
                inFlight += seg.dataLength
                received.write(seg.payload())
            }
            assertTrue("relay sent $inFlight bytes into a $window byte window", inFlight <= window)
            acked = Seq.add(acked, inFlight.toLong())
            send(TCP_ACK, cliSeq, acked, window = window)
        }
        assertArrayEquals(payload, received.toByteArray())
    }

    @Test fun retransmitsUnackedData() {
        thread { server.accept().use { s -> s.getOutputStream().write("abc".toByteArray()); Thread.sleep(3000) } }
        val srvSeq = handshake(5L)
        val first = generateSequence { next() }.first { it.dataLength > 0 }
        assertEquals(srvSeq, first.seq)
        // Don't ACK: the relay must send the same bytes again.
        val again = generateSequence { next(3000) }.first { it.dataLength > 0 }
        assertEquals(first.seq, again.seq)
        assertEquals("abc", String(again.payload()))
    }

    @Test fun retransmitsWhenTheServerSpeaksBeforeTheHandshakeIsDone() {
        thread { server.accept().use { s -> s.getOutputStream().write("abc".toByteArray()); Thread.sleep(3000) } }
        send(TCP_SYN, 5, 0, mss = 1400)
        val synAck = next()
        val first = generateSequence { next() }.first { it.dataLength > 0 }
        send(TCP_ACK, 6, Seq.add(synAck.seq, 1)) // acknowledges only the SYN, not the data
        val again = next()
        assertEquals(first.seq, again.seq)
        assertEquals("abc", String(again.payload()))
    }

    @Test fun refusedConnectionGetsReset() {
        val closedPort = ServerSocket(0).let { val p = it.localPort; it.close(); p }
        val pkt = PacketBuilder.tcp(client, remote, port, closedPort, 77, 0, TCP_SYN, 65535)
        relay.handle(TcpSegment.parse(IpPacket.parse(pkt, pkt.size)!!)!!)
        val rst = next(12_000)
        assertTrue(rst.has(TCP_RST))
        assertEquals(78L, rst.ack)
    }

    @Test fun desyncSplitsTheHelloOnTheWire() {
        policy = RelayPolicy(DesyncConfig(DesyncMethod.TLS_RECORD_SPLIT, allPorts = true))
        val hello = EngineTest().clientHello("blocked.example", padding = 200)
        val received = LinkedBlockingQueue<ByteArray>()
        thread {
            server.accept().use { s ->
                val all = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (all.size() < hello.size + 5) { val n = s.getInputStream().read(buf); if (n < 0) break; all.write(buf, 0, n) }
                received.add(all.toByteArray())
            }
        }
        val srvSeq = handshake(1L)
        send(TCP_ACK or TCP_PSH, 2L, srvSeq, hello)
        val wire = received.poll(5, TimeUnit.SECONDS)
        assertNotNull(wire)
        assertEquals(hello.size + 5, wire!!.size) // one extra TLS record header
        assertEquals(1L, stats.desyncApplied.get())
    }
}
