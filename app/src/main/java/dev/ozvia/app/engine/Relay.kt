package dev.ozvia.app.engine

import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

interface TunSink { fun write(packet: ByteArray) }

/** Platform hooks. On Android every socket is protected so it bypasses the tunnel. */
interface SocketHooks {
    fun newTcp(): Socket
    fun newUdp(): DatagramSocket
    /** Sets IP TTL / hop limit on a connected socket. Returns false if unsupported. */
    fun setTtl(socket: Socket, ttl: Int): Boolean
    fun defaultTtl(socket: Socket): Int = 64
}

class EngineStats {
    val bytesUp = AtomicLong()
    val bytesDown = AtomicLong()
    val tcpActive = AtomicInteger()
    val tcpTotal = AtomicLong()
    /** Real connection failures only. Cancelled and IPv6-fallback attempts are counted apart (see FailureClassifier). */
    val tcpFailed = AtomicLong()
    val tcpCancelled = AtomicLong()
    val tcpV6Unreachable = AtomicLong()
    val tcpDropped = AtomicLong()
    val udpActive = AtomicInteger()
    val udpTotal = AtomicLong()
    val quicBlocked = AtomicLong()
    val dnsQueries = AtomicLong()
    val dnsEncrypted = AtomicLong()
    val dnsCached = AtomicLong()
    val dnsBlocked = AtomicLong()
    val dnsFailed = AtomicLong()
    val desyncApplied = AtomicLong()

    fun reset() {
        listOf(bytesUp, bytesDown, tcpTotal, tcpFailed, tcpCancelled, tcpV6Unreachable, tcpDropped, udpTotal, quicBlocked, dnsQueries, dnsEncrypted, dnsCached, dnsBlocked, dnsFailed, desyncApplied).forEach { it.set(0) }
    }
}

data class RelayPolicy(
    val desync: DesyncConfig = DesyncConfig(),
    val blockQuic: Boolean = true,
    val logConnections: Boolean = false,
)

fun interface EventSink { fun event(level: Int, message: String) }

/**
 * Starts a daemon thread whose body can never take the app down. On Android an exception that escapes
 * any thread kills the whole process, so every engine thread goes through here.
 */
/** For timeouts. Unlike the wall clock it never jumps when the phone corrects its time. */
fun monotonicMs(): Long = System.nanoTime() / 1_000_000

fun guardedThread(name: String, events: EventSink?, stack: Long = 0, body: () -> Unit): Thread =
    Thread(null, {
        try { body() } catch (t: Throwable) {
            if (t is OutOfMemoryError) System.gc()
            runCatching { events?.event(2, "Internal error ($name): ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}") }
        }
    }, name, stack).apply { isDaemon = true; start() }

/** Bounded byte FIFO between the TUN side and the socket writer thread. */
internal class ByteQueue(val capacity: Int) {
    private val chunks = ArrayDeque<ByteArray>()
    private var size = 0
    private var closed = false
    private val lock = Object()

    fun free(): Int = synchronized(lock) { capacity - size }

    /** Adds up to [len] bytes, returns how many were accepted. */
    fun offer(b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
        if (closed) return 0
        val n = minOf(len, capacity - size)
        if (n <= 0) return 0
        chunks.addLast(b.copyOfRange(off, off + n))
        size += n
        lock.notifyAll()
        n
    }

    fun close() = synchronized(lock) { closed = true; lock.notifyAll() }

    /** Blocks until data is available. Returns null once closed and drained. */
    fun take(): ByteArray? = synchronized(lock) {
        while (chunks.isEmpty() && !closed) lock.wait()
        if (chunks.isEmpty()) return null
        val first = chunks.removeFirst()
        size -= first.size
        first
    }

    /** Takes more bytes waiting at most [timeoutMs]; returns null on timeout/close. */
    fun takeWithin(timeoutMs: Long): ByteArray? = synchronized(lock) {
        val deadline = monotonicMs() + timeoutMs
        while (chunks.isEmpty() && !closed) {
            val left = deadline - monotonicMs()
            if (left <= 0) return null
            lock.wait(left)
        }
        if (chunks.isEmpty()) return null
        val first = chunks.removeFirst()
        size -= first.size
        first
    }
}

data class FlowKey(val srcIp: InetAddress, val srcPort: Int, val dstIp: InetAddress, val dstPort: Int)

class TcpRelay(
    private val tun: TunSink,
    private val hooks: SocketHooks,
    private val stats: EngineStats,
    private val policy: () -> RelayPolicy,
    private val events: EventSink,
    private val clock: () -> Long = ::monotonicMs,
    /** Lets the engine answer a connection itself (DNS over TCP) instead of dialing out. */
    private val localSocket: (FlowKey) -> Socket? = { null },
) {
    companion object {
        const val MAX_FLOWS = 1024
        const val OUR_MSS = 1460
        const val QUEUE_BYTES = 256 * 1024
        const val MAX_INFLIGHT = 256 * 1024
        const val CONNECT_TIMEOUT_MS = 10_000
        const val IDLE_TIMEOUT_MS = 15 * 60_000L
        const val CLOSING_TIMEOUT_MS = 60_000L
        const val MIN_RTO = 250L
        const val MAX_RTO = 8_000L
        const val TLS_GATHER_MS = 120L
        const val THREAD_STACK = 192 * 1024L
    }

    enum class State { CONNECTING, SYN_RCVD, ESTABLISHED, CLOSED }

    internal class Seg(val seq: Long, val data: ByteArray, val fin: Boolean) {
        val length get() = data.size + if (fin) 1 else 0
    }

    internal inner class Flow(val key: FlowKey, val clientIsn: Long, clientMss: Int, val ourIsn: Long) {
        val src: ByteArray = key.srcIp.address
        val dst: ByteArray = key.dstIp.address
        val lock = Object()
        @Volatile var state = State.CONNECTING
        var rcvNxt = Seq.add(clientIsn, 1)
        var sndNxt = Seq.add(ourIsn, 1)
        var sndUna = Seq.add(ourIsn, 1)
        var clientWnd = 65535
        val mss = (if (clientMss > 0) minOf(clientMss, OUR_MSS) else 536).coerceAtLeast(64)
        val unacked = ArrayDeque<Seg>()
        var rto = MIN_RTO * 2
        var lastProgress = clock()
        @Volatile var lastActivity = clock()
        var clientFin = false
        var serverFin = false
        var finSeq = -1L
        var finAcked = false
        var closingSince = 0L
        var advertisedSmall = false
        val inbound = ByteQueue(QUEUE_BYTES)
        @Volatile var socket: Socket? = null
        @Volatile var host: String? = null

        fun window(): Int = minOf(65535, inbound.free())

        fun sendControl(flags: Int, seq: Long = sndNxt, mssOpt: Int = -1) {
            tun.write(PacketBuilder.tcp(dst, src, key.dstPort, key.srcPort, seq, rcvNxt, flags, window(), mss = mssOpt))
        }
    }

    private val flows = java.util.concurrent.ConcurrentHashMap<FlowKey, Flow>()
    private val isnSeed = AtomicLong(System.nanoTime() and 0xFFFFFFFFL)
    @Volatile private var running = true
    private val timer = guardedThread("ns-tcp-timer", events) { timerLoop() }

    val activeCount get() = flows.size

    fun handle(seg: TcpSegment) {
        val key = FlowKey(InetAddress.getByAddress(seg.ip.src), seg.srcPort, InetAddress.getByAddress(seg.ip.dst), seg.dstPort)
        val flow = flows[key]
        if (seg.has(TCP_RST)) { flow?.let { close(it, notifyClient = false) }; return }
        if (seg.has(TCP_SYN) && !seg.has(TCP_ACK)) { onSyn(key, flow, seg); return }
        if (flow == null) {
            // Unknown connection (e.g. after a restart): tell the app to drop it right away.
            if (!seg.has(TCP_FIN) || seg.dataLength > 0) rst(seg)
            return
        }
        onSegment(flow, seg)
    }

    private fun rst(seg: TcpSegment) {
        val ackFlag = if (seg.has(TCP_ACK)) 0 else TCP_ACK
        val seq = if (seg.has(TCP_ACK)) seg.ack else 0L
        val ack = Seq.add(seg.seq, (seg.dataLength + (if (seg.has(TCP_SYN)) 1 else 0) + (if (seg.has(TCP_FIN)) 1 else 0)).toLong())
        tun.write(PacketBuilder.tcp(seg.ip.dst, seg.ip.src, seg.dstPort, seg.srcPort, seq, ack, TCP_RST or ackFlag, 0))
    }

    private fun onSyn(key: FlowKey, existing: Flow?, seg: TcpSegment) {
        if (existing != null) {
            if (existing.clientIsn == seg.seq) {
                // Retransmitted SYN: answer again if we already replied, otherwise keep connecting.
                synchronized(existing.lock) { if (existing.state == State.SYN_RCVD) existing.sendControl(TCP_SYN or TCP_ACK, existing.ourIsn, OUR_MSS) }
                return
            }
            close(existing, notifyClient = false)
        }
        if (flows.size >= MAX_FLOWS) { stats.tcpDropped.incrementAndGet(); rst(seg); return }
        val isn = isnSeed.addAndGet(64_000L + (System.nanoTime() and 0xFFFF)) and 0xFFFFFFFFL
        val flow = Flow(key, seg.seq, seg.mss, isn)
        flow.clientWnd = seg.window
        if (flows.putIfAbsent(key, flow) != null) return
        stats.tcpActive.set(flows.size)
        stats.tcpTotal.incrementAndGet()
        guardedThread("ns-tcp-r", events, THREAD_STACK) { try { connect(flow) } catch (t: Throwable) { runCatching { close(flow, notifyClient = true) }; throw t } }
    }

    private fun connect(flow: Flow) {
        val sock: Socket
        try {
            sock = localSocket(flow.key) ?: hooks.newTcp()
            sock.tcpNoDelay = true
            sock.keepAlive = true
            sock.connect(InetSocketAddress(flow.key.dstIp, flow.key.dstPort), CONNECT_TIMEOUT_MS)
        } catch (e: Exception) {
            val clientGaveUp = synchronized(flow.lock) { flow.state == State.CLOSED }
            when (FailureClassifier.classify(e, clientClosed = clientGaveUp, dstIsIpv6 = flow.key.dstIp is Inet6Address)) {
                FailureClassifier.Outcome.CANCELLED -> stats.tcpCancelled.incrementAndGet()
                FailureClassifier.Outcome.V6_UNREACHABLE -> stats.tcpV6Unreachable.incrementAndGet()
                FailureClassifier.Outcome.FAILED -> stats.tcpFailed.incrementAndGet()
            }
            synchronized(flow.lock) { if (flow.state != State.CLOSED) flow.sendControl(TCP_RST or TCP_ACK, flow.ourIsn) }
            close(flow, notifyClient = false)
            return
        }
        synchronized(flow.lock) {
            if (flow.state == State.CLOSED) { runCatching { sock.close() }; return }
            flow.socket = sock
            flow.state = State.SYN_RCVD
            flow.lastProgress = clock()
            flow.sendControl(TCP_SYN or TCP_ACK, flow.ourIsn, OUR_MSS)
        }
        guardedThread("ns-tcp-w", events, THREAD_STACK) { try { writerLoop(flow, sock) } catch (t: Throwable) { runCatching { close(flow, notifyClient = true) }; throw t } }
        readerLoop(flow, sock)
    }

    private fun onSegment(flow: Flow, seg: TcpSegment) {
        var closeNow = false
        synchronized(flow.lock) {
            if (flow.state == State.CLOSED) return
            flow.lastActivity = clock()
            if (seg.has(TCP_ACK)) {
                // Not "== sndNxt": a server that speaks first may already have sent data by now.
                if (flow.state == State.SYN_RCVD && Seq.diff(seg.ack, flow.sndUna) >= 0 && Seq.diff(seg.ack, flow.sndNxt) <= 0) flow.state = State.ESTABLISHED
                onAck(flow, seg)
            }
            if (flow.state == State.CONNECTING) return // data before our SYN-ACK: client will retransmit
            if (seg.dataLength > 0 || seg.has(TCP_FIN)) {
                val d = Seq.diff(seg.seq, flow.rcvNxt)
                var accepted = 0
                var inOrderEnd = false
                if (d <= 0) {
                    val skip = -d
                    if (skip < seg.dataLength) {
                        accepted = flow.inbound.offer(seg.ip.raw, seg.dataOffset + skip, seg.dataLength - skip)
                        flow.rcvNxt = Seq.add(flow.rcvNxt, accepted.toLong())
                        if (accepted > 0) stats.bytesUp.addAndGet(accepted.toLong())
                        inOrderEnd = skip + accepted == seg.dataLength
                    } else {
                        inOrderEnd = skip == seg.dataLength || (skip == seg.dataLength + 1 && flow.clientFin)
                    }
                }
                if (seg.has(TCP_FIN) && inOrderEnd && !flow.clientFin && Seq.diff(Seq.add(seg.seq, seg.dataLength.toLong()), flow.rcvNxt) == 0) {
                    flow.clientFin = true
                    flow.rcvNxt = Seq.add(flow.rcvNxt, 1)
                    flow.inbound.close()
                    if (flow.closingSince == 0L) flow.closingSince = clock()
                }
                flow.advertisedSmall = flow.window() < QUEUE_BYTES / 4
                flow.sendControl(TCP_ACK)
            }
            if (flow.clientFin && flow.serverFin && flow.finAcked) closeNow = true
        }
        if (closeNow) close(flow, notifyClient = false)
    }

    /** Must hold flow.lock. */
    private fun onAck(flow: Flow, seg: TcpSegment) {
        val ack = seg.ack
        val ahead = Seq.diff(ack, flow.sndUna)
        val notBeyond = Seq.diff(ack, flow.sndNxt) <= 0
        if (ahead > 0 && notBeyond) {
            flow.sndUna = ack
            while (flow.unacked.isNotEmpty()) {
                val s = flow.unacked.first()
                val end = Seq.add(s.seq, s.length.toLong())
                if (Seq.diff(end, ack) <= 0) flow.unacked.removeFirst() else break
            }
            flow.rto = MIN_RTO * 2
            flow.lastProgress = clock()
            if (flow.finSeq >= 0 && Seq.diff(ack, Seq.add(flow.finSeq, 1)) >= 0) flow.finAcked = true
        }
        if (ahead >= 0 && notBeyond) flow.clientWnd = seg.window
        flow.lock.notifyAll()
    }

    /** Server -> app. Never sends more than the app's advertised window. */
    private fun readerLoop(flow: Flow, sock: Socket) {
        val buf = ByteArray(64 * 1024)
        try {
            val input = sock.getInputStream()
            while (true) {
                val allowed: Int = synchronized(flow.lock) {
                    var room: Int
                    while (true) {
                        if (flow.state == State.CLOSED) return
                        room = minOf(flow.clientWnd, MAX_INFLIGHT) - Seq.diff(flow.sndNxt, flow.sndUna)
                        if (room > 0) break
                        flow.lock.wait(500)
                    }
                    room
                }
                val n = input.read(buf, 0, minOf(allowed, buf.size))
                if (n < 0) {
                    synchronized(flow.lock) {
                        if (flow.state == State.CLOSED) return
                        flow.serverFin = true
                        flow.finSeq = flow.sndNxt
                        flow.unacked.addLast(Seg(flow.sndNxt, ByteArray(0), true))
                        flow.sendControl(TCP_FIN or TCP_ACK)
                        flow.sndNxt = Seq.add(flow.sndNxt, 1)
                        if (flow.closingSince == 0L) flow.closingSince = clock()
                    }
                    return
                }
                if (n == 0) continue
                stats.bytesDown.addAndGet(n.toLong())
                synchronized(flow.lock) {
                    if (flow.state == State.CLOSED) return
                    flow.lastActivity = clock()
                    var off = 0
                    while (off < n) {
                        val len = minOf(flow.mss, n - off)
                        val data = buf.copyOfRange(off, off + len)
                        if (flow.unacked.isEmpty()) flow.lastProgress = clock()
                        flow.unacked.addLast(Seg(flow.sndNxt, data, false))
                        tun.write(PacketBuilder.tcp(flow.dst, flow.src, flow.key.dstPort, flow.key.srcPort, flow.sndNxt, flow.rcvNxt, TCP_ACK or TCP_PSH, flow.window(), data))
                        flow.sndNxt = Seq.add(flow.sndNxt, len.toLong())
                        off += len
                    }
                }
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            if (flow.state != State.CLOSED) {
                synchronized(flow.lock) { flow.sendControl(TCP_RST or TCP_ACK) }
                close(flow, notifyClient = false)
            }
        }
    }

    /** App -> server, applying DPI desync to the first payload. */
    private fun writerLoop(flow: Flow, sock: Socket) {
        try {
            val out = sock.getOutputStream()
            var first = true
            while (true) {
                var chunk = flow.inbound.take() ?: break
                if (first) {
                    first = false
                    val pol = policy()
                    // A ClientHello can span several TCP segments; gather the whole record so splitting can see the SNI.
                    val rec = TlsHello.recordSize(chunk)
                    while (rec > chunk.size && rec <= 16 * 1024) chunk += flow.inbound.takeWithin(TLS_GATHER_MS) ?: break
                    val plan = DesyncEngine.plan(chunk, flow.key.dstPort, pol.desync)
                    flow.host = plan.host
                    if (plan.applied) stats.desyncApplied.incrementAndGet()
                    if (pol.logConnections) events.event(0, "TCP ${plan.host ?: flow.key.dstIp.hostAddress}:${flow.key.dstPort}" + if (plan.applied) " · ${plan.kind.lowercase().replace('_', ' ')}" else "")
                    writePlan(sock, out, plan, pol.desync)
                } else {
                    out.write(chunk)
                }
                maybeWindowUpdate(flow)
            }
            runCatching { sock.shutdownOutput() }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            if (flow.state != State.CLOSED) {
                synchronized(flow.lock) { flow.sendControl(TCP_RST or TCP_ACK) }
                close(flow, notifyClient = false)
            }
        }
    }

    private fun writePlan(sock: Socket, out: java.io.OutputStream, plan: DesyncPlan, cfg: DesyncConfig) {
        val parts = plan.parts
        for ((i, part) in parts.withIndex()) {
            if (part.lowTtl) {
                val restore = hooks.defaultTtl(sock)
                val ok = hooks.setTtl(sock, cfg.disorderTtl.coerceIn(1, 8))
                out.write(part.bytes); out.flush()
                if (ok) { Thread.sleep(3); hooks.setTtl(sock, restore) }
            } else {
                out.write(part.bytes); out.flush()
            }
            if (part.urgentAfter) runCatching { sock.sendUrgentData('a'.code) }
            // Tiny gap so the kernel does not coalesce the pieces into one segment.
            if (i < parts.size - 1 && parts.size <= 4) Thread.sleep(1)
        }
    }

    private fun maybeWindowUpdate(flow: Flow) {
        synchronized(flow.lock) {
            if (flow.state == State.CLOSED || flow.clientFin) return
            if (flow.advertisedSmall && flow.window() >= QUEUE_BYTES / 2) {
                flow.advertisedSmall = false
                flow.sendControl(TCP_ACK)
            }
        }
    }

    private fun timerLoop() {
        while (running) {
            try { Thread.sleep(100) } catch (_: InterruptedException) { return }
            val now = clock()
            for (flow in flows.values) try {
                var drop = false
                synchronized(flow.lock) {
                    if (flow.state == State.CLOSED) return@synchronized
                    if (flow.state == State.SYN_RCVD && now - flow.lastProgress > flow.rto) {
                        flow.sendControl(TCP_SYN or TCP_ACK, flow.ourIsn, OUR_MSS)
                        flow.lastProgress = now
                        flow.rto = minOf(flow.rto * 2, MAX_RTO)
                    }
                    if (flow.unacked.isNotEmpty() && now - flow.lastProgress > flow.rto) {
                        if (flow.clientWnd == 0) {
                            // Zero window: probe so the app re-announces its window when it opens.
                            flow.sendControl(TCP_ACK, Seq.add(flow.sndUna, -1))
                        } else {
                            var budget = flow.clientWnd
                            for (s in flow.unacked) {
                                if (budget <= 0) break
                                val flags = TCP_ACK or (if (s.fin) TCP_FIN else TCP_PSH)
                                tun.write(PacketBuilder.tcp(flow.dst, flow.src, flow.key.dstPort, flow.key.srcPort, s.seq, flow.rcvNxt, flags, flow.window(), s.data))
                                budget -= s.length
                            }
                        }
                        flow.lastProgress = now
                        flow.rto = minOf(flow.rto * 2, MAX_RTO)
                    }
                    if (flow.state == State.CONNECTING && now - flow.lastActivity > CONNECT_TIMEOUT_MS + 5_000) drop = true
                    if (flow.closingSince > 0 && now - flow.closingSince > CLOSING_TIMEOUT_MS) drop = true
                    if (now - flow.lastActivity > IDLE_TIMEOUT_MS) drop = true
                    if (flow.clientFin && flow.serverFin && flow.finAcked) drop = true
                }
                if (drop) close(flow, notifyClient = !(flow.clientFin && flow.serverFin))
            } catch (t: Throwable) {
                // One broken flow must not stop retransmits for the others.
                runCatching { close(flow, notifyClient = true) }
            }
        }
    }

    internal fun close(flow: Flow, notifyClient: Boolean) {
        synchronized(flow.lock) {
            if (flow.state == State.CLOSED) return
            if (notifyClient) flow.sendControl(TCP_RST or TCP_ACK)
            flow.state = State.CLOSED
            flow.inbound.close()
            flow.lock.notifyAll()
        }
        runCatching { flow.socket?.close() }
        flows.remove(flow.key, flow)
        stats.tcpActive.set(flows.size)
    }

    fun shutdown() {
        running = false
        timer.interrupt()
        flows.values.toList().forEach { close(it, notifyClient = true) }
        flows.clear()
        stats.tcpActive.set(0)
    }
}
