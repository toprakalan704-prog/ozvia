package dev.ozvia.app.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class EngineTest {
    private val a = byteArrayOf(10, 0, 0, 2)
    private val b = byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)

    /** Builds a realistic-looking ClientHello carrying [host] in the SNI extension. */
    fun clientHello(host: String, padding: Int = 0): ByteArray {
        val name = host.toByteArray()
        val sni = ByteArrayOutputStream().apply {
            val list = 3 + name.size
            write(byteArrayOf(0, 0, ((list + 2) shr 8).toByte(), (list + 2).toByte(), (list shr 8).toByte(), list.toByte(), 0, (name.size shr 8).toByte(), name.size.toByte()))
            write(name)
        }.toByteArray()
        val pad = if (padding > 0) byteArrayOf(0, 21, (padding shr 8).toByte(), padding.toByte()) + ByteArray(padding) else ByteArray(0)
        val ext = sni + pad
        val body = ByteArrayOutputStream().apply {
            write(byteArrayOf(3, 3)); write(ByteArray(32) { it.toByte() }) // version + random
            write(32); write(ByteArray(32) { 7 }) // session id
            write(byteArrayOf(0, 4, 0x13, 1, 0x13, 2)) // cipher suites
            write(byteArrayOf(1, 0)) // compression
            write(byteArrayOf((ext.size shr 8).toByte(), ext.size.toByte())); write(ext)
        }.toByteArray()
        val hs = byteArrayOf(1, 0, (body.size shr 8).toByte(), body.size.toByte()) + body
        return byteArrayOf(0x16, 3, 1, (hs.size shr 8).toByte(), hs.size.toByte()) + hs
    }

    private fun stripRecords(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var p = 0
        while (p + 5 <= b.size) {
            val len = b.u16(p + 3)
            out.write(b, p + 5, len)
            p += 5 + len
        }
        assertEquals("records must tile the buffer exactly", b.size, p)
        return out.toByteArray()
    }

    @Test fun tcpPacketRoundTripsWithValidChecksum() {
        val pkt = PacketBuilder.tcp(a, b, 40000, 443, 1000, 2000, TCP_ACK or TCP_PSH, 65535, "hello".toByteArray(), mss = 1460)
        val ip = IpPacket.parse(pkt, pkt.size)!!
        val seg = TcpSegment.parse(ip)!!
        assertEquals(40000, seg.srcPort); assertEquals(443, seg.dstPort)
        assertEquals(1000L, seg.seq); assertEquals(2000L, seg.ack); assertEquals(1460, seg.mss)
        assertEquals("hello", String(seg.payload()))
        assertEquals(0, Checksum.fold(Checksum.sum(pkt, 0, 20)))
        assertEquals(0, Checksum.fold(Checksum.sum(pkt, 20, pkt.size - 20, Checksum.pseudo(a, b, PROTO_TCP, pkt.size - 20))))
    }

    @Test fun ipv6TcpChecksumIsValid() {
        val s6 = ByteArray(16).also { it[0] = 0xfd.toByte(); it[15] = 1 }
        val d6 = ByteArray(16).also { it[0] = 0x26; it[15] = 2 }
        val pkt = PacketBuilder.tcp(s6, d6, 1, 2, 5, 6, TCP_SYN, 100)
        val ip = IpPacket.parse(pkt, pkt.size)!!
        assertEquals(6, ip.version)
        assertEquals(0, Checksum.fold(Checksum.sum(pkt, 40, pkt.size - 40, Checksum.pseudo(s6, d6, PROTO_TCP, pkt.size - 40))))
    }

    @Test fun largeUdpIsFragmentedAndReassembles() {
        val data = ByteArray(4000) { (it % 251).toByte() }
        val frags = PacketBuilder.udp(b, a, 53, 5353, data, 1500)
        assertTrue(frags.size >= 3)
        val whole = ByteArrayOutputStream()
        frags.forEachIndexed { i, f ->
            assertTrue(f.size <= 1500)
            val off = (f.u16(6) and 0x1FFF) * 8
            assertEquals(whole.size(), off)
            assertEquals(i < frags.size - 1, f.u16(6) and 0x2000 != 0)
            whole.write(f, 20, f.size - 20)
        }
        val udp = whole.toByteArray()
        assertEquals(8 + data.size, udp.u16(4))
        assertArrayEquals(data, udp.copyOfRange(8, udp.size))
    }

    @Test fun seqArithmeticWraps() {
        assertEquals(5L, Seq.add(0xFFFFFFFEL, 7))
        assertEquals(7, Seq.diff(5L, 0xFFFFFFFEL))
        assertEquals(-7, Seq.diff(0xFFFFFFFEL, 5L))
    }

    @Test fun parsesSni() {
        val hello = clientHello("www.example.com")
        val info = TlsHello.parse(hello)!!
        assertEquals("www.example.com", info.host)
        assertEquals("www.example.com", String(hello, info.hostOffset, info.hostLength))
    }

    @Test fun mainLabelFindsRegistrableName() {
        val cases = mapOf(
            "clientsettingscdn.roblox.com" to "roblox",
            "roblox.com" to "roblox",
            "www.ornek.com.tr" to "ornek",
            "www.bbc.co.uk" to "bbc",
            "example.co.uk" to "example",
            "com.tr" to "com",
            "x.com" to "x",
            "localhost" to "localhost",
            "" to "",
            "a..b" to "",
        )
        for ((host, want) in cases) {
            val (off, len) = DesyncEngine.mainLabel(host)
            assertEquals("mainLabel($host)", want, host.substring(off, off + len))
        }
    }

    @Test fun splitAndRecordSplitCutInsideMainLabel() {
        val hosts = listOf(
            "clientsettingscdn.roblox.com" to "roblox.com",
            "roblox.com" to "roblox.com",
            "a.b.c.roblox.com" to "roblox.com",
            "www.roblox.com" to "roblox.com",
            "auth.roblox.com" to "roblox.com",
            "apis.roblox.com" to "roblox.com",
            "assetdelivery.roblox.com" to "roblox.com",
            "setup.rbxcdn.com" to "rbxcdn.com",
            "www.ornek.com.tr" to "ornek.com.tr",
            "www.bbc.co.uk" to "bbc.co.uk",
            "x.com" to "x.com",
        )
        val methods = listOf(
            DesyncMethod.SPLIT,
            DesyncMethod.DISORDER,
            DesyncMethod.OOB,
            DesyncMethod.TLS_RECORD,
            DesyncMethod.TLS_RECORD_SPLIT,
        )
        for ((host, apex) in hosts) {
            val hello = clientHello(host, padding = 128)
            val info = TlsHello.parse(hello)!!
            assertEquals(host, info.host)
            val (labelOff, labelLen) = DesyncEngine.mainLabel(host)
            val label = host.substring(labelOff, labelOff + labelLen)
            for (method in methods) {
                val plan = DesyncEngine.plan(hello, 443, DesyncConfig(method))
                assertTrue("$method should apply for $host", plan.applied)
                assertTrue("$method has empty part for $host", plan.parts.all { it.bytes.isNotEmpty() })
                val wire = plan.parts.fold(ByteArray(0)) { acc, p -> acc + p.bytes }
                if (method == DesyncMethod.TLS_RECORD || method == DesyncMethod.TLS_RECORD_SPLIT) {
                    assertEquals(hello.size + 5, wire.size)
                    assertArrayEquals(stripRecords(hello), stripRecords(wire))
                    val wireStr = String(wire, Charsets.ISO_8859_1)
                    assertFalse("$method left $apex intact for $host", wireStr.contains(apex))
                    if (labelLen >= 2) {
                        assertFalse("$method left main label $label intact for $host", wireStr.contains(label))
                    }
                } else {
                    assertArrayEquals(hello, wire)
                }
                if (method != DesyncMethod.TLS_RECORD) {
                    for (part in plan.parts) {
                        val chunk = String(part.bytes, Charsets.ISO_8859_1)
                        assertFalse("$method left $apex in one packet for $host", chunk.contains(apex))
                        if (labelLen >= 2) {
                            assertFalse("$method left main label $label in one packet for $host", chunk.contains(label))
                        }
                    }
                }
            }
            val startPlan = DesyncEngine.plan(hello, 443, DesyncConfig(DesyncMethod.SPLIT, SplitPosition.SNI_START))
            for (part in startPlan.parts) {
                assertFalse("SNI_START left $apex intact for $host", String(part.bytes, Charsets.ISO_8859_1).contains(apex))
            }
        }
    }

    @Test fun httpHostSplitCutsInsideMainLabel() {
        val req = "GET / HTTP/1.1\r\nHost: clientsettingscdn.roblox.com\r\nAccept: */*\r\n\r\n".toByteArray()
        val plan = DesyncEngine.plan(req, 80, DesyncConfig(DesyncMethod.SPLIT))
        assertEquals(2, plan.parts.size)
        assertArrayEquals(req, plan.parts[0].bytes + plan.parts[1].bytes)
        for (part in plan.parts) {
            val s = String(part.bytes, Charsets.ISO_8859_1)
            assertFalse("HTTP split left roblox.com intact", s.contains("roblox.com"))
            assertFalse("HTTP split left roblox intact", s.contains("roblox"))
        }
    }

    @Test fun splitKeepsBytesAndCutsInsideName() {
        val hello = clientHello("discord.com")
        val plan = DesyncEngine.plan(hello, 443, DesyncConfig(DesyncMethod.SPLIT))
        assertTrue(plan.applied)
        assertEquals(2, plan.parts.size)
        assertArrayEquals(hello, plan.parts[0].bytes + plan.parts[1].bytes)
        val info = TlsHello.parse(hello)!!
        val cut = plan.parts[0].bytes.size
        assertTrue(cut > info.hostOffset && cut < info.hostOffset + info.hostLength)
    }

    @Test fun recordSplitProducesValidRecordsWithSameHandshake() {
        val hello = clientHello("youtube.com", padding = 300)
        for (m in listOf(DesyncMethod.TLS_RECORD, DesyncMethod.TLS_RECORD_SPLIT)) {
            val plan = DesyncEngine.plan(hello, 443, DesyncConfig(m))
            val wire = plan.parts.fold(ByteArray(0)) { acc, p -> acc + p.bytes }
            assertEquals(hello.size + 5, wire.size)
            assertArrayEquals(stripRecords(hello), stripRecords(wire))
            // the name must not appear intact in any single record
            val firstLen = wire.u16(3)
            val firstRecord = String(wire, 5, firstLen, Charsets.ISO_8859_1)
            assertFalse(firstRecord.contains("youtube.com"))
        }
    }

    @Test fun disorderMarksFirstPartLowTtl() {
        val plan = DesyncEngine.plan(clientHello("x.com"), 443, DesyncConfig(DesyncMethod.DISORDER))
        assertTrue(plan.parts[0].lowTtl); assertFalse(plan.parts[1].lowTtl)
    }

    @Test fun chunksCoverWholeHello() {
        val hello = clientHello("example.org")
        val plan = DesyncEngine.plan(hello, 443, DesyncConfig(DesyncMethod.CHUNKS, chunkSize = 3, chunkCount = 10))
        assertEquals(11, plan.parts.size)
        assertArrayEquals(hello, plan.parts.fold(ByteArray(0)) { acc, p -> acc + p.bytes })
    }

    @Test fun nonTlsPortIsLeftAloneUnlessAllPorts() {
        val hello = clientHello("example.org")
        assertFalse(DesyncEngine.plan(hello, 8443, DesyncConfig()).applied)
        assertTrue(DesyncEngine.plan(hello, 8443, DesyncConfig(allPorts = true)).applied)
        assertFalse(DesyncEngine.plan("random bytes".toByteArray(), 443, DesyncConfig()).applied)
    }

    @Test fun httpHostTricks() {
        val req = "GET / HTTP/1.1\r\nHost: blocked.example\r\nAccept: */*\r\n\r\n".toByteArray()
        val plan = DesyncEngine.plan(req, 80, DesyncConfig(DesyncMethod.SPLIT, httpMixCase = true, httpRemoveSpace = true))
        val wire = String(plan.parts.fold(ByteArray(0)) { acc, p -> acc + p.bytes })
        assertEquals("GET / HTTP/1.1\r\nhoSt:blocked.example\r\nAccept: */*\r\n\r\n", wire)
        assertEquals(2, plan.parts.size)
        assertFalse(String(plan.parts[0].bytes).contains("blocked.example"))
    }

    @Test fun dnsQuestionBlockAndNoData() {
        val q = DnsAnswers.query("ads.example.com", DnsWire.TYPE_A)
        val question = DnsWire.question(q)!!
        assertEquals("ads.example.com", question.name)
        val blocked = DnsWire.blocked(q)!!
        assertEquals(DnsWire.id(q), DnsWire.id(blocked))
        assertEquals(1, blocked.u16(6))
        assertEquals("0.0.0.0", DnsAnswers.firstAddress(blocked)!!.hostAddress)
        val nd = DnsWire.noData(DnsAnswers.query("x.com", DnsWire.TYPE_AAAA))!!
        assertEquals(0, nd.u16(6)); assertEquals(0, DnsWire.rcode(nd)); assertTrue(nd.u8(2) and 0x80 != 0)
        assertEquals(2, DnsWire.rcode(DnsWire.servFail(q)!!))
    }

    @Test fun domainSetMatchesSubdomainsAndFormats() {
        val set = DomainSet(listOf("doubleclick.net", "0.0.0.0 tracker.io", "||ads.example^", "# comment", "bad domain!", "localhost"))
        assertEquals(3, set.size)
        assertTrue(set.matches("doubleclick.net")); assertTrue(set.matches("stats.g.doubleclick.net"))
        assertTrue(set.matches("tracker.io")); assertTrue(set.matches("x.ads.example"))
        assertFalse(set.matches("example")); assertFalse(set.matches("notdoubleclick.net"))
    }

    @Test fun cacheHonoursTtlAndRewritesId() {
        var now = 0L
        val cache = DnsCache(clock = { now })
        val q = DnsAnswers.query("a.com")
        val resp = DnsWire.blocked(q)!! // carries TTL 60
        cache.put(q, resp)
        val q2 = DnsWire.withId(q, 4242)
        assertEquals(4242, DnsWire.id(cache.get(q2)!!))
        now = 61_000
        assertNull(cache.get(q2))
    }

    @Test fun portUnreachableQuotesOriginal() {
        val udp = PacketBuilder.udp(a, b, 5000, 443, ByteArray(40))[0]
        val icmp = PacketBuilder.portUnreachable(IpPacket.parse(udp, udp.size)!!)
        val ip = IpPacket.parse(icmp, icmp.size)!!
        assertEquals(PROTO_ICMP, ip.protocol)
        assertArrayEquals(b, ip.src); assertArrayEquals(a, ip.dst)
        assertEquals(0, Checksum.fold(Checksum.sum(icmp, 20, icmp.size - 20)))
    }

    @Test fun dohResponseParser() {
        val body = byteArrayOf(1, 2, 3, 4)
        val raw = "HTTP/1.1 200 OK\r\nContent-Type: application/dns-message\r\nContent-Length: 4\r\n\r\n".toByteArray() + body
        val (status, parsed, keep) = DohUpstream.readResponse(raw.inputStream())
        assertEquals(200, status); assertArrayEquals(body, parsed); assertTrue(keep)
        val chunked = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n4\r\n".toByteArray() + body + "\r\n0\r\n\r\n".toByteArray()
        val (s2, p2, k2) = DohUpstream.readResponse(chunked.inputStream())
        assertEquals(200, s2); assertArrayEquals(body, p2); assertFalse(k2)
    }

    @Test fun customResolverValidation() {
        assertNull(Upstreams.validateCustom(ResolverConfig("custom", DnsProtocol.DOH, customDoh = "https://dns.example/dns-query")))
        assertNotNull(Upstreams.validateCustom(ResolverConfig("custom", DnsProtocol.DOH, customDoh = "http://x")))
        assertNull(Upstreams.validateCustom(ResolverConfig("custom", DnsProtocol.DOT, customDot = "dns.example.com")))
        assertNull(Upstreams.validateCustom(ResolverConfig("custom", DnsProtocol.PLAIN, customPlain = "9.9.9.9")))
        assertNotNull(Upstreams.validateCustom(ResolverConfig("custom", DnsProtocol.PLAIN, customPlain = "abc.def")))
    }
}
