package dev.ozvia.app.engine

/** All tries of one site with one method. */
data class SiteScore(val host: String, val passed: Int, val tries: Int, val millis: Long, val failure: String?) {
    val reliable get() = tries > 0 && passed == tries
}

data class MethodScore(val method: DesyncMethod, val sites: List<SiteScore>) {
    /** Sites that opened on every try. */
    val ok get() = sites.count { it.reliable }
    val total get() = sites.size
    val anyPassed get() = sites.any { it.passed > 0 }
    val perfect get() = total > 0 && ok == total
    val passShare get() = sites.sumOf { it.passed }.toDouble() / sites.sumOf { it.tries }.coerceAtLeast(1)
    val avgMs get() = sites.filter { it.passed > 0 }.let { s -> if (s.isEmpty()) 0 else s.map { it.millis }.average().toLong() }
}

/**
 * Some filters block only part of the connections, so one lucky try proves nothing.
 * Every site is tried several times per method and counts only when all tries worked.
 */
object Finder {
    const val TRIES = 5
    private const val GIVE_UP_AFTER = 2

    /** Stops a site early once it has failed twice, so a blocked site doesn't cost five timeouts. */
    fun site(host: String, probe: () -> StrategyProbe.Result): SiteScore {
        val results = ArrayList<StrategyProbe.Result>()
        while (results.size < TRIES && results.count { !it.ok } < GIVE_UP_AFTER) results.add(probe())
        val passed = results.filter { it.ok }
        return SiteScore(host, passed.size, results.size, if (passed.isEmpty()) 0 else passed.map { it.millis }.average().toLong(),
            results.lastOrNull { !it.ok }?.detail)
    }

    /** A method in use that already opens everything is kept: a few milliseconds are no reason to switch. */
    fun best(results: List<MethodScore>, current: DesyncMethod): MethodScore? {
        val methods = results.filter { it.method != DesyncMethod.NONE }
        return methods.firstOrNull { it.method == current && it.perfect } ?: methods.filter { it.anyPassed }
            .sortedWith(compareByDescending<MethodScore> { it.ok }.thenByDescending { it.passShare }.thenBy { it.avgMs }).firstOrNull()
    }

    fun verdict(results: List<MethodScore>, current: DesyncMethod): String {
        val off = results.firstOrNull { it.method == DesyncMethod.NONE }
        val best = best(results, current)
        return when {
            off != null && off.perfect -> "Nothing seems blocked here. Light is enough."
            best == null -> "Nothing got through. Likely an IP block, which this can't bypass."
            best.perfect -> "${best.method.label} opened every site, every time."
            best.ok == 0 -> "No method was reliable. ${best.method.label} came closest."
            else -> "${best.method.label} was reliable on ${best.ok} of ${best.total} sites."
        }
    }
}
