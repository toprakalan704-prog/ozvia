package dev.ozvia.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.ozvia.app.data.Cloud
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.engine.DnsProvider
import dev.ozvia.app.ui.AppsScreen
import dev.ozvia.app.ui.ChoiceCard
import dev.ozvia.app.ui.CloudScreen
import dev.ozvia.app.ui.GhostButton
import dev.ozvia.app.ui.HomeScreen
import dev.ozvia.app.ui.IconBadge
import dev.ozvia.app.ui.IntroSplash
import dev.ozvia.app.ui.LogsScreen
import dev.ozvia.app.ui.NexTheme
import dev.ozvia.app.ui.NoticeCard
import dev.ozvia.app.ui.Ns
import dev.ozvia.app.ui.NsCard
import dev.ozvia.app.ui.NsIcons
import dev.ozvia.app.ui.OzviaMark
import dev.ozvia.app.ui.PrimaryButton
import dev.ozvia.app.ui.SettingsScreen
import dev.ozvia.app.ui.ShieldScreen
import dev.ozvia.app.ui.ToggleRow
import dev.ozvia.app.ui.VpnScreen
import dev.ozvia.app.ui.Wordmark
import dev.ozvia.app.vpn.OzviaVpnService

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_CONNECT = "connect"
        private val PERMISSIONS = arrayOf(Manifest.permission.POST_NOTIFICATIONS, "android.permission.ACCESS_LOCAL_NETWORK")
    }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) startService()
        else {
            Shield.setState(Status.OFF, "VPN permission was not granted")
            Shield.log(1, "VPN permission declined")
        }
    }

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { connectAfterPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Shield.init(this)
        val coldStart = savedInstanceState == null
        if (coldStart) Cloud.finishBrowser(intent?.data)
        if (intent?.getBooleanExtra(EXTRA_CONNECT, false) == true) connect()
        setContent {
            val settings by Shield.settings.state.collectAsState()
            val dark = when (settings.theme) {
                dev.ozvia.app.data.ThemeMode.SYSTEM -> isSystemInDarkTheme()
                dev.ozvia.app.data.ThemeMode.DARK -> true
                dev.ozvia.app.data.ThemeMode.LIGHT -> false
            }
            SideEffect {
                val bar = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            NexTheme(settings.theme) {
                var intro by rememberSaveable { mutableStateOf(coldStart) }
                Box(Modifier.fillMaxSize().background(Ns.c.bg)) {
                    Crossfade(
                        targetState = when { intro -> 0; !settings.onboarded -> 1; else -> 2 },
                        label = "root",
                    ) { screen ->
                        when (screen) {
                            0 -> IntroSplash { intro = false }
                            1 -> Welcome { Shield.settings.update { it.copy(onboarded = true) } }
                            else -> AppShell(onToggle = ::toggle)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Cloud.finishBrowser(intent.data)
        if (intent.getBooleanExtra(EXTRA_CONNECT, false)) connect()
    }

    internal fun toggle() {
        when (Shield.state.value.status) {
            Status.ON, Status.CONNECTING -> OzviaVpnService.stop(this)
            Status.STOPPING -> {}
            else -> connect()
        }
    }

    private fun connect() {
        // Asked once. Ozvia still works if either is refused.
        val missing = PERMISSIONS.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty() && !getPreferences(MODE_PRIVATE).getBoolean("askedPermissions", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedPermissions", true).apply()
            permissions.launch(missing.toTypedArray())
            return
        }
        connectAfterPermissions()
    }

    private fun connectAfterPermissions() {
        val consent = try { VpnService.prepare(this) } catch (e: Exception) { null }
        if (consent != null) {
            try { vpnConsent.launch(consent) } catch (e: Exception) { Shield.setState(Status.ERROR, "This device cannot show the VPN permission dialog") }
        } else {
            startService()
        }
    }

    private fun startService() {
        try { OzviaVpnService.start(this) } catch (e: Exception) {
            Shield.setState(Status.ERROR, "Android did not let the shield start: ${e.javaClass.simpleName}")
        }
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Home", NsIcons.Home), Tab("Bypass", NsIcons.Shield), Tab("VPN", NsIcons.Key), Tab("Apps", NsIcons.Apps), Tab("Settings", NsIcons.Tune),
)

@Composable
internal fun AppShell(onToggle: () -> Unit, initialTab: Int = 0, openLogs: Boolean = false) {
    val c = Ns.c
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, tabs.lastIndex)) }
    var logsOpen by rememberSaveable { mutableStateOf(openLogs) }
    val cloudOpen by Cloud.open.collectAsState()
    val page = when { cloudOpen -> -2; logsOpen -> -1; else -> tab }
    BackHandler(enabled = page < 0) { if (cloudOpen) Cloud.open.value = false else logsOpen = false }
    BackHandler(enabled = page > 0) { tab = 0 }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.weight(1f).statusBarsPadding()) {
            AnimatedContent(page, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                when (t) {
                    -2 -> CloudScreen(onBack = { Cloud.open.value = false })
                    -1 -> LogsScreen(onBack = { logsOpen = false })
                    0 -> HomeScreen(onToggle, onOpenBypass = { tab = 1 }, onOpenLogs = { logsOpen = true }, onOpenVpn = { tab = 2 })
                    1 -> ShieldScreen()
                    2 -> VpnScreen()
                    3 -> AppsScreen()
                    else -> SettingsScreen(onOpenLogs = { logsOpen = true }, onOpenCloud = { Cloud.open.value = true })
                }
            }
        }
        HorizontalDivider(color = c.outline, thickness = 1.dp)
        val haptics = LocalHapticFeedback.current
        Row(Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp)) {
            tabs.forEachIndexed { i, t ->
                val sel = if (page < 0) i == tabs.lastIndex else i == page
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            if (!sel) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            logsOpen = false; Cloud.open.value = false; tab = i
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) c.accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent).padding(horizontal = 18.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) { Icon(t.icon, t.label, tint = if (sel) c.accent else c.muted, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.height(3.dp))
                    Text(t.label, fontSize = 11.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium, color = if (sel) c.accent else c.muted)
                }
            }
        }
    }
}

@Composable
internal fun Welcome(onDone: () -> Unit) {
    val c = Ns.c
    val haptics = LocalHapticFeedback.current
    val settings by Shield.settings.state.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val totalSteps = 3

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Step progress dots + Skip button
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(totalSteps) { i ->
                    Box(
                        Modifier.height(6.dp).width(if (i == step) 26.dp else 8.dp)
                            .clip(CircleShape).background(if (i <= step) c.accent else c.surface2),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDone()
            }) { Text("Skip", color = c.muted) }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (step) {
                0 -> {
                    Spacer(Modifier.height(14.dp))
                    OzviaMark(74.dp, glow = 1f)
                    Spacer(Modifier.height(14.dp))
                    Wordmark(30)
                    Spacer(Modifier.height(6.dp))
                    Text("Get past network filters right on your phone.", style = MaterialTheme.typography.bodyLarge, color = c.muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(22.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        WelcomePoint(NsIcons.Split, "Passes ISP filters locally", "Adjusts how connections open so filters can't block sites — no remote server needed.")
                        WelcomePoint(NsIcons.Lock, "Encrypted DNS & ad blocking", "Keeps your site lookups encrypted and optionally blocks ads and trackers on this phone.")
                        WelcomePoint(NsIcons.Key, "Optional WireGuard VPN", "Bring your own WireGuard .conf file from your home PC or trusted provider any time.")
                        WelcomePoint(NsIcons.Heart, "Free, no ads, no account", "Everything runs locally. Home cloud backup to your own PC is completely optional.")
                    }
                    Spacer(Modifier.height(18.dp))
                    NoticeCard(
                        NsIcons.Info,
                        "Honest privacy note",
                        "Bypass does not hide your IP address. VPN uses your own server. Neither mode makes you anonymous.",
                        c.accent,
                    )
                }

                1 -> {
                    Spacer(Modifier.height(10.dp))
                    IconBadge(NsIcons.Globe, size = 54)
                    Spacer(Modifier.height(14.dp))
                    Text("Quick setup", style = MaterialTheme.typography.headlineMedium, color = c.text)
                    Spacer(Modifier.height(4.dp))
                    Text("Pick your Wi-Fi provider and encrypted DNS. You can change these anytime.", style = MaterialTheme.typography.bodyMedium, color = c.muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))

                    NsCard(Modifier.fillMaxWidth()) {
                        Text("Wi-Fi provider (optional)", style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text("Ozvia remembers the best bypass style for each network.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Isp.names.forEach { name ->
                                val picked = settings.wifiIsp == name
                                Box(
                                    Modifier.clip(RoundedCornerShape(12.dp))
                                        .background(if (picked) c.accent.copy(alpha = 0.16f) else c.surface2)
                                        .border(1.dp, if (picked) c.accent else c.outline, RoundedCornerShape(12.dp))
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            Isp.chooseWifi(if (picked) "" else name)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text(name, style = MaterialTheme.typography.labelLarge, color = if (picked) c.accent else c.text)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    NsCard(Modifier.fillMaxWidth()) {
                        Text("Encrypted DNS", style = MaterialTheme.typography.titleMedium, color = c.text)
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DnsProvider.builtIn.take(3).forEach { p ->
                                ChoiceCard(p.name, p.note, settings.resolver.providerId == p.id) {
                                    Shield.settings.update { it.copy(resolver = it.resolver.copy(providerId = p.id)) }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        ToggleRow("Block ads & trackers", "Runs locally via DNS", settings.adBlock, NsIcons.Block) { v ->
                            Shield.settings.update { it.copy(adBlock = v) }
                        }
                    }
                }

                else -> {
                    Spacer(Modifier.height(16.dp))
                    IconBadge(NsIcons.ShieldCheck, size = 60)
                    Spacer(Modifier.height(16.dp))
                    Text("Ready to connect", style = MaterialTheme.typography.headlineMedium, color = c.text)
                    Spacer(Modifier.height(6.dp))
                    Text("Two quick Android tips before your first tap on Home:", style = MaterialTheme.typography.bodyMedium, color = c.muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(20.dp))
                    NsCard(Modifier.fillMaxWidth()) {
                        WelcomePoint(NsIcons.Key, "1. Allow Android's VPN prompt", "Bypass uses Android's built-in local VPN slot so traffic can be adjusted on this phone without leaving your device.")
                        Spacer(Modifier.height(14.dp))
                        WelcomePoint(NsIcons.Lock, "2. Check Android Private DNS", "Keep Android Settings → Private DNS on Off or Automatic so it doesn't override Ozvia's encrypted DNS.")
                        Spacer(Modifier.height(14.dp))
                        WelcomePoint(NsIcons.Info, "3. Clear expectations", "Bypass keeps your normal IP address and never claims anonymity. Switch to VPN mode any time if you have your own WireGuard server.")
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) {
                GhostButton("Back", NsIcons.Back, Modifier.weight(1f), color = c.muted) { step-- }
            }
            PrimaryButton(
                text = if (step < totalSteps - 1) "Continue" else "Start using Ozvia",
                icon = if (step < totalSteps - 1) null else NsIcons.Check,
                modifier = Modifier.weight(if (step > 0) 1.6f else 1f),
            ) {
                if (step < totalSteps - 1) step++ else onDone()
            }
        }
    }
}

@Composable
private fun WelcomePoint(icon: ImageVector, title: String, body: String) {
    val c = Ns.c
    Row(verticalAlignment = Alignment.Top) {
        IconBadge(icon)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(body, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
    }
}
