package dev.ozvia.app.engine

import dev.ozvia.app.engine.FailureClassifier.Outcome
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureClassifierTest {

    @Test fun appClosedFirst_isCancelled_notFailure() {
        assertEquals(Outcome.CANCELLED, FailureClassifier.classify(SocketException("Socket closed"), clientClosed = true, dstIsIpv6 = false))
    }

    @Test fun ipv6WithoutRoute_isFallback_notFailure() {
        assertEquals(Outcome.V6_UNREACHABLE, FailureClassifier.classify(NoRouteToHostException(), clientClosed = false, dstIsIpv6 = true))
        assertEquals(Outcome.V6_UNREACHABLE, FailureClassifier.classify(SocketException("connect failed: ENETUNREACH"), false, true))
    }

    @Test fun refusedIpv4_isRealFailure() {
        assertEquals(Outcome.FAILED, FailureClassifier.classify(ConnectException("Connection refused"), clientClosed = false, dstIsIpv6 = false))
    }

    @Test fun unreachableIpv4_isRealFailure() {
        assertEquals(Outcome.FAILED, FailureClassifier.classify(NoRouteToHostException(), clientClosed = false, dstIsIpv6 = false))
    }

    @Test fun warning_needsBothCountAndRate() {
        assertFalse(FailureClassifier.shouldWarn(realFailed = 3, totalAttempts = 4))      // too few
        assertFalse(FailureClassifier.shouldWarn(realFailed = 12, totalAttempts = 460))   // 2.6 %, normal noise
        assertTrue(FailureClassifier.shouldWarn(realFailed = 40, totalAttempts = 100))    // 40 %, really broken
        assertFalse(FailureClassifier.shouldWarn(realFailed = 10, totalAttempts = 0))
    }
}
