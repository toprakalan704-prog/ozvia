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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.ui.AppsScreen
import dev.ozvia.app.ui.HomeScreen
import dev.ozvia.app.ui.IconBadge
import dev.ozvia.app.ui.IntroSplash
import dev.ozvia.app.ui.LogsScreen
import dev.ozvia.app.ui.NexTheme
import dev.ozvia.app.ui.Ns
import dev.ozvia.app.ui.NsIcons
import dev.ozvia.app.ui.PrimaryButton
import dev.ozvia.app.ui.SettingsScreen
import dev.ozvia.app.ui.OzviaMark
import dev.ozvia.app.ui.ShieldScreen
import dev.ozvia.app.ui.Wordmark
import dev.ozvia.app.vpn.OzviaVpnService

class MainActivity : ComponentActivity() {
    companion object { const val EXTRA_CONNECT = "connect" }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) startService()
        else {
            Shield.setState(Status.OFF, "VPN permission was not granted")
            Shield.log(1, "VPN permission declined")
        }
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { connectAfterPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Shield.init(this)
        val coldStart = savedInstanceState == null
        if (intent?.getBooleanExtra(EXTRA_CONNECT, false) == true) connect()
        setContent {
            val settings by Shield.settings.state.collectAsState()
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
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("askedNotif", false)
        ) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedNotif", true).apply()
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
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
    Tab("Home", NsIcons.Home), Tab("Bypass", NsIcons.Shield), Tab("Apps", NsIcons.Apps), Tab("Settings", NsIcons.Tune),
)

@Composable
internal fun AppShell(onToggle: () -> Unit, initialTab: Int = 0, openLogs: Boolean = false) {
    val c = Ns.c
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, tabs.lastIndex)) }
    var logsOpen by rememberSaveable { mutableStateOf(openLogs) }
    BackHandler(enabled = logsOpen) { logsOpen = false }
    BackHandler(enabled = !logsOpen && tab != 0) { tab = 0 }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.weight(1f).statusBarsPadding()) {
            AnimatedContent(if (logsOpen) -1 else tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { t ->
                when (t) {
                    -1 -> LogsScreen(onBack = { logsOpen = false })
                    0 -> HomeScreen(onToggle, onOpenBypass = { tab = 1 }, onOpenLogs = { logsOpen = true })
                    1 -> ShieldScreen()
                    2 -> AppsScreen()
                    else -> SettingsScreen(onOpenLogs = { logsOpen = true })
                }
            }
        }
        HorizontalDivider(color = c.outline, thickness = 1.dp)
        Row(Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp)) {
            tabs.forEachIndexed { i, t ->
                val sel = i == tab && !logsOpen || (logsOpen && i == tabs.lastIndex)
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { logsOpen = false; tab = i }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(if (sel) c.accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent).padding(horizontal = 20.dp, vertical = 5.dp),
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
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(30.dp))
        OzviaMark(84.dp, glow = 1f)
        Spacer(Modifier.height(18.dp))
        Wordmark(32)
        Spacer(Modifier.height(8.dp))
        Text("Get past network filters. Free, on your phone.", style = MaterialTheme.typography.bodyLarge, color = c.muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(34.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            WelcomePoint(NsIcons.Split, "Gets past filters", "Reshapes traffic so filters can't see which site you open.")
            WelcomePoint(NsIcons.Lock, "Private DNS", "Lookups are encrypted. Ads and trackers are blocked.")
            WelcomePoint(NsIcons.ShieldCheck, "Stays on your phone", "Android calls it a VPN, but nothing goes to our servers.")
            WelcomePoint(NsIcons.Heart, "Free for good", "No ads, no subscriptions, no account.")
        }
        Spacer(Modifier.height(34.dp))
        PrimaryButton("Get started", null, Modifier.fillMaxWidth(), onClick = onDone)
        Spacer(Modifier.height(10.dp))
        Text("Android will ask to allow a VPN on first connect.", style = MaterialTheme.typography.bodySmall, color = c.muted, textAlign = TextAlign.Center)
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
