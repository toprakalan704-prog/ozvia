package dev.ozvia.app.data

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import dev.ozvia.app.engine.EngineStats
import dev.ozvia.app.engine.EventSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Status { OFF, CONNECTING, ON, STOPPING, ERROR }

data class TunnelState(val status: Status = Status.OFF, val since: Long = 0L, val message: String? = null)

data class LogEntry(val time: Long, val level: Int, val text: String)

data class LiveStats(
    val upBps: Long = 0,
    val downBps: Long = 0,
    val up: Long = 0,
    val down: Long = 0,
    val tcpActive: Int = 0,
    val tcpTotal: Long = 0,
    val udpActive: Int = 0,
    val dnsQueries: Long = 0,
    val dnsEncrypted: Long = 0,
    val dnsCached: Long = 0,
    val dnsBlocked: Long = 0,
    val dnsFailed: Long = 0,
    val desync: Long = 0,
    val quicBlocked: Long = 0,
    val failed: Long = 0,
    val downHistory: List<Long> = List(HISTORY) { 0L },
    val upHistory: List<Long> = List(HISTORY) { 0L },
) {
    companion object { const val HISTORY = 60 }
}

/** Process-wide state shared by the VPN service, tile and UI. */
object Shield {
    lateinit var settings: SettingsStore
        private set
    val stats = EngineStats()
    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs
    private val _live = MutableStateFlow(LiveStats())
    val live: StateFlow<LiveStats> = _live

    private var lastUp = 0L
    private var lastDown = 0L

    val events = EventSink { level, message -> log(level, message) }

    @Volatile var appContext: Context? = null
        private set

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (!::settings.isInitialized) settings = SettingsStore(context.applicationContext)
        Cloud.init(context)
        VpnConfig.init(context)
        Isp.init(context)
    }

    /** When the VPN server last answered, or 0. Only used in VPN mode. */
    val handshake = MutableStateFlow(0L)

    fun setState(status: Status, message: String? = null) {
        val prev = _state.value
        val since = if (status == prev.status) prev.since else System.currentTimeMillis()
        _state.value = TunnelState(status, since, message)
    }

    fun log(level: Int, text: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, text)
        synchronized(this) {
            val list = _logs.value
            _logs.value = if (list.size >= 400) list.drop(80) + entry else list + entry
        }
    }

    fun clearLogs() { _logs.value = emptyList() }

    /** For screenshot tests. */
    internal fun setLive(l: LiveStats) { _live.value = l }

    fun resetSession() {
        stats.reset()
        lastUp = 0; lastDown = 0; handshake.value = 0
        _live.value = LiveStats()
    }

    /** Called once per second by the service. */
    fun sample() {
        val s = stats
        val up = s.bytesUp.get()
        val down = s.bytesDown.get()
        val upBps = (up - lastUp).coerceAtLeast(0)
        val downBps = (down - lastDown).coerceAtLeast(0)
        lastUp = up; lastDown = down
        val prev = _live.value
        _live.value = LiveStats(
            upBps, downBps, up, down,
            s.tcpActive.get(), s.tcpTotal.get(), s.udpActive.get(),
            s.dnsQueries.get(), s.dnsEncrypted.get(), s.dnsCached.get(), s.dnsBlocked.get(), s.dnsFailed.get(),
            s.desyncApplied.get(), s.quicBlocked.get(), s.tcpFailed.get(),
            (prev.downHistory.drop(1) + downBps), (prev.upHistory.drop(1) + upBps),
        )
    }
}

class OzviaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        Shield.init(this)
    }
}

fun formatBytes(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", b / 1024.0)
    b < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
    else -> String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0)
}

fun formatSpeed(bps: Long): String = when {
    bps < 1024 -> "$bps B/s"
    bps < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB/s", bps / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB/s", bps / 1048576.0)
}

/** Strict Private DNS (hostname set) bypasses Ozvia's resolver. Automatic / opportunistic does not. */
fun strictPrivateDns(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val props = cm.activeNetwork?.let { cm.getLinkProperties(it) } ?: return false
    return props.isPrivateDnsActive && !props.privateDnsServerName.isNullOrBlank()
}

fun formatDuration(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.US, "%02d:%02d", m, s)
}
