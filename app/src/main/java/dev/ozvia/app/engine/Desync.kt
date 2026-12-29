package dev.ozvia.app.engine

/**
 * On-device DPI desynchronisation. Everything here rewrites only how the first bytes of a
 * connection are packaged into TCP segments / TLS records. Content is never altered in a way the
 * server would see differently (TLS record splitting is valid TLS; HTTP tweaks are valid HTTP).
 */
enum class DesyncMethod(
    val label: String,
    val summary: String,
    val short: String = label,
    val plainLabel: String = label,
    val plainSummary: String = summary,
) {
    NONE(
        label = "Off",
        summary = "No reshaping. DNS and filters only.",
        plainLabel = "DNS only",
        plainSummary = "Only encrypted DNS and ad blocking. Does not change how connections open.",
    ),
    SPLIT(
        label = "Split",
        summary = "Cuts the site name across two packets.",
        plainLabel = "Light",
        plainSummary = "Gently breaks up the first handshake message. Fast for mild filters.",
    ),
    DISORDER(
        label = "Disorder",
        summary = "Split, sent out of order.",
        plainLabel = "Strong",
        plainSummary = "Sends opening parts out of order for stricter network filters.",
    ),
    OOB(
        label = "Split + OOB",
        summary = "Split with a junk byte in between.",
        short = "Split+OOB",
        plainLabel = "Extra marker",
        plainSummary = "Adds an out-of-band marker between opening parts for strict filters.",
    ),
    TLS_RECORD(
        label = "Record",
        summary = "Splits the hello into two TLS records.",
        plainLabel = "Two-part hello",
        plainSummary = "Divides the encrypted greeting into two smaller pieces.",
    ),
    TLS_RECORD_SPLIT(
        label = "Record + Split",
        summary = "Record and packet split together.",
        plainLabel = "Balanced",
        plainSummary = "Recommended. Works on most home Wi-Fi and mobile networks.",
    ),
    CHUNKS(
        label = "Chunks",
        summary = "Many tiny packets.",
        plainLabel = "Tiny pieces",
        plainSummary = "Sends the opening request in many small pieces. Useful as a fallback.",
    ),
}

enum class SplitPosition(val label: String) { SNI_MIDDLE("Middle of site name"), SNI_START("Start of site name"), FIXED("Fixed offset") }

data class DesyncConfig(
    val method: DesyncMethod = DesyncMethod.TLS_RECORD_SPLIT,
    val position: SplitPosition = SplitPosition.SNI_MIDDLE,
    val fixedOffset: Int = 2,
    val chunkSize: Int = 4,
    val chunkCount: Int = 16,
    val disorderTtl: Int = 1,
    val allPorts: Boolean = false,
    val httpHostSplit: Boolean = true,
    val httpMixCase: Boolean = false,
    val httpRemoveSpace: Boolean = false,
)

/** One write the relay performs on the server socket. */
data class WritePart(val bytes: ByteArray, val lowTtl: Boolean = false, val urgentAfter: Boolean = false) {
    override fun equals(other: Any?) = other is WritePart && bytes.contentEquals(other.bytes) && lowTtl == other.lowTtl && urgentAfter == other.urgentAfter
    override fun hashCode() = bytes.contentHashCode()
}

data class DesyncPlan(val parts: List<WritePart>, val applied: Boolean, val host: String?, val kind: String)

object TlsHello {
    data class Info(val host: String?, val hostOffset: Int, val hostLength: Int, val recordLength: Int)

    fun isHandshake(b: ByteArray): Boolean = b.size >= 6 && b[0] == 0x16.toByte() && b[1] == 0x03.toByte() && b[5] == 0x01.toByte()

    /** Total bytes of the first TLS record (header included), or -1. */
    fun recordSize(b: ByteArray): Int = if (b.size >= 5 && b[0] == 0x16.toByte() && b[1] == 0x03.toByte()) 5 + b.u16(3) else -1

    /** Parses as much of a ClientHello as is present. Offsets are relative to the start of [b]. */
    fun parse(b: ByteArray): Info? {
        if (!isHandshake(b)) return null
        val recLen = b.u16(3)
        try {
            var p = 5 + 4 // record header + handshake header
            p += 2 + 32 // version + random
            if (p >= b.size) return Info(null, -1, 0, recLen)
            p += 1 + b.u8(p) // session id
            p += 2 + b.u16(p) // cipher suites
            p += 1 + b.u8(p) // compression
            val extEnd = minOf(b.size, p + 2 + b.u16(p))
            p += 2
            while (p + 4 <= extEnd) {
                val type = b.u16(p)
                val len = b.u16(p + 2)
                val body = p + 4
                if (type == 0 && body + 5 <= b.size) {
                    // server_name: list len(2) type(1) name len(2) name
                    val nameLen = b.u16(body + 3)
                    val nameOff = body + 5
                    if (nameOff + nameLen <= b.size && nameLen in 1..255) {
                        return Info(String(b, nameOff, nameLen, Charsets.US_ASCII), nameOff, nameLen, recLen)
                    }
                }
                p = body + len
            }
        } catch (_: IndexOutOfBoundsException) {
        }
        return Info(null, -1, 0, recLen)
    }
}

object HttpRequest {
    private val methods = listOf("GET ", "POST ", "HEAD ", "PUT ", "OPTIONS ", "DELETE ", "PATCH ", "CONNECT ")

    fun isRequest(b: ByteArray): Boolean {
        val head = String(b, 0, minOf(8, b.size), Charsets.ISO_8859_1)
        return methods.any { head.startsWith(it) }
    }

    /** Returns (offset of "Host" header name, offset of value, value length) or null. */
    fun findHost(b: ByteArray): Triple<Int, Int, Int>? {
        val text = String(b, Charsets.ISO_8859_1)
        val idx = text.indexOf("\r\nhost:", ignoreCase = true)
        if (idx < 0) return null
        val name = idx + 2
        var v = name + 5
        while (v < text.length && text[v] == ' ') v++
        val end = text.indexOf("\r\n", v).let { if (it < 0) text.length else it }
        return Triple(name, v, end - v)
    }
}

object DesyncEngine {
    fun plan(first: ByteArray, port: Int, cfg: DesyncConfig): DesyncPlan {
        if (cfg.method == DesyncMethod.NONE || first.isEmpty()) return DesyncPlan(listOf(WritePart(first)), false, null, "none")
        if (TlsHello.isHandshake(first)) {
            if (!cfg.allPorts && port != 443) return DesyncPlan(listOf(WritePart(first)), false, null, "port")
            return planTls(first, cfg)
        }
        if (HttpRequest.isRequest(first)) return planHttp(first, cfg)
        return DesyncPlan(listOf(WritePart(first)), false, null, "other")
    }

    private val secondLevelTlds = setOf("com", "co", "net", "org", "gov", "edu", "gen", "web", "k12", "ac")

    /**
     * Finds the part filters look for: "roblox" in "clientsettingscdn.roblox.com".
     * Cutting the middle of the full address would leave "roblox.com" in one piece.
     */
    internal fun mainLabel(host: String): Pair<Int, Int> {
        val labels = host.split('.')
        var i = maxOf(0, labels.size - 2)
        if (i > 0 && labels.last().length == 2 && labels[i].lowercase() in secondLevelTlds) {
            i--
        }
        var off = 0
        for (k in 0 until i) off += labels[k].length + 1
        return off to labels[i].length
    }

    private fun splitPoint(info: TlsHello.Info?, size: Int, cfg: DesyncConfig): Int {
        val p = when {
            cfg.position == SplitPosition.FIXED || info == null || info.hostOffset < 0 || info.host == null -> cfg.fixedOffset
            cfg.position == SplitPosition.SNI_START -> info.hostOffset + mainLabel(info.host).first + 1
            else -> {
                val (at, n) = mainLabel(info.host)
                info.hostOffset + at + (n + 1) / 2
            }
        }
        return p.coerceIn(1, size - 1)
    }

    private fun planTls(b: ByteArray, cfg: DesyncConfig): DesyncPlan {
        if (b.size < 2) return DesyncPlan(listOf(WritePart(b)), false, null, "short")
        val info = TlsHello.parse(b)
        val host = info?.host
        val cut = splitPoint(info, b.size, cfg)
        val parts: List<WritePart> = when (cfg.method) {
            DesyncMethod.SPLIT -> listOf(WritePart(b.copyOfRange(0, cut)), WritePart(b.copyOfRange(cut, b.size)))
            DesyncMethod.DISORDER -> listOf(WritePart(b.copyOfRange(0, cut), lowTtl = true), WritePart(b.copyOfRange(cut, b.size)))
            DesyncMethod.OOB -> listOf(WritePart(b.copyOfRange(0, cut), urgentAfter = true), WritePart(b.copyOfRange(cut, b.size)))
            DesyncMethod.CHUNKS -> chunks(b, cfg)
            DesyncMethod.TLS_RECORD -> listOf(WritePart(recordSplit(b, cut) ?: b))
            DesyncMethod.TLS_RECORD_SPLIT -> {
                val re = recordSplit(b, cut)
                if (re == null) listOf(WritePart(b.copyOfRange(0, cut)), WritePart(b.copyOfRange(cut, b.size)))
                else {
                    // First record ends at 5 + (cut - 5); cut the TCP stream inside the second half of the main label.
                    val firstRecordEnd = cut
                    val nameLen = info?.host?.let { mainLabel(it).second } ?: (info?.hostLength ?: 4)
                    val tcpCut = (firstRecordEnd + 5 + maxOf(1, nameLen / 4)).coerceIn(1, re.size - 1)
                    listOf(WritePart(re.copyOfRange(0, tcpCut)), WritePart(re.copyOfRange(tcpCut, re.size)))
                }
            }
            DesyncMethod.NONE -> listOf(WritePart(b))
        }
        return DesyncPlan(parts, true, host, cfg.method.name)
    }

    private fun chunks(b: ByteArray, cfg: DesyncConfig): List<WritePart> {
        val size = cfg.chunkSize.coerceIn(1, 512)
        val count = cfg.chunkCount.coerceIn(1, 128)
        val out = ArrayList<WritePart>()
        var off = 0
        while (off < b.size && out.size < count) {
            val end = minOf(b.size, off + size)
            out.add(WritePart(b.copyOfRange(off, end)))
            off = end
        }
        if (off < b.size) out.add(WritePart(b.copyOfRange(off, b.size)))
        return out
    }

    /**
     * Splits the first TLS record at absolute offset [cut] (must be inside the record body) into two records.
     * Bytes after the first record are kept as they are.
     */
    fun recordSplit(b: ByteArray, cut: Int): ByteArray? {
        val recSize = TlsHello.recordSize(b)
        if (recSize < 0 || recSize > b.size) return null
        val bodyLen = recSize - 5
        val firstLen = cut - 5
        if (firstLen < 1 || firstLen >= bodyLen) return null
        val out = ByteArray(b.size + 5)
        // record 1
        out[0] = b[0]; out[1] = b[1]; out[2] = b[2]; out.put16(3, firstLen)
        System.arraycopy(b, 5, out, 5, firstLen)
        // record 2
        val r2 = 5 + firstLen
        out[r2] = b[0]; out[r2 + 1] = b[1]; out[r2 + 2] = b[2]; out.put16(r2 + 3, bodyLen - firstLen)
        System.arraycopy(b, 5 + firstLen, out, r2 + 5, bodyLen - firstLen)
        // trailing bytes
        if (b.size > recSize) System.arraycopy(b, recSize, out, recSize + 5, b.size - recSize)
        return out
    }

    private fun planHttp(src: ByteArray, cfg: DesyncConfig): DesyncPlan {
        var b = src
        if (cfg.httpRemoveSpace || cfg.httpMixCase) {
            val h = HttpRequest.findHost(b) ?: return DesyncPlan(listOf(WritePart(b)), false, null, "http")
            val text = String(b, Charsets.ISO_8859_1)
            val name = if (cfg.httpMixCase) "hoSt:" else text.substring(h.first, h.first + 5)
            val rebuilt = text.substring(0, h.first) + name + (if (cfg.httpRemoveSpace) "" else " ") + text.substring(h.second)
            b = rebuilt.toByteArray(Charsets.ISO_8859_1)
        }
        val host = HttpRequest.findHost(b)
        val hostName = host?.let { String(b, it.second, it.third, Charsets.ISO_8859_1) }
        if (!cfg.httpHostSplit || host == null || host.third < 2) {
            return DesyncPlan(listOf(WritePart(b)), b !== src, hostName, "http")
        }
        val (at, k) = mainLabel(hostName.orEmpty().substringBefore(':'))
        val cut = (host.second + at + (k + 1) / 2).coerceIn(host.second + 1, host.second + host.third - 1)
        val lowTtl = cfg.method == DesyncMethod.DISORDER
        return DesyncPlan(listOf(WritePart(b.copyOfRange(0, cut), lowTtl = lowTtl), WritePart(b.copyOfRange(cut, b.size))), true, hostName, "http")
    }
}
