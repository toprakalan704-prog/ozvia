package dev.ozvia.app.engine

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status

/**
 * Tests whether a site can be reached with a given desync strategy by doing a real TLS
 * handshake (with certificate + hostname checks) and an HTTP HEAD request, from inside the app.
 * Only the sites the user lists are contacted.
 */
class StrategyProbe(private val hooks: SocketHooks, private val resolve: (String) -> InetAddress) {

    data class Result(val host: String, val method: DesyncMethod, val ok: Boolean, val millis: Long, val detail: String)

    fun probe(host: String, cfg: DesyncConfig, timeoutMs: Int = 7000): Result {
        val start = System.currentTimeMillis()
        var socket: Socket? = null
        return try {
            val addr = resolve(host)
            socket = hooks.newTcp().apply { tcpNoDelay = true; soTimeout = timeoutMs }
            socket.connect(InetSocketAddress(addr, 443), timeoutMs)
            val engine = SSLContext.getDefault().createSSLEngine(host, 443).apply {
                useClientMode = true
                sslParameters = sslParameters.also { p -> p.serverNames = listOf(SNIHostName(host)) }
            }
            val status = handshakeAndHead(engine, socket, host, cfg, start + timeoutMs)
            Result(host, cfg.method, true, System.currentTimeMillis() - start, status)
        } catch (e: Exception) {
            Result(host, cfg.method, false, System.currentTimeMillis() - start, describe(e))
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun describe(e: Exception): String = when (e) {
        is java.net.SocketTimeoutException -> "Timed out"
        is java.net.UnknownHostException -> "Name not found"
        is java.net.ConnectException -> "Connection refused"
        is javax.net.ssl.SSLPeerUnverifiedException -> "Certificate mismatch (possible interception)"
        is javax.net.ssl.SSLException -> "TLS failed: ${e.message?.take(60) ?: "reset"}"
        is java.net.SocketException -> "Connection reset"
        else -> e.message?.take(60) ?: e.javaClass.simpleName
    }

    private fun handshakeAndHead(engine: SSLEngine, socket: Socket, host: String, cfg: DesyncConfig, deadline: Long): String {
        val session = engine.session
        val netOut = ByteBuffer.allocate(session.packetBufferSize)
        var netIn = ByteBuffer.allocate(session.packetBufferSize * 2)
        var appIn = ByteBuffer.allocate(session.applicationBufferSize * 2)
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val empty = ByteBuffer.allocate(0)
        var firstFlight = true
        val readBuf = ByteArray(16 * 1024)

        fun readMore() {
            if (System.currentTimeMillis() > deadline) throw java.net.SocketTimeoutException()
            val n = input.read(readBuf)
            if (n < 0) throw java.net.SocketException("closed")
            if (netIn.remaining() < n) netIn = ByteBuffer.allocate(netIn.capacity() * 2 + n).put(netIn.flip() as ByteBuffer)
            netIn.put(readBuf, 0, n)
        }

        engine.beginHandshake()
        var hs = engine.handshakeStatus
        while (hs != HandshakeStatus.FINISHED && hs != HandshakeStatus.NOT_HANDSHAKING) {
            when (hs) {
                HandshakeStatus.NEED_WRAP -> {
                    netOut.clear()
                    val r = engine.wrap(empty, netOut)
                    netOut.flip()
                    val bytes = ByteArray(netOut.remaining()).also { netOut.get(it) }
                    if (firstFlight && bytes.isNotEmpty()) {
                        firstFlight = false
                        val plan = DesyncEngine.plan(bytes, 443, cfg)
                        for (part in plan.parts) {
                            if (part.lowTtl) {
                                val restore = hooks.defaultTtl(socket)
                                val ok = hooks.setTtl(socket, cfg.disorderTtl)
                                output.write(part.bytes); output.flush()
                                if (ok) { Thread.sleep(3); hooks.setTtl(socket, restore) }
                            } else { output.write(part.bytes); output.flush() }
                            if (part.urgentAfter) runCatching { socket.sendUrgentData('a'.code) }
                            Thread.sleep(1)
                        }
                    } else if (bytes.isNotEmpty()) { output.write(bytes); output.flush() }
                    hs = r.handshakeStatus
                }
                HandshakeStatus.NEED_UNWRAP -> {
                    netIn.flip()
                    val r = engine.unwrap(netIn, appIn)
                    netIn.compact()
                    when (r.status) {
                        Status.BUFFER_UNDERFLOW -> readMore()
                        Status.BUFFER_OVERFLOW -> appIn = ByteBuffer.allocate(appIn.capacity() * 2).put(appIn.flip() as ByteBuffer)
                        Status.CLOSED -> throw java.net.SocketException("TLS closed")
                        else -> {}
                    }
                    hs = r.handshakeStatus
                }
                HandshakeStatus.NEED_TASK -> {
                    while (true) { val t = engine.delegatedTask ?: break; t.run() }
                    hs = engine.handshakeStatus
                }
                else -> hs = engine.handshakeStatus
            }
        }
        if (!HostCheck.matches(host, engine.session)) {
            throw javax.net.ssl.SSLPeerUnverifiedException("hostname")
        }
        // Handshake passed. Some DPI only cuts after it, so also ask for a response.
        val req = ByteBuffer.wrap("HEAD / HTTP/1.1\r\nHost: $host\r\nUser-Agent: Ozvia-check\r\nConnection: close\r\n\r\n".toByteArray())
        netOut.clear()
        engine.wrap(req, netOut)
        netOut.flip()
        output.write(ByteArray(netOut.remaining()).also { netOut.get(it) }); output.flush()
        while (true) {
            netIn.flip()
            val r = engine.unwrap(netIn, appIn)
            netIn.compact()
            if (appIn.position() >= 12) {
                appIn.flip()
                val text = String(ByteArray(minOf(appIn.remaining(), 64)).also { appIn.get(it) }, Charsets.ISO_8859_1)
                val code = text.split(' ').getOrNull(1) ?: "?"
                return "HTTP $code"
            }
            when (r.status) {
                Status.BUFFER_OVERFLOW -> appIn = ByteBuffer.allocate(appIn.capacity() * 2).put(appIn.flip() as ByteBuffer)
                Status.CLOSED -> return "TLS OK"
                else -> if (r.bytesConsumed() == 0) readMore()
            }
        }
    }
}

object DnsAnswers {
    /** First A (or AAAA) address in a response. */
    fun firstAddress(m: ByteArray): InetAddress? {
        try {
            val qd = m.u16(4); val an = m.u16(6)
            var p = 12
            repeat(qd) { p = (DnsWire.readName(m, p) ?: return null).second + 4 }
            repeat(an) {
                p = (DnsWire.readName(m, p) ?: return null).second
                val type = m.u16(p); val rdLen = m.u16(p + 8)
                val rd = p + 10
                if ((type == DnsWire.TYPE_A && rdLen == 4) || (type == DnsWire.TYPE_AAAA && rdLen == 16)) {
                    return InetAddress.getByAddress(m.copyOfRange(rd, rd + rdLen))
                }
                p = rd + rdLen
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun query(host: String, type: Int = DnsWire.TYPE_A): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val id = (Math.random() * 65535).toInt()
        out.write(byteArrayOf((id shr 8).toByte(), id.toByte(), 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in host.trimEnd('.').split('.')) { out.write(label.length); out.write(label.toByteArray(Charsets.US_ASCII)) }
        out.write(0)
        out.write(byteArrayOf(0, type.toByte(), 0, 1))
        return out.toByteArray()
    }
}
