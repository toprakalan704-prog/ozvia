package dev.ozvia.app.data

import android.content.Context
import android.content.SharedPreferences
import dev.ozvia.app.engine.DesyncConfig
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.ResolverConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, DARK, LIGHT }
enum class AppMode(val label: String) { BYPASS("Bypass selected apps"), ONLY("Only selected apps") }

data class Preset(val id: String, val name: String, val blurb: String, val desync: DesyncConfig)

val presets = listOf(
    Preset("balanced", "Balanced", "Works on most networks.", DesyncConfig(DesyncMethod.TLS_RECORD_SPLIT)),
    Preset("light", "Light", "Fastest. For mild filtering.", DesyncConfig(DesyncMethod.SPLIT)),
    Preset("strong", "Strong", "For stubborn filters.", DesyncConfig(DesyncMethod.DISORDER, httpMixCase = true)),
    Preset("chunks", "Chunked", "Tiny packets. Last resort.", DesyncConfig(DesyncMethod.CHUNKS, chunkSize = 2, chunkCount = 24)),
    Preset("dns", "DNS only", "Private DNS and ad blocking.", DesyncConfig(DesyncMethod.NONE)),
)

data class Settings(
    val presetId: String = "balanced",
    val desync: DesyncConfig = DesyncConfig(),
    val resolver: ResolverConfig = ResolverConfig(),
    val blockQuic: Boolean = true,
    val preferIpv4: Boolean = false,
    val adBlock: Boolean = false,
    val customBlock: String = "",
    val allowList: String = "",
    val appMode: AppMode = AppMode.BYPASS,
    val apps: Set<String> = emptySet(),
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val startOnBoot: Boolean = false,
    val logConnections: Boolean = false,
    val notificationSpeed: Boolean = true,
    val probeSites: String = "youtube.com\ndiscord.com\nwikipedia.org\ntwitter.com",
    val onboarded: Boolean = false,
) {
    /** Settings that need the VPN interface rebuilt (not just read on the next connection). */
    fun tunnelSignature() = listOf(appMode, apps.sorted())
}

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("ozvia", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state
    val value get() = _state.value

    fun update(transform: (Settings) -> Settings) {
        synchronized(this) {
            val next = transform(_state.value)
            if (next == _state.value) return
            save(next)
            _state.value = next
        }
    }

    fun reset() = update { Settings(onboarded = true) }

    private inline fun <reified E : Enum<E>> SharedPreferences.enum(key: String, def: E): E =
        getString(key, null)?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: def

    private fun load(): Settings {
        val p = prefs
        val d = Settings()
        val dd = d.desync
        return Settings(
            presetId = p.getString("preset", d.presetId)!!,
            desync = DesyncConfig(
                method = p.enum("method", dd.method),
                position = p.enum("position", dd.position),
                fixedOffset = p.getInt("fixedOffset", dd.fixedOffset),
                chunkSize = p.getInt("chunkSize", dd.chunkSize),
                chunkCount = p.getInt("chunkCount", dd.chunkCount),
                disorderTtl = p.getInt("disorderTtl", dd.disorderTtl),
                allPorts = p.getBoolean("allPorts", dd.allPorts),
                httpHostSplit = p.getBoolean("httpHostSplit", dd.httpHostSplit),
                httpMixCase = p.getBoolean("httpMixCase", dd.httpMixCase),
                httpRemoveSpace = p.getBoolean("httpRemoveSpace", dd.httpRemoveSpace),
            ),
            resolver = ResolverConfig(
                providerId = p.getString("dnsProvider", d.resolver.providerId)!!,
                protocol = p.enum("dnsProtocol", d.resolver.protocol),
                customDoh = p.getString("customDoh", "")!!,
                customDot = p.getString("customDot", "")!!,
                customPlain = p.getString("customPlain", "")!!,
            ),
            blockQuic = p.getBoolean("blockQuic", d.blockQuic),
            preferIpv4 = p.getBoolean("preferIpv4", d.preferIpv4),
            adBlock = p.getBoolean("adBlock", d.adBlock),
            customBlock = p.getString("customBlock", "")!!,
            allowList = p.getString("allowList", "")!!,
            appMode = p.enum("appMode", d.appMode),
            apps = p.getStringSet("apps", emptySet())!!.toSet(),
            theme = p.enum("theme", d.theme),
            startOnBoot = p.getBoolean("startOnBoot", d.startOnBoot),
            logConnections = p.getBoolean("logConnections", d.logConnections),
            notificationSpeed = p.getBoolean("notificationSpeed", d.notificationSpeed),
            probeSites = p.getString("probeSites", d.probeSites)!!,
            onboarded = p.getBoolean("onboarded", d.onboarded),
        )
    }

    private fun save(s: Settings) {
        prefs.edit()
            .putString("preset", s.presetId)
            .putString("method", s.desync.method.name)
            .putString("position", s.desync.position.name)
            .putInt("fixedOffset", s.desync.fixedOffset)
            .putInt("chunkSize", s.desync.chunkSize)
            .putInt("chunkCount", s.desync.chunkCount)
            .putInt("disorderTtl", s.desync.disorderTtl)
            .putBoolean("allPorts", s.desync.allPorts)
            .putBoolean("httpHostSplit", s.desync.httpHostSplit)
            .putBoolean("httpMixCase", s.desync.httpMixCase)
            .putBoolean("httpRemoveSpace", s.desync.httpRemoveSpace)
            .putString("dnsProvider", s.resolver.providerId)
            .putString("dnsProtocol", s.resolver.protocol.name)
            .putString("customDoh", s.resolver.customDoh)
            .putString("customDot", s.resolver.customDot)
            .putString("customPlain", s.resolver.customPlain)
            .putBoolean("blockQuic", s.blockQuic)
            .putBoolean("preferIpv4", s.preferIpv4)
            .putBoolean("adBlock", s.adBlock)
            .putString("customBlock", s.customBlock)
            .putString("allowList", s.allowList)
            .putString("appMode", s.appMode.name)
            .putStringSet("apps", s.apps)
            .putString("theme", s.theme.name)
            .putBoolean("startOnBoot", s.startOnBoot)
            .putBoolean("logConnections", s.logConnections)
            .putBoolean("notificationSpeed", s.notificationSpeed)
            .putString("probeSites", s.probeSites)
            .putBoolean("onboarded", s.onboarded)
            .apply()
    }
}

