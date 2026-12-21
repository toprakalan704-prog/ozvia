package dev.ozvia.app.engine

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

/**
 * Relays UDP (games, voice/video calls, WebRTC, NTP...) through protected sockets.
 * QUIC (UDP/443) can be refused so browsers fall back to TCP, where desync applies.
 */
class UdpRelay(
    private val tun: TunSink,
    private val hooks: SocketHooks,
    private val stats: EngineStats,
    private val policy: () -> RelayPolicy,
    private val events: EventSink,
    private val mtu: Int = 1500,
) {
    companion object {
        const val MAX_SESSIONS = 512
        const val IDLE_MS = 120_000L
    }

    private class Session(val key: FlowKey, val socket: DatagramSocket) {
        @Volatile var lastActive = System.currentTimeMillis()
    }

    private val sessions = ConcurrentHashMap<FlowKey, Session>()
    @Volatile private var running = true

    fun handle(dg: UdpDatagram) {
        val ip = dg.ip
        if (dg.dstPort == 443 && policy().blockQuic) {
            stats.quicBlocked.incrementAndGet()
            tun.write(PacketBuilder.portUnreachable(ip))
            return
        }
        val key = FlowKey(InetAddress.getByAddress(ip.src), dg.srcPort, InetAddress.getByAddress(ip.dst), dg.dstPort)
        var s = sessions[key]
        if (s == null) {
            if (sessions.size >= MAX_SESSIONS) evictOldest()
            val sock = try {
                hooks.newUdp().also { it.connect(InetSocketAddress(key.dstIp, key.dstPort)) }
            } catch (e: Exception) {
                tun.write(PacketBuilder.portUnreachable(ip))
                return
            }
            s = Session(key, sock)
            val prev = sessions.putIfAbsent(key, s)
            if (prev != null) { sock.close(); s = prev } else {
                stats.udpTotal.incrementAndGet()
                stats.udpActive.set(sessions.size)
                if (policy().logConnections) events.event(0, "UDP ${key.dstIp.hostAddress}:${key.dstPort}")
                val session = s
                guardedThread("ns-udp", events, 128 * 1024L) { readLoop(session) }
            }
        }
        s.lastActive = System.currentTimeMillis()
        try {
            val payload = dg.payload()
            s.socket.send(DatagramPacket(payload, payload.size))
            stats.bytesUp.addAndGet(payload.size.toLong())
        } catch (e: Exception) {
            closeSession(s)
        }
    }

    private fun readLoop(s: Session) {
        val buf = ByteArray(65535)
        val src = s.key.dstIp.address
        val dst = s.key.srcIp.address
        try {
            s.socket.soTimeout = 10_000
            while (running && sessions[s.key] === s) {
                val p = DatagramPacket(buf, buf.size)
                try {
                    s.socket.receive(p)
                } catch (_: SocketTimeoutException) {
                    if (System.currentTimeMillis() - s.lastActive > IDLE_MS) break
                    continue
                }
                s.lastActive = System.currentTimeMillis()
                stats.bytesDown.addAndGet(p.length.toLong())
                val data = buf.copyOf(p.length)
                for (pkt in PacketBuilder.udp(src, dst, s.key.dstPort, s.key.srcPort, data, mtu)) tun.write(pkt)
            }
        } catch (_: Throwable) {
        } finally {
            closeSession(s)
        }
    }

    private fun evictOldest() {
        sessions.values.minByOrNull { it.lastActive }?.let { closeSession(it) }
    }

    private fun closeSession(s: Session) {
        if (sessions.remove(s.key, s)) stats.udpActive.set(sessions.size)
        runCatching { s.socket.close() }
    }

    fun shutdown() {
        running = false
        sessions.values.toList().forEach { closeSession(it) }
        stats.udpActive.set(0)
    }
}
