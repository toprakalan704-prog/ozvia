package dev.ozvia.app.engine

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * An in-memory "socket" that answers DNS over TCP (RFC 7766: 2-byte length framing) with [resolve].
 * TcpRelay treats it like any server connection, so nothing listens on a real port and
 * other apps cannot reach it.
 */
class DnsTcpSocket(private val resolve: (ByteArray) -> ByteArray?) : Socket() {
    private val answers = LinkedBlockingQueue<ByteArray>(MAX_PENDING)
    @Volatile private var closed = false
    @Volatile private var inputDone = false

    private val input = object : InputStream() {
        private var cur = ByteArray(0)
        private var pos = 0

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= cur.size) {
                if (closed) throw IOException("Closed")
                // inputDone is read first: once it is set, no more answers can arrive after an empty poll.
                val done = inputDone
                val next = answers.poll(if (done) 0 else POLL_MS, TimeUnit.MILLISECONDS)
                if (next == null) { if (done) return -1 else continue }
                cur = next; pos = 0
            }
            val n = minOf(len, cur.size - pos)
            System.arraycopy(cur, pos, b, off, n)
            pos += n
            return n
        }
    }

    private val output = object : OutputStream() {
        private val pending = ByteArrayOutputStream()

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed || inputDone) throw IOException("Closed")
            pending.write(b, off, len)
            val data = pending.toByteArray()
            var p = 0
            while (data.size - p >= 2) {
                val size = data.u16(p)
                if (data.size - p - 2 < size) break
                answer(data.copyOfRange(p + 2, p + 2 + size))
                p += 2 + size
            }
            if (p > 0) { pending.reset(); pending.write(data, p, data.size - p) }
        }

        private fun answer(query: ByteArray) {
            val resp = resolve(query) ?: throw IOException("Malformed DNS query")
            if (resp.size > 0xFFFF) throw IOException("DNS answer too large")
            val framed = ByteArray(2 + resp.size)
            framed.put16(0, resp.size)
            System.arraycopy(resp, 0, framed, 2, resp.size)
            while (!answers.offer(framed, POLL_MS, TimeUnit.MILLISECONDS)) if (closed) throw IOException("Closed")
        }
    }

    override fun connect(endpoint: SocketAddress?, timeout: Int) {}
    override fun setTcpNoDelay(on: Boolean) {}
    override fun setKeepAlive(on: Boolean) {}
    override fun getInputStream(): InputStream = input
    override fun getOutputStream(): OutputStream = output
    override fun shutdownOutput() { inputDone = true }
    override fun sendUrgentData(data: Int) {}
    override fun isClosed() = closed
    override fun close() { closed = true; super.close() }

    private companion object {
        const val MAX_PENDING = 32
        const val POLL_MS = 200L
    }
}
