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
        Cloud.open.value = false
        Cloud.setState(CloudState())
    }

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
        Shield.setState(Status.ON)
        Shield.setLive(busyLive())
        render("04-home-on") { AppShell({}) }
    }

    @Test fun homeOnLight() {
        Shield.setState(Status.ON)
        Shield.setLive(busyLive())
        render("05-home-on-light", ThemeMode.LIGHT) { AppShell({}) }
    }

    @Test fun shieldStrategy() = render("06-shield-strategy") { AppShell({}, initialTab = 1) }

    @Test fun shieldDns() = render("07-shield-dns") { Box(Modifier.statusBarsPadding()) { ShieldScreen(initialTab = 1) } }

    @Test fun homeError() {
        Shield.setState(Status.ERROR, "Android did not allow the VPN. Open Ozvia and connect again.")
        render("12-home-error") { AppShell({}) }
    }

    @Test fun apps() = render("08-apps") { AppShell({}, initialTab = 2) }

    @Test fun logs() {
        Shield.log(0, "Shield on · Record + Split · Cloudflare DoH")
        Shield.log(0, "Finder: Off 1/4, Record + Split 4/4, Split 4/4, Record 3/4 · best Record + Split")
        Shield.log(1, "VPN permission declined")
        Shield.log(0, "Network changed, DNS connections refreshed")
        Shield.log(2, "DNS lookup failed: Timed out")
        render("09-logs") { AppShell({}, initialTab = 3, openLogs = true) }
    }

    @Test fun settings() = render("10-settings") { AppShell({}, initialTab = 3) }

    @Test fun settingsLight() = render("11-settings-light", ThemeMode.LIGHT) { AppShell({}, initialTab = 3) }

    private fun cloud(name: String, state: CloudState, theme: ThemeMode = ThemeMode.DARK) {
        Cloud.setState(state); Cloud.open.value = true
        render(name, theme) { AppShell({}, initialTab = 3) }
    }

    private val pcs = listOf("https://pc.example.com", "https://laptop.example.com")

    @Test fun cloudEmpty() = cloud("13-cloud-empty", CloudState())

    @Test fun cloudSignIn() = cloud("14-cloud-sign-in", CloudState(pcs, mapOf(pcs[0] to "ggeez", pcs[1] to "saygax67"), setOf("google", "microsoft", "email"), message = "2 of 2 servers online"))

    @Test fun cloudSignedIn() = cloud("15-cloud-signed-in", CloudState(pcs, email = "me@example.com", message = "Saved to 2 of 2 servers"), ThemeMode.LIGHT)

}
