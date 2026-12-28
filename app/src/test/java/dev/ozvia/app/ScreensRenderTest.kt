package dev.ozvia.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.ozvia.app.data.Cloud
import dev.ozvia.app.data.CloudState
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.LiveStats
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.ThemeMode
import dev.ozvia.app.ui.ShieldScreen
import androidx.compose.foundation.layout.statusBarsPadding
import dev.ozvia.app.ui.NexTheme
import dev.ozvia.app.ui.Ns
import dev.ozvia.app.ui.SplashFrame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.sin

/** Renders every screen to docs/screens so the design can be reviewed without a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensRenderTest {

    @Before fun setUp() {
        dev.ozvia.app.ui.Motion.enabled = false
        Shield.init(RuntimeEnvironment.getApplication())
        Shield.settings.reset()
        Shield.clearLogs()
        Shield.setState(Status.OFF)
        Shield.setLive(LiveStats())
        Shield.handshake.value = 0
        Cloud.open.value = false
        Cloud.setState(CloudState())
        dev.ozvia.app.data.VpnConfig.key = { javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        dev.ozvia.app.data.VpnConfig.init(RuntimeEnvironment.getApplication(), again = true)
        dev.ozvia.app.data.VpnConfig.remove()
        Isp.onNetwork(Isp.Link.WIFI, "")
        dev.ozvia.app.ui.AppsDirectoryCache.clear()
    }

    /** On for a while already, so the timer matches the data shown. */
    private fun on() {
        Shield.setState(Status.ON)
        Shield::class.java.getDeclaredField("_state").apply { isAccessible = true }.let {
            @Suppress("UNCHECKED_CAST")
            (it.get(Shield) as kotlinx.coroutines.flow.MutableStateFlow<dev.ozvia.app.data.TunnelState>).value =
                dev.ozvia.app.data.TunnelState(Status.ON, System.currentTimeMillis() - 4_360_000)
        }
    }

    private fun vpn() { check(dev.ozvia.app.data.VpnConfig.import(sampleVpn(), "Home PC.conf") == null); Shield.settings.update { it.copy(vpn = true) } }

    private fun busyLive(): LiveStats {
        val down = List(LiveStats.HISTORY) { i -> (900_000 + 650_000 * sin(i / 5.0) + (i % 7) * 90_000).toLong().coerceAtLeast(40_000) }
        val up = List(LiveStats.HISTORY) { i -> (120_000 + 60_000 * sin(i / 3.0 + 1)).toLong().coerceAtLeast(5_000) }
        return LiveStats(
            upBps = up.last(), downBps = down.last(), up = 134_600_000, down = 2_536_000_000,
            tcpActive = 37, tcpTotal = 812, udpActive = 4, dnsQueries = 1204, dnsEncrypted = 911, dnsCached = 268, dnsBlocked = 143,
            desync = 655, quicBlocked = 52, downHistory = down, upHistory = up,
        )
    }

    private fun render(name: String, theme: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            NexTheme(theme) { Box(Modifier.fillMaxSize().background(Ns.c.bg)) { content() } }
        }
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800)) }
        val root = controller.get().findViewById<View>(android.R.id.content)
        snapshot(root, File(System.getProperty("renders.dir"), "$name.png"))
        controller.pause().stop().destroy()
    }

    // Draws the view tree into a bitmap with Robolectric's native graphics and saves a PNG.
    // (Replaces Roborazzi, whose capture path goes through Espresso, which doesn't support Android 17 yet.)
    private fun snapshot(view: View, out: File) {
        check(view.width > 0 && view.height > 0) { "view not laid out" }
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        out.parentFile?.mkdirs()
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    @Test fun splash() = render("01-splash") { SplashFrame(0f, 1f, 1f, 1f) }

    @Test fun welcome() = render("02-welcome") { Welcome {} }

    @Test fun homeOff() = render("03-home-off") { AppShell({}) }

    @Test fun homeOn() {
        Isp.chooseWifi("TurkNet"); on()
        Shield.setLive(busyLive())
        render("04-home-on") { AppShell({}) }
    }

    /** A Galaxy S25 FE with larger text. */
    @Test @Config(sdk = [37], qualifiers = "w384dp-h832dp-xxhdpi", fontScale = 1.3f) fun homeOnBigText() {
        on(); Shield.setLive(busyLive())
        render("20-home-big-text") { AppShell({}) }
    }

    @Test @Config(sdk = [37], qualifiers = "w384dp-h832dp-xxhdpi", fontScale = 1.6f) fun homeOnBiggestText() {
        on(); Shield.setLive(busyLive())
        render("21-home-biggest-text") { AppShell({}) }
    }

    @Test @Config(sdk = [37], qualifiers = "w384dp-h832dp-xxhdpi", fontScale = 1.3f) fun shieldBigText() =
        render("22-bypass-big-text") { AppShell({}, initialTab = 1) }

    @Test fun homeVpn() {
        vpn(); on(); Shield.setLive(busyLive()); Shield.handshake.value = System.currentTimeMillis() - 42_000
        render("16-home-vpn") { AppShell({}) }
    }

    @Test fun homeVpnWaiting() { vpn(); Shield.setState(Status.ON); Shield.handshake.value = 0; render("17-home-vpn-waiting", ThemeMode.LIGHT) { AppShell({}) } }

    @Test fun vpnEmpty() = render("18-vpn-empty") { AppShell({}, initialTab = 2) }

    @Test fun vpnAdded() { vpn(); render("19-vpn-added", ThemeMode.LIGHT) { AppShell({}, initialTab = 2) } }

    @Test fun homeOnLight() {
        Shield.setState(Status.ON)
        Shield.setLive(busyLive())
        render("05-home-on-light", ThemeMode.LIGHT) { AppShell({}) }
    }

    @Test fun shieldStrategy() = run { Isp.onNetwork(Isp.Link.WIFI, "Turkcell"); Isp.chooseWifi("TurkNet"); render("06-shield-strategy") { AppShell({}, initialTab = 1) } }

    @Test fun shieldDns() = render("07-shield-dns") { Box(Modifier.statusBarsPadding()) { ShieldScreen(initialTab = 1) } }

    @Test fun homeError() {
        Shield.setState(Status.ERROR, "Android did not allow the VPN. Open Ozvia and connect again.")
        render("12-home-error") { AppShell({}) }
    }

    @Test fun apps() {
        dev.ozvia.app.ui.AppsDirectoryCache.overrideForTests = listOf(
            dev.ozvia.app.ui.AppEntry("com.android.chrome", "Chrome", false),
            dev.ozvia.app.ui.AppEntry("com.discord", "Discord", false),
            dev.ozvia.app.ui.AppEntry("com.google.android.youtube", "YouTube", false),
            dev.ozvia.app.ui.AppEntry("com.spotify.music", "Spotify", false),
            dev.ozvia.app.ui.AppEntry("com.whatsapp", "WhatsApp", false),
            dev.ozvia.app.ui.AppEntry("com.android.settings", "Settings", true),
        )
        Shield.settings.update { it.copy(apps = setOf("com.whatsapp")) }
        render("08-apps") { AppShell({}, initialTab = 3) }
    }

    @Test fun logs() {
        Shield.log(0, "Shield on · Record + Split · Cloudflare DoH")
        Shield.log(0, "Finder: Off 1/4, Record + Split 4/4, Split 4/4, Record 3/4 · best Record + Split")
        Shield.log(1, "VPN permission declined")
        Shield.log(0, "Network changed, DNS connections refreshed")
        Shield.log(2, "DNS lookup failed: Timed out")
        render("09-logs") { AppShell({}, initialTab = 4, openLogs = true) }
    }

    @Test fun settings() = render("10-settings") { AppShell({}, initialTab = 4) }

    @Test fun settingsLight() = render("11-settings-light", ThemeMode.LIGHT) { AppShell({}, initialTab = 4) }

    private fun cloud(name: String, state: CloudState, theme: ThemeMode = ThemeMode.DARK) {
        Cloud.setState(state); Cloud.open.value = true
        render(name, theme) { AppShell({}, initialTab = 4) }
    }

    private val pcs = listOf("https://pc.example.com", "https://laptop.example.com")

    @Test fun cloudEmpty() = cloud("13-cloud-empty", CloudState())

    @Test fun cloudSignIn() = cloud("14-cloud-sign-in", CloudState(pcs, mapOf(pcs[0] to "Main PC", pcs[1] to "Laptop"), setOf("google", "microsoft", "email"), message = "2 of 2 servers online"))

    @Test fun cloudSignedIn() = cloud("15-cloud-signed-in", CloudState(pcs, email = "me@example.com", message = "Saved to 2 of 2 servers"), ThemeMode.LIGHT)

}
