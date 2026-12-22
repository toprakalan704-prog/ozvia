package dev.ozvia.app.engine

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.ArrayBlockingQueue
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class DnsProtocol(val label: String) { DOH("DNS-over-HTTPS"), DOT("DNS-over-TLS"), PLAIN("Plain DNS") }

data class DnsProvider(
    val id: String,
    val name: String,
    val note: String,
    val dohUrl: String?,
    val dotHost: String?,
    val ips: List<String>,
) {
    companion object {
        val builtIn = listOf(
            DnsProvider("cloudflare", "Cloudflare", "Fast, no filtering", "https://cloudflare-dns.com/dns-query", "one.one.one.one", listOf("1.1.1.1", "1.0.0.1")),
            DnsProvider("quad9", "Quad9", "Blocks malware domains", "https://dns.quad9.net/dns-query", "dns.quad9.net", listOf("9.9.9.9", "149.112.112.112")),
            DnsProvider("google", "Google", "Fast, no filtering", "https://dns.google/dns-query", "dns.google", listOf("8.8.8.8", "8.8.4.4")),
            DnsProvider("adguard", "AdGuard", "Blocks ads and trackers", "https://dns.adguard-dns.com/dns-query", "dns.adguard-dns.com", listOf("94.140.14.14", "94.140.15.15")),
            DnsProvider("adguard_family", "AdGuard Family", "Ads, trackers and adult content", "https://family.adguard-dns.com/dns-query", "family.adguard-dns.com", listOf("94.140.14.15", "94.140.15.16")),
            DnsProvider("mullvad", "Mullvad", "Privacy focused, no filtering", "https://dns.mullvad.net/dns-query", "dns.mullvad.net", listOf("194.242.2.2")),
            DnsProvider("mullvad_adblock", "Mullvad Ad-block", "Blocks ads and trackers", "https://adblock.dns.mullvad.net/dns-query", "adblock.dns.mullvad.net", listOf("194.242.2.3")),
            DnsProvider("cloudflare_family", "Cloudflare Family", "Malware and adult content", "https://family.cloudflare-dns.com/dns-query", "family.cloudflare-dns.com", listOf("1.1.1.3", "1.0.0.3")),
        )

        fun byId(id: String) = builtIn.firstOrNull { it.id == id } ?: builtIn.first()
    }
}

/** What to use upstream. For CUSTOM_* the target string is a URL (DoH), host (DoT) or IP (plain). */
data class ResolverConfig(
    val providerId: String = "cloudflare",
    val protocol: DnsProtocol = DnsProtocol.DOH,
    val customDoh: String = "",
    val customDot: String = "",
    val customPlain: String = "",
)

interface Upstream {
    val encrypted: Boolean
    val label: String
    fun query(msg: ByteArray): ByteArray
    fun reset()
}

/** Minimal persistent HTTP/1.1 DoH client over a socket connected to a bootstrap IP. */
class DohUpstream(private val url: String, bootstrap: List<String>, private val hooks: SocketHooks) : Upstream {
    private val uri = URI(url)
    private val host = uri.host ?: throw IllegalArgumentException("Bad DoH URL")
    private val port = if (uri.port > 0) uri.port else 443
    private val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
    private val ips = bootstrap.ifEmpty { listOf(host) }
    private val pool = ArrayBlockingQueue<Conn>(4)
    override val encrypted = true
    override val label = "DoH · $host"

    private class Conn(val socket: SSLSocket) {
        val input = BufferedInputStream(socket.inputStream)
        val output = socket.outputStream
    }

    private fun open(): Conn {
        var last: Exception? = null
        for (ip in ips) {
            try {
                val raw = hooks.newTcp()
                raw.tcpNoDelay = true
                raw.connect(InetSocketAddress(InetAddress.getByName(ip), port), 5000)
                return Conn(tlsWrap(raw, host, port))
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("No DoH address")
    }

    override fun query(msg: ByteArray): ByteArray {
        repeat(2) { attempt ->
            val conn = pool.poll() ?: open()
            try {
                conn.socket.soTimeout = 5000
                val head = "POST $path HTTP/1.1\r\nHost: $host\r\nContent-Type: application/dns-message\r\n" +
                    "Accept: application/dns-message\r\nContent-Length: ${msg.size}\r\nConnection: keep-alive\r\n\r\n"
                conn.output.write(head.toByteArray(Charsets.US_ASCII) + msg)
                conn.output.flush()
                val (status, body, keepAlive) = readResponse(conn.input)
                if (status != 200) throw IllegalStateException("DoH HTTP $status")
                if (keepAlive && !pool.offer(conn)) runCatching { conn.socket.close() }
                if (!keepAlive) runCatching { conn.socket.close() }
                return body
            } catch (e: Exception) {
                runCatching { conn.socket.close() }
                if (attempt == 1) throw e
            }
        }
        throw IllegalStateException("unreachable")
    }

    override fun reset() {
        while (true) { val c = pool.poll() ?: break; runCatching { c.socket.close() } }
    }

    companion object {
        private fun readLine(i: InputStream): String {
            val sb = StringBuilder()
            while (true) {
                val c = i.read()
                if (c < 0) throw java.io.EOFException()
                if (c == '\n'.code) break
                if (c != '\r'.code) sb.append(c.toChar())
                if (sb.length > 8192) throw IllegalStateException("Header too long")
            }
            return sb.toString()
        }

        fun readResponse(i: InputStream): Triple<Int, ByteArray, Boolean> {
            val status = readLine(i).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IllegalStateException("Bad status")
            var length = -1
            var chunked = false
            var keepAlive = true
            while (true) {
                val line = readLine(i)
                if (line.isEmpty()) break
                val k = line.substringBefore(':').trim().lowercase()
                val v = line.substringAfter(':').trim().lowercase()
                when (k) {
                    "content-length" -> length = v.toInt()
                    "transfer-encoding" -> chunked = v.contains("chunked")
                    "connection" -> keepAlive = !v.contains("close")
                }
            }
            val d = DataInputStream(i)
            val body = if (chunked) {
                val out = java.io.ByteArrayOutputStream()
                while (true) {
                    val size = readLine(i).substringBefore(';').trim().toInt(16)
                    if (size == 0) { readLine(i); break }
                    val c = ByteArray(size); d.readFully(c); out.write(c); readLine(i)
                }
                out.toByteArray()
            } else {
                if (length !in 0..65535) throw IllegalStateException("Bad length")
                ByteArray(length).also { d.readFully(it) }
            }
            return Triple(status, body, keepAlive)
        }

        fun tlsWrap(raw: java.net.Socket, host: String, port: Int): SSLSocket {
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
            val params = ssl.sslParameters
            params.serverNames = listOf(javax.net.ssl.SNIHostName(host))
            params.endpointIdentificationAlgorithm = "HTTPS"
            ssl.sslParameters = params
            ssl.soTimeout = 5000
            ssl.startHandshake()
            if (!HostCheck.matches(host, ssl.session)) {
                ssl.close(); throw javax.net.ssl.SSLPeerUnverifiedException("Hostname mismatch for $host")
            }
            return ssl
        }
    }
}

/** DNS-over-TLS (RFC 7858): 2-byte length framing on a persistent TLS connection. */
class DotUpstream(private val host: String, bootstrap: List<String>, private val hooks: SocketHooks, private val port: Int = 853) : Upstream {
    private val ips = bootstrap.ifEmpty { listOf(host) }
    private val pool = ArrayBlockingQueue<SSLSocket>(4)
    override val encrypted = true
    override val label = "DoT · $host"

    private fun open(): SSLSocket {
        var last: Exception? = null
        for (ip in ips) {
            try {
                val raw = hooks.newTcp()
                raw.tcpNoDelay = true
                raw.connect(InetSocketAddress(InetAddress.getByName(ip), port), 5000)
                return DohUpstream.tlsWrap(raw, host, port)
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("No DoT address")
    }

    override fun query(msg: ByteArray): ByteArray {
        repeat(2) { attempt ->
            val s = pool.poll() ?: open()
            try {
                val framed = ByteArray(2 + msg.size).also { it.put16(0, msg.size); System.arraycopy(msg, 0, it, 2, msg.size) }
                s.outputStream.write(framed); s.outputStream.flush()
                val d = DataInputStream(s.inputStream)
                val len = d.readUnsignedShort()
                val body = ByteArray(len).also { d.readFully(it) }
                if (!pool.offer(s)) runCatching { s.close() }
                return body
            } catch (e: Exception) {
                runCatching { s.close() }
                if (attempt == 1) throw e
            }
        }
        throw IllegalStateException("unreachable")
    }

    override fun reset() { while (true) { val c = pool.poll() ?: break; runCatching { c.close() } } }
}

class PlainUpstream(private val servers: List<String>, private val hooks: SocketHooks, private val port: Int = 53) : Upstream {
    override val encrypted = false
    override val label = "Plain · ${servers.firstOrNull() ?: "?"}"

    override fun query(msg: ByteArray): ByteArray {
        var last: Exception? = null
        for (ip in servers) {
            try {
                hooks.newUdp().use { s ->
                    s.soTimeout = 3000
                    val addr = InetAddress.getByName(ip)
                    s.send(DatagramPacket(msg, msg.size, addr, port))
                    val buf = ByteArray(4096)
                    val deadline = System.currentTimeMillis() + 3000
                    while (System.currentTimeMillis() < deadline) {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        if (p.length >= 2 && buf.u16(0) == msg.u16(0)) {
                            val resp = buf.copyOf(p.length)
                            if (!DnsWire.isTruncated(resp)) return resp
                            return runCatching { queryTcp(addr, msg) }.getOrDefault(resp)
                        }
                    }
                }
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("No DNS server")
    }

    /** The server cut its UDP answer short (TC flag): fetch the full one over TCP. */
    private fun queryTcp(addr: InetAddress, msg: ByteArray): ByteArray = hooks.newTcp().use { s ->
        s.connect(InetSocketAddress(addr, port), 3000)
        s.soTimeout = 3000
        val framed = ByteArray(2 + msg.size).also { it.put16(0, msg.size); System.arraycopy(msg, 0, it, 2, msg.size) }
        s.getOutputStream().write(framed)
        val d = DataInputStream(s.getInputStream())
        val body = ByteArray(d.readUnsignedShort()).also { d.readFully(it) }
        if (body.size < 12 || body.u16(0) != msg.u16(0)) throw IllegalStateException("Bad DNS answer")
        body
    }

    override fun reset() {}
}

object Upstreams {
    fun build(cfg: ResolverConfig, hooks: SocketHooks): Upstream {
        if (cfg.providerId == "custom") {
            return when (cfg.protocol) {
                DnsProtocol.DOH -> DohUpstream(cfg.customDoh.trim(), emptyList(), hooks)
                DnsProtocol.DOT -> DotUpstream(cfg.customDot.trim(), emptyList(), hooks)
                DnsProtocol.PLAIN -> PlainUpstream(cfg.customPlain.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }, hooks)
            }
        }
        val p = DnsProvider.byId(cfg.providerId)
        return when (cfg.protocol) {
            DnsProtocol.DOH -> DohUpstream(p.dohUrl!!, p.ips, hooks)
            DnsProtocol.DOT -> DotUpstream(p.dotHost!!, p.ips, hooks)
            DnsProtocol.PLAIN -> PlainUpstream(p.ips, hooks)
        }
    }

    fun validateCustom(cfg: ResolverConfig): String? = when (cfg.protocol) {
        DnsProtocol.DOH -> {
            val u = runCatching { URI(cfg.customDoh.trim()) }.getOrNull()
            if (u != null && u.scheme == "https" && !u.host.isNullOrEmpty()) null else "Enter an https:// address"
        }
        DnsProtocol.DOT -> if (cfg.customDot.trim().matches(Regex("[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"))) null else "Enter a host name like dns.example.com"
        DnsProtocol.PLAIN -> {
            val ips = cfg.customPlain.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            if (ips.isNotEmpty() && ips.all { isIpLiteral(it) }) null else "Enter IP addresses, e.g. 9.9.9.9"
        }
    }

    fun isIpLiteral(s: String): Boolean =
        s.matches(Regex("""(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}""")) ||
            (s.contains(':') && s.matches(Regex("[0-9a-fA-F:]+")) && s.count { it == ':' } in 2..7)
}

/** Full DNS pipeline: filters, IPv4 preference, cache, upstream. */
class DnsService(
    private val stats: EngineStats,
    private val events: EventSink,
) {
    @Volatile var upstream: Upstream? = null
    @Volatile var blocklist = DomainSet()
    @Volatile var allowlist = DomainSet()
    @Volatile var preferIpv4 = false
    @Volatile var logQueries = false
    val cache = DnsCache()

    fun resolve(query: ByteArray): ByteArray? {
        val q = DnsWire.question(query) ?: return null
        stats.dnsQueries.incrementAndGet()
        if (blocklist.size > 0 && blocklist.matches(q.name) && !allowlist.matches(q.name)) {
            stats.dnsBlocked.incrementAndGet()
            if (logQueries) events.event(1, "Blocked ${q.name}")
            return DnsWire.blocked(query)
        }
        if (preferIpv4 && q.type == DnsWire.TYPE_AAAA) return DnsWire.noData(query)
        cache.get(query)?.let { stats.dnsCached.incrementAndGet(); return it }
        val up = upstream ?: return DnsWire.servFail(query)
        return try {
            val resp = up.query(query)
            if (up.encrypted) stats.dnsEncrypted.incrementAndGet()
            cache.put(query, resp)
            if (logQueries) events.event(0, "DNS ${q.name}")
            DnsWire.withId(resp, DnsWire.id(query))
        } catch (e: Exception) {
            stats.dnsFailed.incrementAndGet()
            events.event(2, "DNS lookup failed" + (if (logQueries) " for ${q.name}" else "") + ": ${e.message ?: e.javaClass.simpleName}")
            DnsWire.servFail(query)
        }
    }

    fun onNetworkChanged() {
        upstream?.reset()
        cache.clear()
    }

}

/**
 * Certificate name check that behaves the same on Android and desktop Java (the platform default
 * verifier differs: desktop Java rejects every name). The chain itself is already validated by the handshake.
 */
object HostCheck {
    fun matches(host: String, session: javax.net.ssl.SSLSession): Boolean {
        val cert = session.peerCertificates.firstOrNull() as? java.security.cert.X509Certificate ?: return false
        return matches(host, cert)
    }

    fun matches(host: String, cert: java.security.cert.X509Certificate): Boolean {
        val h = host.lowercase().trimEnd('.')
        val sans = cert.subjectAlternativeNames ?: return false
        val ipHost = Upstreams.isIpLiteral(h)
        for (san in sans) {
            val type = san[0] as Int
            val value = (san[1] as? String)?.lowercase()?.trimEnd('.') ?: continue
            if (ipHost && type == 7 && runCatching { java.net.InetAddress.getByName(value) == java.net.InetAddress.getByName(h) }.getOrDefault(false)) return true
            if (!ipHost && type == 2 && nameMatches(h, value)) return true
        }
        return false
    }

    internal fun nameMatches(host: String, pattern: String): Boolean {
        if (!pattern.startsWith("*.")) return host == pattern
        val suffix = pattern.substring(1) // ".example.com"
        return host.endsWith(suffix) && host.length > suffix.length && host.substring(0, host.length - suffix.length).indexOf('.') < 0
    }
}
