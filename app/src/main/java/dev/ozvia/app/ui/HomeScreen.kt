package dev.ozvia.app.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.data.CrashLog
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.VpnConfig
import dev.ozvia.app.data.formatBytes
import dev.ozvia.app.data.formatDuration
import dev.ozvia.app.data.formatSpeed
import dev.ozvia.app.data.presets
import dev.ozvia.app.data.strictPrivateDns
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.DnsProtocol
import dev.ozvia.app.engine.DnsProvider
import dev.ozvia.app.engine.FailureClassifier
import kotlinx.coroutines.delay

/** Plain-language summary name for the active Bypass preset or custom method. */
internal fun plainStyleName(s: Settings): String =
    presets.firstOrNull { it.id == s.presetId }?.name ?: s.desync.method.plainLabel

@Composable
fun HomeScreen(onToggle: () -> Unit, onOpenBypass: () -> Unit, onOpenLogs: () -> Unit, onOpenVpn: () -> Unit = {}) {
    val c = Ns.c
    val state by Shield.state.collectAsState()
    val live by Shield.live.collectAsState()
    val settings by Shield.settings.state.collectAsState()
    val vpn by VpnConfig.info.collectAsState()
    val handshake by Shield.handshake.collectAsState()
    val link by Isp.link.collectAsState()
    val carrier by Isp.carrier.collectAsState()
    val haptics = LocalHapticFeedback.current
    val ctx = LocalContext.current
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    var privateDns by remember { mutableStateOf(strictPrivateDns(ctx)) }
    var showDetails by remember { mutableStateOf(false) }
    var prevStatus by remember { mutableStateOf(state.status) }

    LaunchedEffect(state.status) {
        if (prevStatus != state.status && (state.status == Status.ON || state.status == Status.ERROR)) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        prevStatus = state.status
        while (state.status == Status.ON) {
            now.longValue = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(Unit) { while (true) { privateDns = strictPrivateDns(ctx); delay(2000) } }

    val on = state.status == Status.ON
    val busy = state.status == Status.CONNECTING || state.status == Status.STOPPING
    val dnsName = if (settings.resolver.providerId == "custom") "Custom" else DnsProvider.byId(settings.resolver.providerId).name
    val activeIsp = when (link) { Isp.Link.MOBILE -> carrier; Isp.Link.WIFI -> settings.wifiIsp; null -> "" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OzviaMark(22.dp)
            Spacer(Modifier.width(9.dp))
            Wordmark(20)
            Spacer(Modifier.weight(1f))
            // One-tap plain/technical details pill
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(c.surface).border(1.dp, c.outline, RoundedCornerShape(50))
                    .clickable { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); showDetails = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(NsIcons.Info, "Connection details", tint = c.muted, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(5.dp))
                Text("Details", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.muted)
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(state.status)
        }

        CrashBanner()

        if (privateDns) {
            Spacer(Modifier.height(8.dp))
            NoticeCard(NsIcons.Info, "Android Private DNS is on", "Set Android Private DNS to Off or Automatic so Ozvia DNS can work.", c.warn)
        }

        Spacer(Modifier.height(10.dp))
        Segmented(listOf("Bypass", "VPN"), if (settings.vpn) 1 else 0, { i ->
            if (i == 1 && vpn == null) onOpenVpn() else Shield.settings.update { it.copy(vpn = i == 1) }
        })

        // Connect HUD (sized cleanly so all 4 home stats stay visible above the bottom bar)
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            PowerOrb(state.status) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onToggle()
            }
            Spacer(Modifier.height(8.dp))
            val targetTitleColor = when (state.status) {
                Status.ON -> if (settings.vpn && handshake == 0L) c.warn else c.accent
                Status.CONNECTING -> c.warn
                Status.STOPPING -> c.muted
                Status.ERROR -> c.bad
                Status.OFF -> c.text
            }
            val titleColor by animateColorAsState(targetTitleColor, tween(280), label = "titleColor")
            val title = when (state.status) {
                Status.ON -> if (settings.vpn && handshake == 0L) "Waiting for server" else if (settings.vpn) "VPN connected" else "Bypass is on"
                Status.CONNECTING -> "Starting…"
                Status.STOPPING -> "Stopping…"
                Status.ERROR -> "Couldn't start"
                Status.OFF -> if (settings.vpn) "VPN is off" else "Bypass is off"
            }
            Text(title, style = MaterialTheme.typography.headlineMedium, color = titleColor)
            Spacer(Modifier.height(2.dp))
            val sub = when {
                on && settings.vpn && handshake == 0L -> "No reply from your WireGuard server yet"
                on -> formatDuration(now.longValue - state.since) + if (!settings.vpn) "  ·  Same IP address" else "  ·  Via your server"
                state.status == Status.ERROR -> state.message ?: "Tap the shield to try again"
                state.status == Status.OFF && state.message != null -> state.message!!
                busy -> "Setting up local tunnel on this phone"
                settings.vpn -> "Tap to connect through ${vpn?.name ?: "your server"}"
                else -> "Tap to bypass filters · does not hide your IP"
            }
            Text(
                sub,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = if (state.status == Status.ERROR) c.bad.copy(alpha = 0.92f) else c.muted,
                fontFamily = if (on && !(settings.vpn && handshake == 0L)) FontFamily.Monospace else null,
            )
        }

        // Actionable error recovery card when starting fails
        AnimatedVisibility(state.status == Status.ERROR) {
            Column {
                Spacer(Modifier.height(10.dp))
                NsCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Try again", NsIcons.Refresh, Modifier.weight(1f)) { onToggle() }
                        GhostButton("Activity log", NsIcons.Logs, Modifier.weight(1f), color = c.muted) { onOpenLogs() }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (settings.vpn) {
                QuickChip("Server", vpn?.name ?: "None", Modifier.weight(1f), onOpenVpn)
                QuickChip("Traffic", if (vpn?.everything != false) "All apps" else "Server only", Modifier.weight(1f), onOpenVpn)
                QuickChip("Last reply", if (on && handshake > 0) "${((now.longValue - handshake) / 1000).coerceAtLeast(0)} s ago" else "Waiting", Modifier.weight(1f), onOpenVpn)
            } else {
                val styleName = plainStyleName(settings)
                val chips = listOf(
                    Triple("ISP", activeIsp.ifEmpty { "Choose" }, onOpenBypass),
                    Triple("Style", styleName, { showDetails = true }),
                    Triple("DNS", dnsName, onOpenBypass),
                )
                val big = LocalDensity.current.fontScale > 1.1f
                fun room(label: String, value: String) = if (big) maxOf(label.length, value.split(' ').maxOf { it.length }, value.length / 2 + 1).coerceIn(6, 12) + 1.8f
                else maxOf(label.length, value.length).coerceIn(6, 14) + 3f
                chips.forEach { (label, value, click) -> QuickChip(label, value, Modifier.weight(room(label, value)), click) }
            }
        }

        if (on && !settings.vpn && settings.desync.method == DesyncMethod.NONE) {
            Spacer(Modifier.height(8.dp))
            NoticeCard(NsIcons.Info, "Filter bypass is off", "Only encrypted DNS and ad blocking are active.", c.warn, onOpenBypass)
        }
        if (FailureClassifier.shouldWarn(live.failed.toInt(), live.tcpTotal.toInt()) ||
            FailureClassifier.shouldWarn(live.dnsFailed.toInt(), live.dnsQueries.toInt())) {
            Spacer(Modifier.height(8.dp))
            NoticeCard(NsIcons.Info, "Some connections are failing", "${live.dnsFailed} DNS · ${live.failed} connections. Tap to open log.", c.warn, onOpenLogs)
        }

        Spacer(Modifier.height(10.dp))
        NsCard(Modifier.fillMaxWidth(), padding = PaddingValues(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeedFigure(NsIcons.Down, formatSpeed(live.downBps), c.accent, Modifier.weight(1f))
                SpeedFigure(NsIcons.Up, formatSpeed(live.upBps), c.upload, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            SpeedGraph(live.downHistory, live.upHistory, Modifier.fillMaxWidth().height(64.dp))
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Data", formatBytes(live.down + live.up), NsIcons.Bolt, Modifier.weight(1f))
            if (settings.vpn) StatTile("Server", vpn?.server?.substringBeforeLast(':') ?: "None", NsIcons.Network, Modifier.weight(1f))
            else StatTile("Active", "${live.tcpActive + live.udpActive}", NsIcons.Network, Modifier.weight(1f))
        }
        if (!settings.vpn) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Adjusted", "${live.desync}", NsIcons.Split, Modifier.weight(1f))
                StatTile("Blocked", "${live.dnsBlocked + live.quicBlocked}", NsIcons.Block, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    if (showDetails) {
        ConnectionDetailsDialog(
            settings = settings,
            dnsName = dnsName,
            ispName = activeIsp.ifEmpty { "Not selected" },
            vpnName = vpn?.name,
            onOpenBypass = { showDetails = false; onOpenBypass() },
            onDismiss = { showDetails = false },
        )
    }
}

@Composable
private fun ConnectionDetailsDialog(
    settings: Settings,
    dnsName: String,
    ispName: String,
    vpnName: String?,
    onOpenBypass: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Ns.c
    val protoLabel = when (settings.resolver.protocol) {
        DnsProtocol.DOH -> "DNS over HTTPS (encrypted)"
        DnsProtocol.DOT -> "DNS over TLS (encrypted)"
        DnsProtocol.PLAIN -> "Plain DNS (unencrypted)"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connection details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow("Mode", if (settings.vpn) "VPN (${vpnName ?: "WireGuard"})" else "Bypass · ${plainStyleName(settings)}")
                if (!settings.vpn) {
                    DetailRow("Technical method", settings.desync.method.label)
                    DetailRow("What it does", settings.desync.method.summary)
                    DetailRow("DNS", "$dnsName · $protoLabel")
                    DetailRow("Network profile", ispName)
                    DetailRow("QUIC", if (settings.blockQuic) "Blocked (forces TCP)" else "Allowed")
                }
                HorizontalDivider(color = c.outline)
                Text(
                    "Honest privacy note: Bypass adjusts opening packets right on your phone and does not hide your IP address. VPN routes traffic through your own server. Neither mode makes you anonymous.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.muted,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenBypass) { Text("Bypass settings", color = c.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = c.muted) }
        },
        containerColor = c.surface,
        titleContentColor = c.text,
        textContentColor = c.muted,
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    val c = Ns.c
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.muted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = c.text)
    }
}

/** Shown once after a crash. The report stays on the phone unless the user shares it. */
@Composable
private fun CrashBanner() {
    val c = Ns.c
    val ctx = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.read(ctx)) }
    val text = report ?: return
    Spacer(Modifier.height(10.dp))
    NsCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(NsIcons.Info, tint = c.bad, size = 34)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Ozvia closed unexpectedly", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(
                    text.lineSequence().firstOrNull { it.contains("Exception") || it.contains("Error") }?.trim()?.take(90) ?: "A local crash report was saved.",
                    style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Share report", NsIcons.Share, Modifier.weight(1f)) {
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share crash report")) }
            }
            GhostButton("Dismiss", NsIcons.Close, Modifier.weight(1f), color = c.muted) { CrashLog.clear(ctx); report = null }
        }
    }
}

@Composable
private fun PowerOrb(status: Status, onClick: () -> Unit) {
    val c = Ns.c
    val on = status == Status.ON
    val busy = status == Status.CONNECTING || status == Status.STOPPING

    val spinState: State<Float>
    val pulseState: State<Float>
    if (Motion.enabled) {
        val inf = rememberInfiniteTransition(label = "orb")
        spinState = inf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (busy) 1050 else 14000, easing = LinearEasing)), label = "spin")
        pulseState = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
    } else {
        spinState = remember { mutableFloatStateOf(30f) }
        pulseState = remember { mutableFloatStateOf(0.35f) }
    }

    val split = remember { Animatable(if (on) 0f else 1f) }
    val burst = remember { Animatable(0f) }
    val orbScale by animateFloatAsState(
        targetValue = when (status) {
            Status.CONNECTING -> 0.95f
            Status.ON -> 1.02f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "orbScale",
    )
    LaunchedEffect(status) {
        split.animateTo(if (on) 0f else if (busy) 0.45f else 1f, tween(380, easing = FastOutSlowInEasing))
        if (on && Motion.enabled) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
        }
    }

    val targetRing = when (status) {
        Status.ON -> c.accent
        Status.ERROR -> c.bad
        Status.CONNECTING -> c.warn
        else -> c.muted
    }
    val ring by animateColorAsState(targetRing, tween(300), label = "ringColor")
    val coreBorder by animateColorAsState(if (on) c.accent.copy(alpha = 0.65f) else if (busy) c.warn.copy(alpha = 0.55f) else c.outline, tween(300), label = "coreBorder")

    Box(
        Modifier.size(172.dp).graphicsLayer { scaleX = orbScale; scaleY = orbScale }.clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(172.dp)) {
            val r = size.minDimension / 2
            val spin = spinState.value
            val pulse = pulseState.value
            // One-shot connect wave burst when transitioning ON
            if (on && burst.value in 0.01f..0.99f) {
                val b = burst.value
                drawCircle(c.accent.copy(alpha = 0.36f * (1f - b)), radius = r * (0.64f + 0.36f * b), style = Stroke(3.dp.toPx()))
            }
            if (on) {
                for (k in 0..1) {
                    val p = (pulse + k * 0.5f) % 1f
                    drawCircle(c.accent.copy(alpha = 0.22f * (1 - p)), radius = r * (0.68f + 0.32f * p), style = Stroke(1.5.dp.toPx()))
                }
                drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.18f), Color.Transparent), radius = r * 0.86f), radius = r * 0.86f)
            } else if (busy) {
                drawCircle(Brush.radialGradient(listOf(c.warn.copy(alpha = 0.14f), Color.Transparent), radius = r * 0.82f), radius = r * 0.82f)
            }
            val track = r * 0.81f
            drawCircle(c.outline, radius = track, style = Stroke(3.dp.toPx()))
            rotate(spin) {
                drawArc(
                    ring.copy(alpha = if (on || busy) 1f else 0.55f),
                    startAngle = -90f,
                    sweepAngle = if (on) 300f else if (busy) 110f else 48f,
                    useCenter = false,
                    topLeft = Offset(center.x - track, center.y - track),
                    size = Size(track * 2, track * 2),
                    style = Stroke(3.2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Box(
            Modifier.size(112.dp).clip(CircleShape).background(c.surface).border(1.5.dp, coreBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            OzviaMark(52.dp, split = split.value, path = if (on) c.accent else if (busy) c.warn else c.muted.copy(alpha = 0.55f))
        }
    }
}

@Composable
fun StatusPill(status: Status) {
    val c = Ns.c
    val (t, col) = when (status) {
        Status.ON -> "On" to c.accent
        Status.CONNECTING -> "Starting" to c.warn
        Status.STOPPING -> "Stopping" to c.muted
        Status.ERROR -> "Error" to c.bad
        Status.OFF -> "Off" to c.muted
    }
    Row(Modifier.clip(RoundedCornerShape(50)).background(col.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(col))
        Spacer(Modifier.width(6.dp))
        Text(t, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = col)
    }
}

@Composable
private fun QuickChip(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Ns.c
    val haptics = LocalHapticFeedback.current
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.surface).border(1.dp, c.outline, RoundedCornerShape(14.dp))
            .clickable { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .fillMaxHeight().padding(horizontal = 9.dp, vertical = 9.dp),
    ) {
        val labelStyle = MaterialTheme.typography.labelSmall
        Text(
            label,
            style = labelStyle,
            color = c.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = labelStyle.fontSize * 0.75f, maxFontSize = labelStyle.fontSize),
        )
        Spacer(Modifier.height(2.dp))
        val style = MaterialTheme.typography.labelLarge
        Text(
            value,
            style = style,
            color = c.text,
            maxLines = if (' ' in value) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = style.fontSize * 0.7f, maxFontSize = style.fontSize),
        )
    }
}

@Composable
private fun SpeedFigure(icon: ImageVector, value: String, tint: Color, modifier: Modifier) {
    val c = Ns.c
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1)
    }
}

@Composable
fun NoticeCard(icon: ImageVector, title: String, body: String, tint: Color, onClick: (() -> Unit)? = null) {
    val c = Ns.c
    NsCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, tint = tint, size = 34)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(body, style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            if (onClick != null) Icon(NsIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(16.dp))
        }
    }
}
