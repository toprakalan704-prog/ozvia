package dev.ozvia.app.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import android.system.Os
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.ozvia.app.MainActivity
import dev.ozvia.app.R
import dev.ozvia.app.data.AppMode
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.VpnConfig
import dev.ozvia.app.data.formatSpeed
import dev.ozvia.app.engine.DefaultBlocklist
import dev.ozvia.app.engine.DnsService
import dev.ozvia.app.engine.DnsTcpSocket
import dev.ozvia.app.engine.DnsWire
import dev.ozvia.app.engine.DomainSet
import dev.ozvia.app.engine.IpPacket
import dev.ozvia.app.engine.PROTO_TCP
import dev.ozvia.app.engine.PROTO_UDP
import dev.ozvia.app.engine.PacketBuilder
import dev.ozvia.app.engine.RelayPolicy
import dev.ozvia.app.engine.SocketHooks
import dev.ozvia.app.engine.TCP_ACK
import dev.ozvia.app.engine.TCP_RST
import dev.ozvia.app.engine.TcpRelay
import dev.ozvia.app.engine.TcpSegment
import dev.ozvia.app.engine.TunSink
import dev.ozvia.app.engine.UdpDatagram
import dev.ozvia.app.engine.UdpRelay
import dev.ozvia.app.engine.Upstreams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.LinkedBlockingQueue

class OzviaVpnService : VpnService() {

    companion object {
        const val ACTION_START = "dev.ozvia.app.START"
        const val ACTION_STOP = "dev.ozvia.app.STOP"
        private const val CHANNEL = "shield_status"
        private const val NOTIFICATION_ID = 7
        const val MTU = 1500
        const val TUN4 = "10.111.222.1"
        const val DNS4 = "10.111.222.2"
        const val TUN6 = "fd6e:7368::1"
        private val dns4Bytes = InetAddress.getByName(DNS4).address

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, OzviaVpnService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, OzviaVpnService::class.java).setAction(ACTION_STOP))
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var scope: CoroutineScope? = null
    @Volatile private var running = false
    @Volatile private var tunFd: ParcelFileDescriptor? = null
    @Volatile private var tunOut: FileOutputStream? = null
    private val tunLock = Any()
    private var generation = 0
    private var tcp: TcpRelay? = null
    private var udp: UdpRelay? = null
    private val dns = DnsService(Shield.stats, Shield.events)
    private var dnsPool: ExecutorService? = null
    private var appliedSignature: Any? = null
    private var appliedResolver: Any? = null
    private var appliedFilters: Any? = null
    @Volatile private var policy = RelayPolicy()
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetwork: Network? = null
    private var tick = 0
    @Volatile private var badPackets = 0
    /** WireGuard's handle while VPN mode runs, else -1. Main thread only. */
    private var wireGuard = -1

    private val hooks = object : SocketHooks {
        override fun newTcp(): Socket {
            val s = Socket()
            s.tcpNoDelay = true // forces the native socket to exist before protect()
            if (!protect(s)) { s.close(); throw IOException("Could not protect socket") }
            return s
        }

        override fun newUdp(): DatagramSocket {
            val s = DatagramSocket()
            if (!protect(s)) { s.close(); throw IOException("Could not protect socket") }
            return s
        }

        override fun setTtl(socket: Socket, ttl: Int): Boolean = try {
            ParcelFileDescriptor.fromSocket(socket).use { pfd ->
                if (socket.inetAddress is Inet6Address) Os.setsockoptInt(pfd.fileDescriptor, OsConstants.IPPROTO_IPV6, OsConstants.IPV6_UNICAST_HOPS, ttl)
                else Os.setsockoptInt(pfd.fileDescriptor, OsConstants.IPPROTO_IP, OsConstants.IP_TTL, ttl)
            }
            true
        } catch (_: Exception) { false }
    }

    private val sink = object : TunSink {
        override fun write(packet: ByteArray) {
            val out = tunOut ?: return
            synchronized(tunLock) {
                try { out.write(packet) } catch (_: IOException) { }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Shield.init(this)
        // Not sticky: if something goes wrong, Android must not keep restarting a broken tunnel.
        // Always-on VPN is restarted by the system itself through the "android.net.VpnService" action.
        try {
            if (intent?.action == ACTION_STOP) stopTunnel(null)
            else if (intent == null) stopTunnel(null) // stale restart without the user asking
            else startTunnel()
        } catch (t: Throwable) {
            runCatching { fail("Could not start: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}") }
        }
        return START_NOT_STICKY
    }

    private fun startTunnel() {
        // Must enter the foreground quickly after startForegroundService().
        try { enterForeground() } catch (t: Throwable) {
            fail("Android blocked the background service (${t.javaClass.simpleName}). Open Ozvia and tap connect.")
            return
        }
        if (running) return
        running = true
        Shield.resetSession()
        Shield.setState(Status.CONNECTING)
        val settings = Shield.settings.value
        if (settings.appMode == AppMode.ONLY && settings.apps.isEmpty()) {
            fail("Pick at least one app on the Apps tab first.")
            return
        }
        if (settings.vpn) { startVpn(settings); return }
        try {
            applySettings(settings, initial = true)
            dnsPool = ThreadPoolExecutor(2, 16, 30, TimeUnit.SECONDS, LinkedBlockingQueue(512), ThreadPoolExecutor.DiscardOldestPolicy())
            tcp = TcpRelay(
                sink, hooks, Shield.stats, { policy }, Shield.events,
                // Like UDP, all DNS over TCP goes through our filters and encrypted upstream.
                localSocket = { if (it.dstPort == 53) DnsTcpSocket(dns::resolve) else null },
            )
            udp = UdpRelay(sink, hooks, Shield.stats, { policy }, Shield.events, MTU)
            establish(settings) ?: run {
                fail("Android did not allow the VPN. Open Ozvia and connect again.")
                return
            }
        } catch (e: Throwable) {
            fail("Could not start: ${e.message ?: e.javaClass.simpleName}")
            return
        }
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = sc
        sc.launch { Shield.settings.state.collect { if (running) runCatching { applySettings(it, initial = false) } } }
        registerNetworkCallback()
        Shield.setState(Status.ON)
        Shield.log(0, "Shield on · ${settings.desync.method.label} · ${dnsLabel(settings)}")
        mainHandler.post(sampler)
        refreshTile()
    }

    /** VPN mode: all the work is done by WireGuard, so the reshaping engine and its DNS stay off. */
    private fun startVpn(settings: Settings) {
        val info = VpnConfig.info.value
        val config = VpnConfig.load()
        if (config == null || info == null) { fail("Add your WireGuard file on the VPN tab first."); return }
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = sc
        sc.launch {
            try {
                var missing: String? = null
                for (attempt in 1..10) {
                    missing = withContext(Dispatchers.IO) { WireGuard.unresolved(config) }
                    if (missing == null) break
                    delay(1000)
                }
                if (missing != null) throw IOException("Could not find the server $missing. Check your connection.")
                val builder = Builder().setConfigureIntent(PendingIntent.getActivity(this@OzviaVpnService, 0, Intent(this@OzviaVpnService, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                wireGuard = WireGuard.start(this@OzviaVpnService, builder, config, settings)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                fail(t.message ?: "Could not start the VPN (${t.javaClass.simpleName}).")
                return@launch
            }
            appliedSignature = settings.tunnelSignature()
            Shield.setState(Status.ON)
            Shield.log(0, "VPN on · ${info.name}")
            mainHandler.post(sampler)
            refreshTile()
            launch { Shield.settings.state.collect { if (it.tunnelSignature() != appliedSignature) restart() } }
            launch { VpnConfig.info.collect { if (it != null && it != info) restart() } }
        }
    }

    /** Used when switching between Bypass and VPN, or when the VPN's own setup changes. */
    private fun restart() = mainHandler.post {
        if (!running) return@post
        teardown()
        startTunnel()
    }

    private fun dnsLabel(s: Settings) = if (s.resolver.providerId == "custom") "Custom DNS" else
        dev.ozvia.app.engine.DnsProvider.byId(s.resolver.providerId).name + " " + when (s.resolver.protocol) { dev.ozvia.app.engine.DnsProtocol.DOH -> "DoH"; dev.ozvia.app.engine.DnsProtocol.DOT -> "DoT"; else -> "plain DNS" }

    /** Builds (or rebuilds) the TUN interface. Existing connections survive a rebuild. */
    private fun establish(s: Settings): ParcelFileDescriptor? {
        val b = Builder()
            .setSession("Ozvia")
            .setMtu(MTU)
            .addAddress(TUN4, 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(DNS4)
            .setConfigureIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        try {
            b.addAddress(TUN6, 126)
            b.addRoute("::", 0)
        } catch (_: Exception) { }
        b.setMetered(false)
        val own = packageName
        when (s.appMode) {
            AppMode.BYPASS -> {
                b.addDisallowedApplication(own)
                s.apps.filter { it != own }.forEach { runCatching { b.addDisallowedApplication(it) } }
            }
            AppMode.ONLY -> {
                val chosen = s.apps.filter { it != own }
                if (chosen.isEmpty()) b.addDisallowedApplication(own)
                else chosen.forEach { runCatching { b.addAllowedApplication(it) } }
            }
        }
        val fd = b.establish() ?: return null
        val old: ParcelFileDescriptor?
        val gen: Int
        synchronized(tunLock) {
            old = tunFd
            tunFd = fd
            tunOut = FileOutputStream(fd.fileDescriptor)
            gen = ++generation
        }
        appliedSignature = s.tunnelSignature()
        dev.ozvia.app.engine.guardedThread("ns-tun", Shield.events) { readLoop(fd, gen) }.priority = Thread.MAX_PRIORITY
        runCatching { old?.close() }
        return fd
    }

    private fun readLoop(fd: ParcelFileDescriptor, gen: Int) {
        val input = FileInputStream(fd.fileDescriptor)
        val buf = ByteArray(32767)
        try {
            while (running && gen == generation) {
                val n = input.read(buf)
                if (n <= 0) { if (n < 0) break else continue }
                // One malformed packet must never stop the tunnel.
                try { dispatch(buf, n) } catch (e: Exception) { badPackets++ }
            }
        } catch (_: IOException) {
            // TUN closed (shield turned off or interface rebuilt).
        }
    }

    private fun dispatch(buf: ByteArray, n: Int) {
        val ip = IpPacket.parse(buf, n) ?: return
        when (ip.protocol) {
            PROTO_TCP -> {
                val seg = TcpSegment.parse(ip) ?: return
                if (ip.dst.contentEquals(dns4Bytes) && seg.dstPort != 53) {
                    // Only DNS lives on the virtual resolver. DoT is refused so the system uses plain DNS to us.
                    sink.write(PacketBuilder.tcp(ip.dst, ip.src, seg.dstPort, seg.srcPort, 0, dev.ozvia.app.engine.Seq.add(seg.seq, (seg.dataLength + 1).toLong()), TCP_RST or TCP_ACK, 0))
                    return
                }
                tcp?.handle(seg)
            }
            PROTO_UDP -> {
                val dg = UdpDatagram.parse(ip) ?: return
                if (dg.dstPort == 53) {
                    val query = dg.payload()
                    val src = ip.src; val dst = ip.dst; val port = dg.srcPort
                    dnsPool?.execute {
                        try {
                            val resp = dns.resolve(query) ?: return@execute
                            for (p in PacketBuilder.udp(dst, src, 53, port, DnsWire.fitUdp(query, resp), MTU)) sink.write(p)
                        } catch (_: Throwable) {
                            // A thrown error here would end the worker and, on Android, the app.
                        }
                    }
                    return
                }
                udp?.handle(dg)
            }
        }
    }

    private fun applySettings(s: Settings, initial: Boolean) {
        policy = RelayPolicy(s.desync, s.blockQuic, s.logConnections)
        dns.preferIpv4 = s.preferIpv4
        dns.logQueries = s.logConnections
        val resolverKey = s.resolver
        if (resolverKey != appliedResolver) {
            val prev = dns.upstream
            dns.upstream = try { Upstreams.build(s.resolver, hooks) } catch (e: Exception) {
                Shield.log(2, "DNS settings invalid, using Cloudflare: ${e.message}")
                Upstreams.build(dev.ozvia.app.engine.ResolverConfig(), hooks)
            }
            prev?.reset()
            dns.cache.clear()
            appliedResolver = resolverKey
            if (!initial) Shield.log(0, "DNS switched to ${dns.upstream?.label}")
        }
        val filterKey = listOf(s.adBlock, s.customBlock, s.allowList)
        if (filterKey != appliedFilters) {
            val set = DomainSet()
            if (s.adBlock) DefaultBlocklist.domains.forEach { set.add(it) }
            s.customBlock.lineSequence().forEach { set.add(it) }
            dns.blocklist = set
            dns.allowlist = DomainSet(s.allowList.lines())
            dns.cache.clear()
            appliedFilters = filterKey
            if (!initial) Shield.log(0, "Filters updated · ${set.size} domains")
        }
        if (!initial && running && s.vpn) { restart(); return }
        if (!initial && running && s.tunnelSignature() != appliedSignature) {
            mainHandler.post {
                if (!running) return@post
                val ok = try { establish(Shield.settings.value) != null } catch (t: Throwable) { false }
                if (ok) Shield.log(0, "App rules applied") else Shield.log(2, "Could not apply app rules")
            }
        }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (lastNetwork != null && lastNetwork != network) {
                    dns.onNetworkChanged()
                    Shield.log(0, "Network changed, DNS connections refreshed")
                }
                lastNetwork = network
                runCatching { setUnderlyingNetworks(arrayOf(network)) }
            }

            override fun onLost(network: Network) {
                if (network == lastNetwork) runCatching { setUnderlyingNetworks(null) }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb); netCallback = cb }
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                if (wireGuard >= 0) WireGuard.traffic(wireGuard).let {
                    Shield.stats.bytesDown.set(it.received); Shield.stats.bytesUp.set(it.sent)
                    if (Shield.handshake.value == 0L && it.handshake > 0) Shield.log(0, "VPN server answered")
                    Shield.handshake.value = it.handshake
                }
                Shield.sample()
                if (++tick % 2 == 0 && Shield.settings.value.notificationSpeed) {
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
                }
            } catch (_: Throwable) { }
            mainHandler.postDelayed(this, 1000)
        }
    }

    private fun fail(message: String) {
        Shield.log(2, message)
        teardown()
        Shield.setState(Status.ERROR, message)
        refreshTile()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopTunnel(reason: String?) {
        if (!running) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            if (Shield.state.value.status != Status.ERROR) Shield.setState(Status.OFF)
            return
        }
        Shield.setState(Status.STOPPING)
        teardown()
        Shield.log(if (reason == null) 0 else 1, reason ?: "Shield off")
        Shield.setState(Status.OFF, reason)
        refreshTile()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun teardown() {
        running = false
        mainHandler.removeCallbacks(sampler)
        scope?.cancel(); scope = null
        if (wireGuard >= 0) { runCatching { WireGuard.stop(wireGuard) }; wireGuard = -1 }
        netCallback?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        netCallback = null; lastNetwork = null
        tcp?.shutdown(); tcp = null
        udp?.shutdown(); udp = null
        dnsPool?.shutdownNow(); dnsPool = null
        dns.upstream?.reset()
        synchronized(tunLock) {
            runCatching { tunOut?.close() }
            runCatching { tunFd?.close() }
            tunOut = null; tunFd = null
            generation++
        }
        appliedResolver = null; appliedFilters = null; appliedSignature = null
    }

    override fun onRevoke() {
        stopTunnel("VPN permission was taken by another app or removed")
    }

    override fun onDestroy() {
        if (running) stopTunnel(null)
        super.onDestroy()
    }

    private fun enterForeground() {
        ensureChannel()
        val n = buildNotification()
        startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Shield status", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while Ozvia is on, with live speed and a Stop button"
            setShowBadge(false)
        })
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, OzviaVpnService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val live = Shield.live.value
        val s = Shield.settings.value
        val status = Shield.state.value.status
        val title = if (status != Status.ON) "Starting…" else if (s.vpn) "Ozvia VPN is on" else "Ozvia is on"
        val text = if (status == Status.ON && s.notificationSpeed) "↓ ${formatSpeed(live.downBps)}   ↑ ${formatSpeed(live.upBps)}"
        else if (s.vpn) VpnConfig.info.value?.name ?: "Your own server"
        else "${s.desync.method.short} · ${dnsLabel(s)}"
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ozvia)
            .setContentTitle(title)
            .setContentText(text)
            .setColor(0xFF2FD08C.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun refreshTile() {
        runCatching { TileService.requestListeningState(this, ComponentName(this, OzviaTileService::class.java)) }
    }

}
