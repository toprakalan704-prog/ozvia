package dev.ozvia.app.engine

import java.util.concurrent.ConcurrentHashMap

object DnsWire {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val TYPE_HTTPS = 65
    const val TYPE_OPT = 41
    const val MIN_UDP = 512
    const val MAX_UDP = 4096

    data class Question(val name: String, val type: Int, val qclass: Int, val end: Int)

    fun id(m: ByteArray) = m.u16(0)
    fun isQuery(m: ByteArray) = m.size >= 12 && (m.u8(2) and 0x80) == 0 && m.u16(4) >= 1

    /** Reads a (possibly compressed) name starting at [start]; returns the name and the offset after it. */
    fun readName(m: ByteArray, start: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var p = start
        var end = -1
        var jumps = 0
        while (true) {
            if (p >= m.size) return null
            val len = m.u8(p)
            if (len == 0) { if (end < 0) end = p + 1; break }
            if (len and 0xC0 == 0xC0) {
                if (p + 1 >= m.size || ++jumps > 16) return null
                if (end < 0) end = p + 2
                p = ((len and 0x3F) shl 8) or m.u8(p + 1)
                continue
            }
            if (p + 1 + len > m.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(m, p + 1, len, Charsets.ISO_8859_1))
            p += 1 + len
        }
        return sb.toString().lowercase() to end
    }

    fun question(m: ByteArray): Question? {
        if (m.size < 12 || m.u16(4) < 1) return null
        val (name, end) = readName(m, 12) ?: return null
        if (end + 4 > m.size) return null
        return Question(name, m.u16(end), m.u16(end + 2), end + 4)
    }

    /** Response with only the header + question echoed and the given rcode. */
    private fun emptyResponse(query: ByteArray, q: Question, rcode: Int): ByteArray {
        val out = query.copyOf(q.end)
        out[2] = (0x80 or (query.u8(2) and 0x79)).toByte() // QR=1, keep opcode + RD
        out[3] = (0x80 or rcode).toByte() // RA=1
        out.put16(4, 1); out.put16(6, 0); out.put16(8, 0); out.put16(10, 0)
        return out
    }

    fun servFail(query: ByteArray): ByteArray? = question(query)?.let { emptyResponse(query, it, 2) }

    /** NOERROR with no answers: used for AAAA when IPv4 is preferred. */
    fun noData(query: ByteArray): ByteArray? = question(query)?.let { emptyResponse(query, it, 0) }

    /** Blocked domain: A -> 0.0.0.0, AAAA -> ::, everything else -> no data. */
    fun blocked(query: ByteArray): ByteArray? {
        val q = question(query) ?: return null
        val base = emptyResponse(query, q, 0)
        val rdata = when (q.type) { TYPE_A -> ByteArray(4); TYPE_AAAA -> ByteArray(16); else -> return base }
        val answer = ByteArray(12 + rdata.size)
        answer.put16(0, 0xC00C)
        answer.put16(2, q.type)
        answer.put16(4, 1)
        answer.put32(6, 60)
        answer.put16(10, rdata.size)
        val out = base + answer
        out.put16(6, 1)
        return out
    }

    fun withId(m: ByteArray, id: Int): ByteArray = m.copyOf().also { it.put16(0, id) }

    /** Smallest TTL among answer records (seconds), or null if there are none / it cannot be parsed. */
    fun minTtl(m: ByteArray): Int? {
        try {
            if (m.size < 12) return null
            val qd = m.u16(4)
            val an = m.u16(6)
            var p = 12
            repeat(qd) { p = (readName(m, p) ?: return null).second + 4 }
            var min: Int? = null
            repeat(an) {
                p = (readName(m, p) ?: return null).second
                val ttl = m.u32(p + 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val rdLen = m.u16(p + 8)
                p += 10 + rdLen
                min = if (min == null) ttl else minOf(min!!, ttl)
            }
            return min
        } catch (_: IndexOutOfBoundsException) {
            return null
        }
    }

    fun isTruncated(m: ByteArray) = m.size >= 12 && (m.u8(2) and 0x02) != 0

    /** Largest UDP answer the client accepts: its EDNS0 size (OPT record), or 512 without one. */
    fun udpLimit(query: ByteArray): Int {
        try {
            var p = 12
            repeat(query.u16(4)) { p = (readName(query, p) ?: return MIN_UDP).second + 4 }
            repeat(query.u16(6) + query.u16(8) + query.u16(10)) {
                p = (readName(query, p) ?: return MIN_UDP).second
                if (query.u16(p) == TYPE_OPT) return query.u16(p + 2).coerceIn(MIN_UDP, MAX_UDP)
                p += 10 + query.u16(p + 8)
            }
        } catch (_: IndexOutOfBoundsException) { }
        return MIN_UDP
    }

    /** Answers that do not fit are cut to header + question with TC set, so the client asks again over TCP. */
    fun fitUdp(query: ByteArray, response: ByteArray): ByteArray {
        if (response.size <= udpLimit(query)) return response
        val q = question(response) ?: return response
        val out = response.copyOf(q.end)
        out[2] = (out.u8(2) or 0x02).toByte()
        out.put16(4, 1); out.put16(6, 0); out.put16(8, 0); out.put16(10, 0)
        return out
    }

    fun rcode(m: ByteArray) = if (m.size >= 4) m.u8(3) and 0x0F else -1
}

/** Domain suffix matcher: "example.com" blocks example.com and every subdomain. */
class DomainSet(domains: Collection<String> = emptyList()) {
    private val set = HashSet<String>()

    init { domains.forEach { add(it) } }

    fun add(raw: String) {
        val d = normalize(raw) ?: return
        set.add(d)
    }

    val size get() = set.size

    fun matches(name: String): Boolean {
        var n = name.lowercase().trimEnd('.')
        while (true) {
            if (n in set) return true
            val dot = n.indexOf('.')
            if (dot < 0) return false
            n = n.substring(dot + 1)
        }
    }

    companion object {
        fun normalize(raw: String): String? {
            var s = raw.trim().lowercase()
            if (s.isEmpty() || s.startsWith("#") || s.startsWith("!")) return null
            // Accept hosts-file lines ("0.0.0.0 ads.example.com") and adblock-style "||example.com^".
            s = s.substringBefore('#').trim()
            val parts = s.split(Regex("\\s+"))
            if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::")) s = parts[1]
            s = s.removePrefix("||").removeSuffix("^").removePrefix("*.").removePrefix(".").trimEnd('.')
            if (s.isEmpty() || s == "localhost" || !s.contains('.')) return null
            if (!s.all { it.isLetterOrDigit() || it == '-' || it == '.' || it == '_' }) return null
            return s
        }
    }
}

/** Small TTL-respecting response cache keyed by name/type/class. */
class DnsCache(private val maxEntries: Int = 2048, private val clock: () -> Long = System::currentTimeMillis) {
    private class Entry(val response: ByteArray, val expires: Long)
    private val map = ConcurrentHashMap<String, Entry>()

    private fun key(q: DnsWire.Question) = "${q.name}|${q.type}|${q.qclass}"

    fun get(query: ByteArray): ByteArray? {
        val q = DnsWire.question(query) ?: return null
        val e = map[key(q)] ?: return null
        if (e.expires < clock()) { map.remove(key(q)); return null }
        return DnsWire.withId(e.response, DnsWire.id(query))
    }

    fun put(query: ByteArray, response: ByteArray) {
        val q = DnsWire.question(query) ?: return
        if (DnsWire.isTruncated(response)) return
        val rc = DnsWire.rcode(response)
        val ttl = when (rc) {
            0 -> DnsWire.minTtl(response) ?: 60 // no-data answers: short cache
            3 -> 60 // NXDOMAIN
            else -> return
        }.coerceIn(10, 3600)
        if (map.size >= maxEntries) map.keys.take(maxEntries / 4).forEach { map.remove(it) }
        map[key(q)] = Entry(response.copyOf(), clock() + ttl * 1000L)
    }

    fun clear() = map.clear()
    val size get() = map.size
}

object DefaultBlocklist {
    /** Compact built-in ad/tracker list. Users can add more (hosts or adblock syntax) in Filters. */
    val domains = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "googletagmanager.com", "googletagservices.com", "adservice.google.com", "app-measurement.com",
        "pagead2.googlesyndication.com", "admob.com", "adnxs.com", "adsrvr.org", "criteo.com", "criteo.net",
        "taboola.com", "outbrain.com", "scorecardresearch.com", "quantserve.com", "moatads.com",
        "amazon-adsystem.com", "advertising.com", "rubiconproject.com", "pubmatic.com", "openx.net",
        "casalemedia.com", "smartadserver.com", "adform.net", "bidswitch.net", "mathtag.com", "yieldmo.com",
        "an.facebook.com", "ads.tiktok.com",
        "analytics.tiktok.com", "ads.twitter.com", "ads-api.twitter.com", "analytics.twitter.com",
        "ads.linkedin.com", "px.ads.linkedin.com", "bat.bing.com", "clarity.ms", "hotjar.com", "mixpanel.com",
        "segment.io", "amplitude.com", "adjust.com", "appsflyer.com",
        "kochava.com", "flurry.com", "unityads.unity3d.com", "applovin.com",
        "applvn.com", "vungle.com", "chartboost.com", "inmobi.com", "ironsrc.com", "supersonicads.com",
        "startappservice.com", "mopub.com", "adcolony.com", "tapjoy.com", "yandexadexchange.net", "an.yandex.ru",
        "mc.yandex.ru", "adfox.ru", "ads.yahoo.com", "analytics.yahoo.com", "media.net", "zedo.com",
    )
}
