package dev.ozvia.app.ui

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.presets
import dev.ozvia.app.engine.DefaultBlocklist
import dev.ozvia.app.engine.DesyncConfig
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.DnsAnswers
import dev.ozvia.app.engine.DnsProtocol
import dev.ozvia.app.engine.DnsProvider
import dev.ozvia.app.engine.DomainSet
import dev.ozvia.app.engine.SocketHooks
import dev.ozvia.app.engine.SplitPosition
import dev.ozvia.app.engine.Finder
import dev.ozvia.app.engine.MethodScore
import dev.ozvia.app.engine.StrategyProbe
import dev.ozvia.app.engine.Upstreams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Socket

private fun update(f: (Settings) -> Settings) = Shield.settings.update(f)

/** Same, for the method: the choice also sticks to the ISP in use. */
private fun updateMethod(f: (Settings) -> Settings) = Shield.settings.update { Isp.remember(f(it)) }

@Composable
fun ShieldScreen(initialTab: Int = 0) {
    val c = Ns.c
    val s by Shield.settings.state.collectAsState()
    var tab by remember { mutableStateOf(initialTab) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(14.dp))
            Text("Bypass", style = MaterialTheme.typography.headlineMedium, color = c.text)
            if (s.vpn) Text("Not in use: Home is set to VPN.", style = MaterialTheme.typography.bodyMedium, color = c.warn)
            Spacer(Modifier.height(14.dp))
            Segmented(listOf("Bypass", "DNS", "Blocking"), tab, { tab = it })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            when (tab) {
                0 -> StrategyTab(s)
                1 -> DnsTab(s)
                else -> FiltersTab(s)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StrategyTab(s: Settings) {
    val c = Ns.c
    IspCard(s)
    SectionLabel("Presets")
    // Bleed the carousel to the screen edges so cards scroll off-screen instead of being cut at the page margin.
    Row(
        Modifier
            .layout { m, cons ->
                val extra = 36.dp.roundToPx()
                val p = m.measure(cons.copy(minWidth = 0, maxWidth = cons.maxWidth + extra))
                layout(cons.maxWidth, p.height) { p.place(-extra / 2, 0) }
            }
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        presets.forEach { p ->
            val sel = s.presetId == p.id
            NsCard(Modifier.width(150.dp), highlight = sel, onClick = { updateMethod { it.copy(presetId = p.id, desync = p.desync) } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                    if (sel) Icon(NsIcons.Check, null, tint = c.accent, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(4.dp))
                val lines = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f) 3 else 2
                Text(p.blurb, style = MaterialTheme.typography.bodySmall, color = c.muted, minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    StrategyFinder(s)

    SectionLabel("Network")
    NsCard(Modifier.fillMaxWidth()) {
        ToggleRow("Use standard web connections", "Blocks QUIC so filter bypass can work reliably", s.blockQuic, NsIcons.Bolt) { v -> updateMethod { it.copy(blockQuic = v) } }
        ToggleRow("Prefer IPv4", "Helps on networks with broken IPv6", s.preferIpv4, NsIcons.Globe) { v -> update { it.copy(preferIpv4 = v) } }
    }

    var advanced by rememberSaveable { mutableStateOf(s.presetId == "custom") }
    Spacer(Modifier.height(14.dp))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { advanced = !advanced }.padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Technical details", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Low-level packet splitting and HTTP header tweaks", style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        Text(if (advanced) "Hide" else s.desync.method.short, style = MaterialTheme.typography.labelLarge, color = c.accent)
        Spacer(Modifier.width(6.dp))
        Icon(NsIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(16.dp).rotate(if (advanced) 90f else 0f))
    }
    AnimatedVisibility(advanced) { Column { AdvancedMethod(s) } }
}

@Composable
private fun AdvancedMethod(s: Settings) {
    val c = Ns.c
    SectionLabel("Low-level method")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DesyncMethod.entries.forEach { m ->
            ChoiceCard(
                title = "${m.plainLabel} (${m.label})",
                subtitle = m.plainSummary,
                selected = s.desync.method == m,
                badge = if (m == DesyncMethod.TLS_RECORD_SPLIT) "BEST" else null,
            ) {
                updateMethod { it.copy(presetId = "custom", desync = it.desync.copy(method = m)) }
            }
        }
    }

    SectionLabel("Fine tuning")
    NsCard(Modifier.fillMaxWidth()) {
        val d = s.desync
        fun set(f: (DesyncConfig) -> DesyncConfig) = updateMethod { it.copy(presetId = "custom", desync = f(it.desync)) }
        Text("Cut point", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("Middle", "Start", "Fixed"), d.position.ordinal, { i -> set { it.copy(position = SplitPosition.entries[i]) } })
        AnimatedVisibility(d.position == SplitPosition.FIXED) {
            LabeledSlider("Offset", "${d.fixedOffset} bytes", d.fixedOffset.toFloat(), 1f..64f) { v -> set { it.copy(fixedOffset = v.toInt()) } }
        }
        AnimatedVisibility(d.method == DesyncMethod.CHUNKS) {
            Column {
                LabeledSlider("Chunk size", "${d.chunkSize} bytes", d.chunkSize.toFloat(), 1f..64f) { v -> set { it.copy(chunkSize = v.toInt()) } }
                LabeledSlider("Chunks", "${d.chunkCount}", d.chunkCount.toFloat(), 2f..64f) { v -> set { it.copy(chunkCount = v.toInt()) } }
            }
        }
        AnimatedVisibility(d.method == DesyncMethod.DISORDER) {
            LabeledSlider("Fake packet TTL", "${d.disorderTtl}", d.disorderTtl.toFloat(), 1f..8f) { v -> set { it.copy(disorderTtl = v.toInt()) } }
        }
        Spacer(Modifier.height(6.dp))
        ToggleRow("All ports", "Not just 443", d.allPorts) { v -> set { it.copy(allPorts = v) } }
        ToggleRow("Split HTTP Host", "For plain HTTP sites", d.httpHostSplit) { v -> set { it.copy(httpHostSplit = v) } }
        ToggleRow("Mix Host case", "Sends \"hoSt:\"", d.httpMixCase) { v -> set { it.copy(httpMixCase = v) } }
        ToggleRow("Drop Host space", "Sends \"Host:site\"", d.httpRemoveSpace) { v -> set { it.copy(httpRemoveSpace = v) } }
    }
}

@Composable
private fun LabeledSlider(label: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val c = Ns.c
    Column(Modifier.padding(top = 10.dp)) {
        Row { Text(label, style = MaterialTheme.typography.bodyMedium, color = c.text); Spacer(Modifier.weight(1f)); Text(value, style = MaterialTheme.typography.labelLarge, color = c.accent) }
        Slider(current, onChange, valueRange = range, steps = (range.endInclusive - range.start).toInt() - 1,
            colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.surface2, activeTickColor = Color0, inactiveTickColor = Color0))
    }
}

private val Color0 = androidx.compose.ui.graphics.Color.Transparent

/** Plain sockets for in-app checks. The app is excluded from its own tunnel, so these go direct. */
private object AppHooks : SocketHooks {
    override fun newTcp() = Socket()
    override fun newUdp() = DatagramSocket()
    override fun setTtl(socket: Socket, ttl: Int): Boolean = try {
        ParcelFileDescriptor.fromSocket(socket).use { pfd ->
            if (socket.inetAddress is Inet6Address) Os.setsockoptInt(pfd.fileDescriptor, OsConstants.IPPROTO_IPV6, OsConstants.IPV6_UNICAST_HOPS, ttl)
            else Os.setsockoptInt(pfd.fileDescriptor, OsConstants.IPPROTO_IP, OsConstants.IP_TTL, ttl)
        }
        true
    } catch (_: Exception) { false }
}

@Composable
private fun StrategyFinder(s: Settings) {
    val c = Ns.c
    val scope = rememberCoroutineScope()
    var sites by remember { mutableStateOf(s.probeSites) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var phase by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val results = remember { mutableStateListOf<MethodScore>() }
    var expanded by remember { mutableStateOf<DesyncMethod?>(null) }

    SectionLabel("Auto-finder")
    NsCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(NsIcons.Search)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Find what works here", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text("Tests each style five times on your sites to find the most reliable one.", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            sites, { sites = it; errorMsg = null }, Modifier.fillMaxWidth().heightIn(min = 96.dp), enabled = !running,
            label = { Text("Sites to test (one per line)") }, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            colors = fieldColors(),
        )
        errorMsg?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(err, style = MaterialTheme.typography.bodySmall, color = c.bad)
        }
        Spacer(Modifier.height(12.dp))
        if (running) {
            LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().clip(RoundedCornerShape(50)), color = c.accent, trackColor = c.surface2)
            Spacer(Modifier.height(6.dp))
            Text("$phase · ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = c.muted)
        } else {
            val tunnel by Shield.state.collectAsState()
            // Through a VPN every method would look fine, because the ISP can't see any of it.
            val blind = s.vpn && tunnel.status == dev.ozvia.app.data.Status.ON
            if (blind) { Text("Turn the VPN off to test your ISP.", style = MaterialTheme.typography.bodySmall, color = c.warn); Spacer(Modifier.height(8.dp)) }
            PrimaryButton(if (results.isEmpty()) "Run test" else "Run again", NsIcons.Play, Modifier.fillMaxWidth(), enabled = !blind) {
                val hosts = sites.lines().mapNotNull { DomainSet.normalize(it.removePrefix("https://").removePrefix("http://").substringBefore('/')) }.distinct().take(8)
                if (hosts.isEmpty()) {
                    errorMsg = "Enter at least one valid domain name, like youtube.com."
                    return@PrimaryButton
                }
                errorMsg = null
                update { it.copy(probeSites = hosts.joinToString("\n")) }
                sites = hosts.joinToString("\n")
                results.clear()
                running = true
                scope.launch {
                    val upstream = runCatching { Upstreams.build(Shield.settings.value.resolver, AppHooks) }.getOrNull()
                    val resolve: (String) -> InetAddress = { h ->
                        runCatching { upstream?.query(DnsAnswers.query(h))?.let { DnsAnswers.firstAddress(it) } }.getOrNull() ?: InetAddress.getByName(h)
                    }
                    val probe = StrategyProbe(AppHooks, resolve)
                    val methods = listOf(DesyncMethod.NONE, DesyncMethod.TLS_RECORD_SPLIT, DesyncMethod.SPLIT, DesyncMethod.TLS_RECORD, DesyncMethod.DISORDER, DesyncMethod.OOB, DesyncMethod.CHUNKS)
                    val base = Shield.settings.value.desync
                    methods.forEachIndexed { i, m ->
                        phase = "${m.plainLabel} (${m.label}) · ${i + 1}/${methods.size}"
                        progress = i / methods.size.toFloat()
                        val res = withContext(Dispatchers.IO) {
                            coroutineScope { hosts.map { h -> async { Finder.site(h) { probe.probe(h, base.copy(method = m), 5000) } } }.awaitAll() }
                        }
                        results.add(MethodScore(m, res))
                    }
                    upstream?.reset()
                    progress = 1f
                    running = false
                    val best = Finder.best(results, Shield.settings.value.desync.method)
                    Shield.log(0, "Strategy finder: " + results.joinToString { "${it.method.label} ${it.ok}/${it.total}" } + (best?.let { " · best ${it.method.label}" } ?: ""))
                }
            }
        }
        if (results.isNotEmpty() && !running) {
            Spacer(Modifier.height(14.dp))
            val best = Finder.best(results, s.desync.method)
            val verdict = Finder.verdict(results, s.desync.method)
            Text(verdict, style = MaterialTheme.typography.bodyMedium, color = c.text)
            Spacer(Modifier.height(10.dp))
            results.forEach { r ->
                val col = when { r.ok == r.total -> c.accent; r.ok == 0 -> c.bad; else -> c.warn }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { expanded = if (expanded == r.method) null else r.method }.padding(vertical = 8.dp, horizontal = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(col))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.method.plainLabel, style = MaterialTheme.typography.bodyMedium, color = c.text)
                            Text(r.method.label, style = MaterialTheme.typography.labelSmall, color = c.muted)
                        }
                        Text("${r.ok}/${r.total}", style = MaterialTheme.typography.labelLarge, color = col)
                        Spacer(Modifier.width(10.dp))
                        Text(if (r.anyPassed) "${r.avgMs} ms" else "—", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.widthIn(min = 52.dp))
                    }
                    AnimatedVisibility(expanded == r.method) {
                        Column(Modifier.padding(start = 20.dp, top = 6.dp)) {
                            r.sites.forEach { d ->
                                Text("${if (d.reliable) "✓" else "✗"} ${d.host}: ${d.passed} of ${d.tries} tries${d.failure?.let { ". $it" }.orEmpty()}", style = MaterialTheme.typography.bodySmall, color = if (d.reliable) c.muted else c.bad)
                            }
                        }
                    }
                }
            }
            if (best != null && best.method != DesyncMethod.NONE && s.desync.method != best.method) {
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Use ${best.method.plainLabel}", NsIcons.Check, Modifier.fillMaxWidth()) {
                    updateMethod { it.copy(presetId = "custom", desync = it.desync.copy(method = best.method)) }
                }
            }
        }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Ns.c.accent, unfocusedBorderColor = Ns.c.outline, focusedLabelColor = Ns.c.accent, cursorColor = Ns.c.accent,
    focusedTextColor = Ns.c.text, unfocusedTextColor = Ns.c.text, unfocusedLabelColor = Ns.c.muted, disabledTextColor = Ns.c.muted,
)

@Composable
private fun DnsTab(s: Settings) {
    val c = Ns.c
    val r = s.resolver
    SectionLabel("Protocol")
    Segmented(listOf("HTTPS", "TLS", "Plain"), r.protocol.ordinal, { i -> update { it.copy(resolver = it.resolver.copy(protocol = DnsProtocol.entries[i])) } })
    Spacer(Modifier.height(8.dp))
    Text(
        when (r.protocol) {
            DnsProtocol.DOH -> "Encrypted. Hardest to block."
            DnsProtocol.DOT -> "Encrypted. Fast, easier to block."
            DnsProtocol.PLAIN -> "Not encrypted. For troubleshooting only."
        },
        style = MaterialTheme.typography.bodySmall, color = if (r.protocol == DnsProtocol.PLAIN) c.warn else c.muted, modifier = Modifier.padding(horizontal = 4.dp),
    )

    SectionLabel("Resolver")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DnsProvider.builtIn.forEach { p ->
            ChoiceCard(p.name, p.note, r.providerId == p.id) { update { it.copy(resolver = it.resolver.copy(providerId = p.id)) } }
        }
        ChoiceCard("Custom", "Your own server", r.providerId == "custom") { update { it.copy(resolver = it.resolver.copy(providerId = "custom")) } }
    }
    AnimatedVisibility(r.providerId == "custom") {
        var text by remember(r.protocol) { mutableStateOf(when (r.protocol) { DnsProtocol.DOH -> r.customDoh; DnsProtocol.DOT -> r.customDot; DnsProtocol.PLAIN -> r.customPlain }) }
        val candidate = when (r.protocol) { DnsProtocol.DOH -> r.copy(customDoh = text); DnsProtocol.DOT -> r.copy(customDot = text); DnsProtocol.PLAIN -> r.copy(customPlain = text) }
        val error = Upstreams.validateCustom(candidate)
        Column(Modifier.padding(top = 12.dp)) {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
                label = { Text(when (r.protocol) { DnsProtocol.DOH -> "https://dns.example/dns-query"; DnsProtocol.DOT -> "dns.example.com"; DnsProtocol.PLAIN -> "IP address(es)" }) },
                isError = text.isNotEmpty() && error != null,
                supportingText = { if (text.isNotEmpty() && error != null) Text(error) },
            )
            PrimaryButton("Save", NsIcons.Check, Modifier.fillMaxWidth(), enabled = error == null) {
                update { it.copy(resolver = candidate) }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    NoticeCard(NsIcons.Info, "Android Private DNS", "Set it to Off or Automatic, or it overrides this.", c.muted)
}

@Composable
private fun FiltersTab(s: Settings) {
    val c = Ns.c
    SectionLabel("Blocking")
    NsCard(Modifier.fillMaxWidth()) {
        ToggleRow("Block ads & trackers", "${DefaultBlocklist.domains.size} known domains", s.adBlock, NsIcons.Block) { v -> update { it.copy(adBlock = v) } }
    }
    SectionLabel("Your block list")
    ListEditor(s.customBlock, "One domain per line. Subdomains included.") { v -> update { it.copy(customBlock = v) } }
    SectionLabel("Always allow")
    ListEditor(s.allowList, "Never blocked.") { v -> update { it.copy(allowList = v) } }
    Spacer(Modifier.height(12.dp))
    Text("Blocking runs on this phone.", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun ListEditor(value: String, hint: String, onSave: (String) -> Unit) {
    val c = Ns.c
    var text by remember(value) { mutableStateOf(value) }
    val count = remember(text) { text.lines().count { DomainSet.normalize(it) != null } }
    NsCard(Modifier.fillMaxWidth()) {
        Text(hint, style = MaterialTheme.typography.bodySmall, color = c.muted)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), colors = fieldColors(),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp), placeholder = { Text("ads.example.com") })
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$count valid", style = MaterialTheme.typography.labelMedium, color = c.muted, modifier = Modifier.weight(1f))
            if (text != value) PrimaryButton("Save", NsIcons.Check) { onSave(text) }
        }
    }
}
