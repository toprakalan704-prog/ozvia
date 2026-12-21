package dev.ozvia.app.engine

// Fixes the "Some requests failed · 460 connections" false alarm.
//
// In 0.3.7, TcpRelay.connect() bumped stats.tcpFailed in its catch block BEFORE
// checking whether the app had already closed that connection, and IPv6 attempts
// on networks without IPv6 also counted as failures. Apps do both all the time
// (Happy Eyeballs, cancelled preloads), so the counter climbed while everything worked.
//
// Use: in the catch block of TcpRelay.connect(), call
//     when (FailureClassifier.classify(e, clientClosed = flow.state == CLOSED, dstIsIpv6 = dst is Inet6Address)) {
//         Outcome.CANCELLED -> stats.tcpCancelled.incrementAndGet()
//         Outcome.V6_UNREACHABLE -> stats.tcpV6Unreachable.incrementAndGet()
//         Outcome.FAILED -> stats.tcpFailed.incrementAndGet()
//     }
// and in onSyn() count a full flow table as stats.tcpDropped, not tcpFailed.
// Then gate the Home warning with FailureClassifier.shouldWarn(...).

import java.net.NoRouteToHostException
import java.net.SocketException

object FailureClassifier {

    enum class Outcome { CANCELLED, V6_UNREACHABLE, FAILED }

    fun classify(e: Throwable, clientClosed: Boolean, dstIsIpv6: Boolean): Outcome {
        if (clientClosed) return Outcome.CANCELLED
        if (dstIsIpv6 && isUnreachable(e)) return Outcome.V6_UNREACHABLE
        return Outcome.FAILED
    }

    private fun isUnreachable(e: Throwable): Boolean {
        if (e is NoRouteToHostException) return true
        val msg = (e.message ?: "") + " " + (e.cause?.message ?: "")
        return e is SocketException &&
            (msg.contains("ENETUNREACH") || msg.contains("Network is unreachable") || msg.contains("EHOSTUNREACH"))
    }

    /**
     * Show "Some connections failed" on Home only when it's real:
     * at least [minFailures] real failures AND more than [maxRate] of all attempts
     * in the window (e.g. the last 60 s). Cancelled and IPv6 fallbacks never count.
     */
    fun shouldWarn(realFailed: Int, totalAttempts: Int, minFailures: Int = 10, maxRate: Float = 0.25f): Boolean {
        if (realFailed < minFailures || totalAttempts <= 0) return false
        return realFailed.toFloat() / totalAttempts > maxRate
    }
}
