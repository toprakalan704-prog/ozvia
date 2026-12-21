package dev.ozvia.app.engine

import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus

/**
 * End-to-end against real servers: encrypted DNS lookup, then a full TLS handshake and HTTPS request
 * pushed through TcpRelay as raw TUN packets, once per desync method. A broken split makes the server
 * reject the handshake, so this catches mistakes the loopback tests cannot.
 */
class LiveInternetTest {
    /** Segments from the relay, sorted by the client port they are addressed to. */
    private val queues = java.util.concurrent.ConcurrentHashMap<Int, LinkedBlockingQueue<TcpSegment>>()
    private fun queue(port: Int) = queues.getOrPut(port) { LinkedBlockingQueue() }
    private val tun = object : TunSink {
        override fun write(packet: ByteArray) {
            val ip = IpPacket.parse(packet, packet.size) ?: return
            TcpSegment.parse(ip)?.let { queue(it.dstPort).add(it) }
        }
    }
    private val hooks = object : SocketHooks {
        override fun newTcp() = Socket()
        override fun newUdp() = DatagramSocket()
        override fun setTtl(socket: Socket, ttl: Int) = false
    }
    private var policy = RelayPolicy(DesyncConfig(DesyncMethod.NONE))
    private val relay = TcpRelay(tun, hooks, EngineStats(), { policy }, { _, _ -> })
    private val client = byteArrayOf(10, 111, 222.toByte(), 1)
    private var nextPort = 40100

    @After fun tearDown() = relay.shutdown()

    private fun online(): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 4000) }; true
    } catch (_: Exception) { false }

    private fun resolve(host: String): InetAddress {
        val cf = DnsProvider.byId("cloudflare")
        val up = DohUpstream(cf.dohUrl!!, cf.ips, hooks)
        try {
            val resp = up.query(DnsAnswers.query(host))
            return DnsAnswers.firstAddress(resp) ?: error("no A record for $host")
        } finally { up.reset() }
    }

    /** Minimal TCP endpoint that plays the phone app's side of one connection. */
    private inner class Conn(private val dst: ByteArray, private val dstPort: Int) {
        private val port = nextPort++
        private val out = queue(port)
        private var cliSeq = 0x10000000L
        private var srvSeq = 0L
        private val pending = ByteArrayOutputStream()
        var closed = false; private set

        private fun send(flags: Int, data: ByteArray? = null, mss: Int = -1) {
            val pkt = PacketBuilder.tcp(client, dst, port, dstPort, cliSeq, srvSeq, flags, 65535, data, mss = mss)
            relay.handle(TcpSegment.parse(IpPacket.parse(pkt, pkt.size)!!)!!)
        }

        fun open() {
            send(TCP_SYN, mss = 1400)
            val synAck = out.poll(12, TimeUnit.SECONDS) ?: error("no SYN-ACK")
            assertTrue("SYN-ACK expected", synAck.has(TCP_SYN) && synAck.has(TCP_ACK))
            cliSeq = Seq.add(cliSeq, 1)
            srvSeq = Seq.add(synAck.seq, 1)
            send(TCP_ACK)
        }

        fun write(data: ByteArray) {
            var off = 0
            while (off < data.size) {
                val n = minOf(1400, data.size - off)
                send(TCP_ACK or TCP_PSH, data.copyOfRange(off, off + n))
                cliSeq = Seq.add(cliSeq, n.toLong())
                off += n
            }
        }

        /** Returns whatever in-order bytes arrive within [ms], acknowledging them like a real stack. */
        fun read(ms: Long): ByteArray {
            val deadline = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < deadline && pending.size() == 0 && !closed) {
                val seg = out.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (seg.has(TCP_RST)) { closed = true; break }
                if (seg.dataLength > 0 && seg.seq == srvSeq) {
                    pending.write(seg.payload()); srvSeq = Seq.add(srvSeq, seg.dataLength.toLong())
                    send(TCP_ACK)
                } else if (seg.dataLength > 0) send(TCP_ACK) // duplicate or out of order: re-ack
                if (seg.has(TCP_FIN)) { srvSeq = Seq.add(srvSeq, 1); send(TCP_ACK); closed = true }
            }
            return pending.toByteArray().also { pending.reset() }
        }
    }

    /** Full TLS handshake + GET through the relay. Returns the start of the HTTP response. */
    private fun httpsGet(ip: InetAddress, host: String): String {
        val conn = Conn(ip.address, 443)
        conn.open()
        val engine: SSLEngine = SSLContext.getDefault().createSSLEngine(host, 443).apply {
            useClientMode = true
            sslParameters = sslParameters.apply { serverNames = listOf(SNIHostName(host)); endpointIdentificationAlgorithm = "HTTPS" }
        }
        val session = engine.session
        val netOut = ByteBuffer.allocate(session.packetBufferSize * 2)
        var netIn = ByteBuffer.allocate(session.packetBufferSize * 4)
        val appIn = ByteBuffer.allocate(session.applicationBufferSize * 4)
        val empty = ByteBuffer.allocate(0)
        val response = StringBuilder()
        var requestSent = false
        engine.beginHandshake()
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val hs = engine.handshakeStatus
            when {
                hs == HandshakeStatus.NEED_TASK -> { while (true) { (engine.delegatedTask ?: break).run() } }
                hs == HandshakeStatus.NEED_WRAP || (hs == HandshakeStatus.NOT_HANDSHAKING && !requestSent) -> {
                    val src = if (hs == HandshakeStatus.NOT_HANDSHAKING) {
                        requestSent = true
                        ByteBuffer.wrap("GET / HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray())
                    } else empty
                    netOut.clear()
                    engine.wrap(src, netOut)
                    netOut.flip()
                    if (netOut.hasRemaining()) conn.write(ByteArray(netOut.remaining()).also { netOut.get(it) })
                }
                else -> {
                    if (netIn.position() == 0 || hs == HandshakeStatus.NEED_UNWRAP || requestSent) {
                        val got = conn.read(2000)
                        if (got.isEmpty() && conn.closed && netIn.position() == 0) break
                        if (netIn.remaining() < got.size) netIn = ByteBuffer.allocate(netIn.capacity() + got.size * 2).put(netIn.flip() as ByteBuffer)
                        netIn.put(got)
                    }
                    netIn.flip()
                    val r = engine.unwrap(netIn, appIn)
                    netIn.compact()
                    appIn.flip()
                    if (appIn.hasRemaining()) response.append(String(ByteArray(appIn.remaining()).also { appIn.get(it) }, Charsets.ISO_8859_1))
                    appIn.clear()
                    if (response.contains("\r\n")) return response.toString()
                    if (r.status == javax.net.ssl.SSLEngineResult.Status.CLOSED) break
                }
            }
        }
        return response.toString()
    }

    @Test fun dohResolvesARealName() {
        assumeTrue("needs internet", online())
        assertNotNull(resolve("example.com"))
    }

    @Test fun httpsWorksThroughEveryDesyncMethod() {
        assumeTrue("needs internet", online())
        val host = "example.com"
        val ip = resolve(host)
        val failures = mutableListOf<String>()
        for (m in DesyncMethod.entries) {
            policy = RelayPolicy(DesyncConfig(m))
            val head = runCatching { httpsGet(ip, host) }.getOrElse { "error: $it" }
            println("$m -> ${head.lineSequence().firstOrNull()}")
            if (!head.startsWith("HTTP/1.1 ")) failures += "$m: ${head.take(80)}"
        }
        assertTrue("Methods that broke HTTPS: $failures", failures.isEmpty())
    }

    @Test fun plainHttpWorksWithHostTricks() {
        assumeTrue("needs internet", online())
        val ip = resolve("example.com")
        policy = RelayPolicy(DesyncConfig(DesyncMethod.TLS_RECORD_SPLIT, httpHostSplit = true, httpMixCase = true, httpRemoveSpace = true))
        val conn = Conn(ip.address, 80)
        conn.open()
        conn.write("GET / HTTP/1.1\r\nHost: example.com\r\nConnection: close\r\n\r\n".toByteArray())
        val head = String(conn.read(10_000), Charsets.ISO_8859_1)
        assertTrue("got: ${head.take(80)}", head.startsWith("HTTP/1.1 "))
    }
}
