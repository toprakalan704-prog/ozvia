package dev.ozvia.app.ui

import dev.ozvia.app.engine.FailureClassifier

import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.ozvia.app.data.strictPrivateDns
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.data.CrashLog
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.VpnConfig
import dev.ozvia.app.data.formatBytes
import dev.ozvia.app.data.formatDuration
import dev.ozvia.app.data.formatSpeed
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.DnsProvider
import kotlinx.coroutines.delay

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
    LaunchedEffect(state.status) { while (state.status == Status.ON) { now.longValue = System.currentTimeMillis(); delay(1000) } }
    LaunchedEffect(Unit) { while (true) { privateDns = strictPrivateDns(ctx); delay(2000) } }
    val on = state.status == Status.ON
    val busy = state.status == Status.CONNECTING || state.status == Status.STOPPING

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OzviaMark(22.dp)
            Spacer(Modifier.width(9.dp))
            Wordmark(20)
            Spacer(Modifier.weight(1f))
            StatusPill(state.status)
        }

        CrashBanner()

        if (privateDns) {
            Spacer(Modifier.height(10.dp))
            NoticeCard(NsIcons.Info, "Private DNS is on", "Set Android Private DNS to Off or Automatic, or it overrides Ozvia.", c.warn)
        }

        Spacer(Modifier.height(14.dp))
        Segmented(listOf("Bypass", "VPN"), if (settings.vpn) 1 else 0, { i ->
            if (i == 1 && vpn == null) onOpenVpn() else Shield.settings.update { it.copy(vpn = i == 1) }
        })

        // HUD
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            PowerOrb(state.status) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onToggle() }
            Spacer(Modifier.height(16.dp))
            val (title, color) = when (state.status) {
                Status.ON -> if (settings.vpn && handshake == 0L) "Waiting" to c.warn else (if (settings.vpn) "Connected" else "On") to c.accent
                Status.CONNECTING -> "Starting" to c.warn
                Status.STOPPING -> "Stopping" to c.muted
                Status.ERROR -> "Couldn't start" to c.bad
                Status.OFF -> "Off" to c.text
            }
            Text(title, style = MaterialTheme.typography.headlineLarge, color = color)
            Spacer(Modifier.height(2.dp))
            val sub = when {
                on && settings.vpn && handshake == 0L -> "No answer from your server yet"
                on -> formatDuration(now.longValue - state.since)
                state.status == Status.ERROR -> state.message ?: "Tap to try again"
                state.status == Status.OFF && state.message != null -> state.message!!
                busy -> "One moment"
                else -> "Tap the shield to start"
            }
            Text(
                sub, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = if (state.status == Status.ERROR) c.bad.copy(alpha = 0.9f) else c.muted,
                fontFamily = if (on && !(settings.vpn && handshake == 0L)) FontFamily.Monospace else null,
            )
        }

        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (settings.vpn) {
                QuickChip("Server", vpn?.name ?: "None", Modifier.weight(1f), onOpenVpn)
                QuickChip("Covers", if (vpn?.everything != false) "Everything" else "Some", Modifier.weight(1f), onOpenVpn)
                QuickChip("Last reply", if (on && handshake > 0) "${((now.longValue - handshake) / 1000).coerceAtLeast(0)} s ago" else "None", Modifier.weight(1f), onOpenVpn)
                return@Row
            }
            val isp = when (link) { Isp.Link.MOBILE -> carrier; Isp.Link.WIFI -> settings.wifiIsp; null -> "" }
            val dnsName = if (settings.resolver.providerId == "custom") "Custom" else DnsProvider.byId(settings.resolver.providerId).name
            // Each chip gets room for its own text, so "Record + Split" and "Cloudflare" are not cut off next to a short one.
            val chips = listOf("ISP" to isp.ifEmpty { "Choose" }, "Method" to settings.desync.method.short, "DNS" to dnsName)
            // With larger text a name may use two lines, so only its longest word has to fit.
            val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f
            fun room(value: String) = if (big) maxOf(value.split(' ').maxOf { it.length }, value.length / 2 + 1).coerceIn(6, 12) + 1.8f
                else value.length.coerceIn(6, 14) + 3f
            chips.forEach { (label, value) -> QuickChip(label, value, Modifier.weight(room(value)), onOpenBypass) }
        }

        if (on && !settings.vpn && settings.desync.method == DesyncMethod.NONE) {
            Spacer(Modifier.height(10.dp))
            NoticeCard(NsIcons.Info, "Reshaping is off", "Only DNS and blocking are active.", c.warn, onOpenBypass)
        }
        // Only warn when failures are real and frequent; cancelled and IPv6-fallback attempts never count.
        if (FailureClassifier.shouldWarn(live.failed.toInt(), live.tcpTotal.toInt()) ||
            FailureClassifier.shouldWarn(live.dnsFailed.toInt(), live.dnsQueries.toInt())) {
            Spacer(Modifier.height(10.dp))
            NoticeCard(NsIcons.Info, "Some connections are failing", "${live.dnsFailed} DNS · ${live.failed} connections. Open the log.", c.warn, onOpenLogs)
        }

        Spacer(Modifier.height(14.dp))
        NsCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeedFigure(NsIcons.Down, formatSpeed(live.downBps), c.accent, Modifier.weight(1f))
                SpeedFigure(NsIcons.Up, formatSpeed(live.upBps), c.upload, Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            SpeedGraph(live.downHistory, live.upHistory, Modifier.fillMaxWidth().height(84.dp))
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Data", formatBytes(live.down + live.up), NsIcons.Bolt, Modifier.weight(1f))
            if (settings.vpn) StatTile("Server", vpn?.server?.substringBeforeLast(':') ?: "None", NsIcons.Network, Modifier.weight(1f))
            else StatTile("Connections", "${live.tcpActive + live.udpActive}", NsIcons.Network, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        if (!settings.vpn) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Reshaped", "${live.desync}", NsIcons.Split, Modifier.weight(1f))
            StatTile("Blocked", "${live.dnsBlocked + live.quicBlocked}", NsIcons.Block, Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Shown once after a crash. The report stays on the phone unless the user shares it. */
@Composable
private fun CrashBanner() {
    val c = Ns.c
    val ctx = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.read(ctx)) }
    val text = report ?: return
    Spacer(Modifier.height(12.dp))
    NsCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(NsIcons.Info, tint = c.bad, size = 34)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Ozvia closed last time", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(
                    text.lineSequence().firstOrNull { it.contains("Exception") || it.contains("Error") }?.trim()?.take(90) ?: "A crash report was saved.",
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
    // Animated values are read only inside the Canvas draw block, so the orb redraws each frame without recomposing.
    val spinState: State<Float>
    val pulseState: State<Float>
    if (Motion.enabled) {
        val inf = rememberInfiniteTransition(label = "orb")
        spinState = inf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (busy) 1200 else 16000, easing = LinearEasing)), label = "spin")
        pulseState = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
    } else {
        spinState = remember { mutableFloatStateOf(30f) }
        pulseState = remember { mutableFloatStateOf(0.35f) }
    }
    val split = remember { Animatable(if (on) 0f else 1f) }
    LaunchedEffect(status) {
        split.animateTo(if (on) 0f else if (busy) 0.5f else 1f, tween(400))
    }
    val ring = when (status) { Status.ON -> c.accent; Status.ERROR -> c.bad; Status.CONNECTING -> c.warn; else -> c.muted }
    Box(
        Modifier.size(220.dp).clip(CircleShape).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(220.dp)) {
            val r = size.minDimension / 2
            val spin = spinState.value
            val pulse = pulseState.value
            if (on) {
                for (k in 0..1) {
                    val p = (pulse + k * 0.5f) % 1f
                    drawCircle(c.accent.copy(alpha = 0.20f * (1 - p)), radius = r * (0.66f + 0.34f * p), style = Stroke(1.5.dp.toPx()))
                }
                drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.16f), Color.Transparent), radius = r * 0.85f), radius = r * 0.85f)
            }
            // A calm HUD ring: thin track plus one arc that spins slowly when on, fast while starting.
            val track = r * 0.80f
            drawCircle(c.outline, radius = track, style = Stroke(3.dp.toPx()))
            rotate(spin) {
                drawArc(
                    ring.copy(alpha = if (on || busy) 1f else 0.55f), startAngle = -90f, sweepAngle = if (on) 300f else if (busy) 80f else 40f, useCenter = false,
                    topLeft = Offset(center.x - track, center.y - track), size = Size(track * 2, track * 2),
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Box(
            Modifier.size(140.dp).clip(CircleShape).background(c.surface).border(1.dp, if (on) c.accent.copy(alpha = 0.5f) else c.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            OzviaMark(62.dp, split = split.value, path = if (on) c.accent else c.muted.copy(alpha = 0.55f))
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
    Row(Modifier.clip(RoundedCornerShape(50)).background(col.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(col))
        Spacer(Modifier.width(6.dp))
        Text(t, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = col)
    }
}

@Composable
private fun QuickChip(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Ns.c
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.surface).border(1.dp, c.outline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).fillMaxHeight().padding(horizontal = 9.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.muted, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        // A single word shrinks a little rather than breaking in the middle.
        val style = MaterialTheme.typography.labelLarge
        Text(value, style = style, color = c.text, maxLines = if (' ' in value) 2 else 1, overflow = TextOverflow.Ellipsis,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = style.fontSize * 0.7f, maxFontSize = style.fontSize))
    }
}

@Composable
private fun SpeedFigure(icon: ImageVector, value: String, tint: Color, modifier: Modifier) {
    val c = Ns.c
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = c.text, maxLines = 1)
    }
}

@Composable
fun NoticeCard(icon: ImageVector, title: String, body: String, tint: Color, onClick: (() -> Unit)? = null) {
    val c = Ns.c
    NsCard(Modifier.fillMaxWidth(), onClick = onClick) {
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
