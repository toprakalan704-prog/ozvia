package dev.ozvia.app.vpn

import android.content.Context
import android.net.VpnService
import android.system.OsConstants
import com.wireguard.android.backend.GoBackend
import com.wireguard.config.Config
import dev.ozvia.app.data.AppMode
import dev.ozvia.app.data.Settings
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Runs the official WireGuard engine inside Ozvia's own VpnService.
 *
 * The library's public API only works with a second VpnService of its own. Android allows one VPN per app, and two services
 * would mean two notifications and an always-on setting that picks one at random. So Ozvia opens the tunnel itself and
 * calls the library's native functions, which are private. WireGuardTest fails if an update ever changes them.
 */
internal object WireGuard {
    data class Traffic(val received: Long, val sent: Long, val handshake: Long)

    internal val turnOn: Method by lazy { native("wgTurnOn", String::class.java, Int::class.javaPrimitiveType!!, String::class.java) }
    internal val turnOff: Method by lazy { native("wgTurnOff", Int::class.javaPrimitiveType!!) }
    internal val getConfig: Method by lazy { native("wgGetConfig", Int::class.javaPrimitiveType!!) }
    internal val socketV4: Method by lazy { native("wgGetSocketV4", Int::class.javaPrimitiveType!!) }
    internal val socketV6: Method by lazy { native("wgGetSocketV6", Int::class.javaPrimitiveType!!) }

    private fun native(name: String, vararg types: Class<*>) = GoBackend::class.java.getDeclaredMethod(name, *types).apply { isAccessible = true }
    private fun Method.call(vararg args: Any?): Any? = try { invoke(null, *args) } catch (e: InvocationTargetException) { throw e.targetException }

    /** Looks the servers up now, while DNS still works outside the tunnel. Blocks. Returns a host that wasn't found, or null. */
    fun unresolved(config: Config): String? =
        config.peers.firstNotNullOfOrNull { p -> p.endpoint.orElse(null)?.takeIf { it.resolved.isEmpty }?.host }

    /** Opens the tunnel and returns the engine's handle. */
    fun start(service: VpnService, builder: VpnService.Builder, config: Config, settings: Settings): Int {
        GoBackend(service as Context) // loads the native library
        configure(builder, config, settings, service.packageName)
        val tun = builder.establish() ?: throw IOException("Android did not allow the VPN. Open Ozvia and connect again.")
        val handle = tun.use { turnOn.call("ozvia", it.detachFd(), config.toWgUserspaceString()) as Int }
        if (handle < 0) throw IOException("WireGuard could not start (error $handle).")
        // WireGuard's own packets must travel outside the tunnel, or it would loop.
        service.protect(socketV4.call(handle) as Int)
        service.protect(socketV6.call(handle) as Int)
        return handle
    }

    fun stop(handle: Int) { turnOff.call(handle) }

    fun traffic(handle: Int): Traffic = parseTraffic(getConfig.call(handle) as String?)

    internal fun parseTraffic(text: String?): Traffic {
        var rx = 0L; var tx = 0L; var shake = 0L
        text?.lineSequence()?.forEach { line ->
            val value = line.substringAfter('=', "").toLongOrNull() ?: return@forEach
            when (line.substringBefore('=')) {
                "rx_bytes" -> rx += value
                "tx_bytes" -> tx += value
                "last_handshake_time_sec" -> shake = maxOf(shake, value * 1000)
            }
        }
        return Traffic(rx, tx, shake)
    }

    internal fun configure(b: VpnService.Builder, config: Config, s: Settings, own: String) {
        val i = config.`interface`
        b.setSession("Ozvia VPN").setMtu(i.mtu.orElse(1280)).setBlocking(true).setMetered(false).setUnderlyingNetworks(null)
        i.addresses.forEach { b.addAddress(it.address, it.mask) }
        i.dnsServers.forEach { b.addDnsServer(it.hostAddress!!) }
        i.dnsSearchDomains.forEach { b.addSearchDomain(it) }
        val routes = config.peers.flatMap { it.allowedIps }
        routes.forEach { b.addRoute(it.address, it.mask) }
        // A tunnel for only some addresses leaves other traffic alone. A full tunnel blocks what it can't carry, so nothing leaks.
        if (routes.none { it.mask == 0 }) { b.allowFamily(OsConstants.AF_INET); b.allowFamily(OsConstants.AF_INET6) }
        val (only, skip) = apps(config, s, own)
        only.forEach { runCatching { b.addAllowedApplication(it) } }
        skip.forEach { runCatching { b.addDisallowedApplication(it) } }
    }

    /** Apps to include or to skip. Android accepts one of the two lists, never both. The file's own list wins. */
    internal fun apps(config: Config, s: Settings, own: String): Pair<Set<String>, Set<String>> {
        val i = config.`interface`
        val picked = s.apps - own
        return when {
            i.includedApplications.isNotEmpty() -> i.includedApplications to emptySet()
            s.appMode == AppMode.ONLY && picked.isNotEmpty() -> (picked - i.excludedApplications) to emptySet()
            else -> emptySet<String>() to (i.excludedApplications + if (s.appMode == AppMode.BYPASS) picked else emptySet())
        }
    }
}
