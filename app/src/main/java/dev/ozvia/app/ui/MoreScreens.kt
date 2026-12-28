package dev.ozvia.app.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.BuildConfig
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.ThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogsScreen(onBack: () -> Unit) {
    val c = Ns.c
    val ctx = LocalContext.current
    val logs by Shield.logs.collectAsState()
    val s by Shield.settings.state.collectAsState()
    var filter by remember { mutableStateOf(0) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val shown = remember(logs, filter) { logs.asReversed().filter { filter == 0 || it.level >= 1 } }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(NsIcons.Back, "Back", tint = c.text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("Activity log", style = MaterialTheme.typography.headlineMedium, color = c.text, modifier = Modifier.weight(1f))
            IconAction(NsIcons.Share, "Share") {
                val text = logs.joinToString("\n") { "${fmt.format(Date(it.time))} ${"IWE"[it.level.coerceIn(0, 2)]} ${it.text}" }
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.ifEmpty { "(empty)" }), "Share log")) }
            }
            IconAction(NsIcons.Trash, "Clear", c.bad) { Shield.clearLogs() }
        }
        Spacer(Modifier.height(12.dp))
        NsCard(Modifier.fillMaxWidth()) {
            ToggleRow("Log site names", "Off by default. Stays on this phone.", s.logConnections, NsIcons.Logs) { v ->
                Shield.settings.update { it.copy(logConnections = v) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Segmented(listOf("All", "Problems"), filter, { filter = it })
        Spacer(Modifier.height(10.dp))
        if (shown.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            StateCard(
                icon = if (filter == 1) NsIcons.Check else NsIcons.Logs,
                title = if (filter == 1) "No problems logged" else "No activity yet",
                body = if (filter == 1) "No warnings or connection errors have been recorded in this session."
                else "Start Bypass or VPN on the Home tab to see live status events here. Site names stay hidden unless you enable the switch above.",
                tint = c.accent,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(shown) { e ->
                    val col = when (e.level) { 2 -> c.bad; 1 -> c.warn; else -> c.accent }
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 6.dp).size(7.dp).clip(CircleShape).background(col))
                        Spacer(Modifier.width(10.dp))
                        Text(fmt.format(Date(e.time)), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = c.muted)
                        Spacer(Modifier.width(10.dp))
                        Text(e.text, style = MaterialTheme.typography.bodySmall, color = c.text, modifier = Modifier.weight(1f))
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
fun SettingsScreen(onOpenLogs: () -> Unit, onOpenCloud: () -> Unit = {}) {
    val c = Ns.c
    val ctx = LocalContext.current
    val s by Shield.settings.state.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }

    fun open(action: String) = runCatching { ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = c.text)

        SectionLabel("Look")
        NsCard(Modifier.fillMaxWidth()) {
            Segmented(listOf("System", "Dark", "Light"), s.theme.ordinal, { i -> Shield.settings.update { it.copy(theme = ThemeMode.entries[i]) } })
        }

        SectionLabel("Startup")
        NsCard(Modifier.fillMaxWidth()) {
            ToggleRow("Start on boot", "Turn on after a restart", s.startOnBoot, NsIcons.Power) { v -> Shield.settings.update { it.copy(startOnBoot = v) } }
            NavRow("Always-on & kill switch", "Android VPN settings", NsIcons.Refresh) { open(AndroidSettings.ACTION_VPN_SETTINGS) }
        }

        SectionLabel("Notification")
        NsCard(Modifier.fillMaxWidth()) {
            ToggleRow("Show speed", "Live ↓ ↑ in the notification", s.notificationSpeed, NsIcons.Bolt) { v -> Shield.settings.update { it.copy(notificationSpeed = v) } }
            NavRow("Notification settings", null, NsIcons.Info) {
                runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }

        SectionLabel("Tools")
        NsCard(Modifier.fillMaxWidth()) {
            NavRow("Account and home cloud", "Optional. Sync settings with your own PC", NsIcons.Network, onClick = onOpenCloud)
            NavRow("Activity log", "What happened, newest first", NsIcons.Logs, onClick = onOpenLogs)
            NavRow("Reset settings", "Back to defaults", NsIcons.Trash) { confirmReset = true }
        }

        SectionLabel("Privacy")
        NsCard(Modifier.fillMaxWidth()) {
            Text("What leaves your phone", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(6.dp))
            listOf(
                "Bypass: your apps' own traffic, straight to the sites they use.",
                "VPN: all of it, encrypted, to the WireGuard server you added.",
                "DNS lookups, encrypted, to the resolver you pick.",
                "Finder checks, only to sites you list, only when you tap Run.",
                "Your settings and ISP name, to your own PC, only if you set up My cloud.",
            ).forEach { line ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text("•", color = c.accent); Spacer(Modifier.width(8.dp))
                    Text(line, style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Nothing else. No analytics, no ads, no account needed.", style = MaterialTheme.typography.bodySmall, color = c.text)
        }

        SectionLabel("About")
        NsCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OzviaMark(30.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Wordmark(20)
                    Text("Version ${BuildConfig.VERSION_NAME} · free forever", style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Bypass reshapes traffic on this phone and doesn't change your IP. VPN mode uses your own server. Neither makes you anonymous.",
                style = MaterialTheme.typography.bodySmall, color = c.muted,
            )
        }
        Spacer(Modifier.height(28.dp))
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset settings?") },
            text = { Text("Method, DNS, blocking, ISP choices, app rules and theme go back to defaults. Your VPN file stays.") },
            confirmButton = { TextButton({ Shield.settings.reset(); confirmReset = false }) { Text("Reset", color = c.bad) } },
            dismissButton = { TextButton({ confirmReset = false }) { Text("Cancel") } },
            containerColor = c.surface, titleContentColor = c.text, textContentColor = c.muted,
        )
    }
}

@Composable
private fun IconAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: androidx.compose.ui.graphics.Color = Ns.c.text, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
    }
}
