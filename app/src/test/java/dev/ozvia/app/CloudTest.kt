package dev.ozvia.app

import android.net.Uri
import dev.ozvia.app.data.AppMode
import dev.ozvia.app.data.Cloud
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.ThemeMode
import dev.ozvia.app.engine.DesyncConfig
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.DnsProtocol
import dev.ozvia.app.engine.ResolverConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class CloudTest {
    @Before fun setUp() { Shield.init(RuntimeEnvironment.getApplication()); Cloud.forget(); Cloud.open.value = false }

    @Test fun onlyHttpsServersAreAccepted() {
        assertEquals(
            listOf("https://pc.example.com", "https://laptop.example.com:8443"),
            Cloud.parseServers(" PC.example.com/ \nhttps://laptop.example.com:8443/x\nhttp://plain.example.com\nhttps://user:pw@evil.example\nhttps://pc.example.com\n\nnot a url"),
        )
    }

    @Test fun settingsSurviveARoundTrip() {
        val s = Settings(
            presetId = "strong", desync = DesyncConfig(DesyncMethod.DISORDER, httpMixCase = true), resolver = ResolverConfig("quad9", DnsProtocol.DOT),
            adBlock = true, customBlock = "a.example\nb.example", appMode = AppMode.ONLY, apps = setOf("x.y", "z.w"), theme = ThemeMode.LIGHT,
        )
        assertEquals(s, Cloud.import(Settings(), JSONObject(Cloud.export(s).toString())))
    }

    @Test fun badDataKeepsWhatThePhoneHas() {
        val old = Settings(theme = ThemeMode.LIGHT, startOnBoot = true, logConnections = true, onboarded = true)
        assertEquals(old, Cloud.import(old, JSONObject("""{"theme":"NEON","method":"??","apps":"nope","startOnBoot":false,"logConnections":false}""")))
        assertEquals(8, Cloud.import(old, JSONObject("""{"disorderTtl":9999}""")).desync.disorderTtl)
    }

    @Test fun loginLinksNobodyAskedForDoNothing() {
        assertFalse(Cloud.finishBrowser(null))
        assertFalse(Cloud.finishBrowser(Uri.parse("https://example.com/login?code=x")))
        assertTrue(Cloud.finishBrowser(Uri.parse("ozvia://login?code=stolen")))
        assertFalse(Cloud.open.value)
        assertFalse(Cloud.state.value.busy)
        assertNull(Cloud.state.value.email)
    }
}
