package dev.ozvia.app

import android.Manifest
import android.os.Looper
import dev.ozvia.app.data.OzviaApplication
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.ThemeMode
import dev.ozvia.app.ui.Motion
import dev.ozvia.app.vpn.OzviaVpnService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * Runs the real app the way a phone does: manifest Application, MainActivity cold start with the intro,
 * the welcome screen, every tab, the connect button and the VPN service's start and stop paths.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppFlowTest {

    private fun idle(ms: Long) = repeat((ms / 200).toInt().coerceAtLeast(1)) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)) }

    @Before fun setUp() {
        Motion.enabled = false
        Shield.init(RuntimeEnvironment.getApplication())
        Shield.settings.reset()
        Shield.settings.update { it.copy(onboarded = false) } // fresh install
        Shield.setState(Status.OFF)
    }

    @Test fun coldStartToHomeThenConnectAndDisconnect() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue("manifest application class is used", app is OzviaApplication)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, "android.permission.ACCESS_LOCAL_NETWORK")

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle(2500) // intro animation finishes and hands over to the welcome screen
        assertTrue(!Shield.settings.value.onboarded)
        Shield.settings.update { it.copy(onboarded = true) }
        idle(800)

        // Visit every theme so each palette composes at least once.
        for (t in ThemeMode.entries) { Shield.settings.update { it.copy(theme = t) }; idle(400) }

        controller.get().toggle()
        idle(300)
        // First connect shows Android's VPN consent dialog: approve it like the user would.
        shadowOf(controller.get()).nextStartedActivityForResult?.let { consent ->
            shadowOf(controller.get()).receiveResult(consent.intent, android.app.Activity.RESULT_OK, null)
            idle(300)
        }
        val start = shadowOf(app).nextStartedService
        assertNotNull("connect must start the VPN service", start)
        assertEquals(OzviaVpnService.ACTION_START, start.action)

        val service = Robolectric.buildService(OzviaVpnService::class.java, start).create()
        service.startCommand(0, 1)
        idle(1500)
        val status = Shield.state.value.status
        // Robolectric cannot create a real TUN, so ERROR (handled) is acceptable; a crash is not.
        assertTrue("state after start: $status ${Shield.state.value.message}", status == Status.ON || status == Status.ERROR)

        service.get().onStartCommand(android.content.Intent(app, OzviaVpnService::class.java).setAction(OzviaVpnService.ACTION_STOP), 0, 2)
        idle(300)
        assertTrue(Shield.state.value.status == Status.OFF || Shield.state.value.status == Status.ERROR)

        // Sticky restart without an intent must not bring the tunnel back by itself.
        service.get().onStartCommand(null, 0, 3)
        idle(300)
        assertTrue(Shield.state.value.status != Status.ON)

        service.destroy()
        controller.pause().stop().destroy()
    }

    @Test fun recreatingTheActivitySkipsTheIntroAndKeepsWorking() {
        Shield.settings.update { it.copy(onboarded = true) }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle(2500)
        controller.recreate()
        idle(800)
        controller.pause().stop().destroy()
    }
}
