package dev.ozvia.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dev.ozvia.app.engine.DesyncConfig
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.SplitPosition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** The method the user settled on for one ISP. */
data class IspSetup(val presetId: String, val desync: DesyncConfig, val blockQuic: Boolean)

/**
 * Filters differ between internet providers, so Ozvia keeps one method per ISP and swaps it when the network changes.
 * The mobile carrier's name comes from the SIM. Nothing is looked up online to find the Wi-Fi's ISP: the user picks it.
 */
object Isp {
    enum class Link { WIFI, MOBILE }

    /** Offered in the picker. Any other name can be typed in. No claim is made about what works on each. */
    val names = listOf("Türk Telekom", "Turkcell Superonline", "Vodafone", "TurkNet", "Türksat Kablonet", "Millenicom")

    private var context: Context? = null
    private val _link = MutableStateFlow<Link?>(null)
    val link: StateFlow<Link?> = _link
    private val _carrier = MutableStateFlow("")
    val carrier: StateFlow<String> = _carrier

    fun init(ctx: Context) {
        if (context != null) return
        context = ctx.applicationContext
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val mobile = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    onNetwork(if (mobile) Link.MOBILE else Link.WIFI, carrierName())
                }

                override fun onLost(network: Network) { _link.value = null }
            })
        }
    }

    private fun carrierName(): String = runCatching {
        val tm = context!!.getSystemService(TelephonyManager::class.java)
        val sub = SubscriptionManager.getDefaultDataSubscriptionId()
        (if (sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) tm.createForSubscriptionId(sub) else tm).networkOperatorName.orEmpty().trim()
    }.getOrDefault("")

    internal fun onNetwork(link: Link?, carrier: String) {
        val before = key(Shield.settings.value)
        _carrier.value = carrier
        _link.value = link
        val now = key(Shield.settings.value)
        if (now != null && now != before) apply(now)
    }

    /** Which saved setup belongs to the network in use, or null when the ISP isn't known. */
    fun key(s: Settings): String? = when (_link.value) {
        Link.WIFI -> s.wifiIsp.ifEmpty { null }?.let { "wifi:$it" }
        Link.MOBILE -> _carrier.value.ifEmpty { null }?.let { "mobile:$it" }
        null -> null
    }

    fun chooseWifi(name: String) {
        Shield.settings.update { it.copy(wifiIsp = name.trim().take(40)) }
        if (_link.value == Link.WIFI) key(Shield.settings.value)?.let(::apply)
    }

    private fun apply(key: String) {
        val s = Shield.settings.value
        val setup = s.ispSetups[key]
        if (!s.ispAuto || setup == null || setup == s.setup()) return
        Shield.settings.update { it.copy(presetId = setup.presetId, desync = setup.desync, blockQuic = setup.blockQuic) }
        Shield.log(0, "${key.substringAfter(':')}: switched to ${setup.desync.method.label}")
    }

    /** Called after the user changes the method, so the choice sticks to the ISP in use. */
    fun remember(s: Settings): Settings {
        val key = key(s) ?: return s
        if (s.ispSetups[key] == s.setup()) return s
        return s.copy(ispSetups = (s.ispSetups - key).entries.toList().takeLast(MAX - 1).associate { it.toPair() } + (key to s.setup()))
    }

    private fun Settings.setup() = IspSetup(presetId, desync, blockQuic)

    fun toJson(setups: Map<String, IspSetup>) = JSONObject().apply {
        setups.forEach { (key, s) ->
            val d = s.desync
            put(key, JSONObject().put("preset", s.presetId).put("quic", s.blockQuic).put("method", d.method.name).put("position", d.position.name)
                .put("offset", d.fixedOffset).put("size", d.chunkSize).put("count", d.chunkCount).put("ttl", d.disorderTtl)
                .put("allPorts", d.allPorts).put("hostSplit", d.httpHostSplit).put("mixCase", d.httpMixCase).put("noSpace", d.httpRemoveSpace))
        }
    }

    /** Entries that can't be read are skipped. */
    fun fromJson(j: JSONObject): Map<String, IspSetup> = j.keys().asSequence().take(MAX).mapNotNull { key ->
        val o = j.optJSONObject(key) ?: return@mapNotNull null
        val method = DesyncMethod.entries.firstOrNull { it.name == o.optString("method") } ?: return@mapNotNull null
        val d = DesyncConfig()
        key.take(60) to IspSetup(
            o.optString("preset", "custom"),
            DesyncConfig(
                method, SplitPosition.entries.firstOrNull { it.name == o.optString("position") } ?: d.position,
                o.optInt("offset", d.fixedOffset).coerceIn(1, 1000), o.optInt("size", d.chunkSize).coerceIn(1, 1000),
                o.optInt("count", d.chunkCount).coerceIn(1, 200), o.optInt("ttl", d.disorderTtl).coerceIn(1, 8),
                o.optBoolean("allPorts", d.allPorts), o.optBoolean("hostSplit", d.httpHostSplit), o.optBoolean("mixCase", d.httpMixCase), o.optBoolean("noSpace", d.httpRemoveSpace),
            ),
            o.optBoolean("quic", true),
        )
    }.toMap()

    private const val MAX = 20
}
