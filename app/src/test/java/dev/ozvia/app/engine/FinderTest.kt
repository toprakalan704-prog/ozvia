package dev.ozvia.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinderTest {
    private fun probe(vararg answers: Boolean): () -> StrategyProbe.Result {
        var i = 0
        return { answers[i++].let { StrategyProbe.Result("discord.com", DesyncMethod.NONE, it, 100, if (it) "HTTP 200" else "Connection reset") } }
    }
    private fun score(m: DesyncMethod, ms: Long, vararg passed: Int) =
        MethodScore(m, passed.mapIndexed { i, p -> SiteScore("site$i", p, Finder.TRIES, ms, null) })

    /** Measured on a real network: the filter let some connections through, and one lucky try read "Nothing blocked here". */
    @Test fun aLuckyFirstTryDoesNotCount() {
        val s = Finder.site("discord.com", probe(true, false, true, false, true))
        assertFalse(s.reliable); assertEquals(2, s.passed); assertEquals(4, s.tries); assertEquals("Connection reset", s.failure)
        val off = MethodScore(DesyncMethod.NONE, listOf(s))
        assertFalse(Finder.verdict(listOf(off, score(DesyncMethod.TLS_RECORD_SPLIT, 170, 5)), DesyncMethod.TLS_RECORD_SPLIT).contains("Nothing"))
    }

    @Test fun aBlockedSiteStopsAfterTwoFailures() = assertEquals(2, Finder.site("x", probe(false, false)).tries)
    @Test fun everyTryMustWork() = assertTrue(Finder.site("x", probe(true, true, true, true, true)).reliable)

    @Test fun reliableBeatsFast() = assertEquals(DesyncMethod.SPLIT, Finder.best(listOf(
        score(DesyncMethod.DISORDER, 50, 5, 4), score(DesyncMethod.SPLIT, 300, 5, 5)), DesyncMethod.NONE)?.method)

    @Test fun aWorkingMethodIsKept() = assertEquals(DesyncMethod.TLS_RECORD_SPLIT, Finder.best(listOf(
        score(DesyncMethod.TLS_RECORD_SPLIT, 178, 5, 5), score(DesyncMethod.TLS_RECORD, 169, 5, 5)), DesyncMethod.TLS_RECORD_SPLIT)?.method)

    @Test fun nothingWorks() {
        val all = listOf(score(DesyncMethod.NONE, 0, 0), score(DesyncMethod.SPLIT, 0, 0))
        assertEquals(null, Finder.best(all, DesyncMethod.SPLIT))
        assertTrue(Finder.verdict(all, DesyncMethod.SPLIT).startsWith("Nothing got through"))
    }

    @Test fun defaultProbeSitesIncludeRoblox() {
        val sites = dev.ozvia.app.data.Settings().probeSites.lines()
        assertTrue("Expected roblox.com in default probeSites: $sites", "roblox.com" in sites)
    }
}
