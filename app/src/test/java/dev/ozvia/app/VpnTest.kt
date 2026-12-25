package dev.ozvia.app

import com.wireguard.android.backend.GoBackend
import com.wireguard.config.Config
import com.wireguard.crypto.KeyPair
import dev.ozvia.app.data.AppMode
import dev.ozvia.app.data.Cloud
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.VpnConfig
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.vpn.OzviaVpnService
import dev.ozvia.app.vpn.WireGuard
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as Sdk
import java.io.File
import java.lang.reflect.Modifier
import javax.crypto.spec.SecretKeySpec

/** A valid config with fresh keys. The address is from the documentation range, so nothing is ever contacted. */
internal fun sampleVpn(privateKey: String = KeyPair().privateKey.toBase64(), extra: String = "", ips: String = "0.0.0.0/0, ::/0") = """
[Interface]
PrivateKey = $privateKey
Address = 10.7.0.2/32
DNS = 1.1.1.1
$extra
[Peer]
PublicKey = ${KeyPair().publicKey.toBase64()}
AllowedIPs = $ips
Endpoint = 192.0.2.10:51820
PersistentKeepalive = 25
""".trim()

@RunWith(RobolectricTestRunner::class)
@Sdk(sdk = [37])
class VpnTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val stored get() = File(app.noBackupFilesDir, "vpn.bin")

    @Before fun setUp() {
        VpnConfig.key = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        Shield.init(app)
        VpnConfig.init(app, again = true)
        Shield.settings.reset()
        VpnConfig.remove()
        Isp.onNetwork(null, "")
    }

    @After fun tearDown() { VpnConfig.remove(); Shield.settings.reset(); Isp.onNetwork(null, "") }

    private fun parse(text: String) = Config.parse(text.reader().buffered())

    @Test fun libraryStillHasTheFunctionsOzviaCalls() {
        val m = listOf(WireGuard.turnOn, WireGuard.turnOff, WireGuard.getConfig, WireGuard.socketV4, WireGuard.socketV6)
        assertTrue(m.all { Modifier.isStatic(it.modifiers) && Modifier.isNative(it.modifiers) && it.declaringClass == GoBackend::class.java })
        assertEquals(listOf(Int::class.java, Void.TYPE, String::class.java, Int::class.java, Int::class.java), m.map { it.returnType })
    }

    @Test fun configIsStoredEncryptedAndComesBack() {
        val secret = KeyPair().privateKey.toBase64()
        assertNull(VpnConfig.import(sampleVpn(secret), "Home PC.conf"))
        val info = VpnConfig.info.value!!
        assertEquals(listOf("Home PC", "192.0.2.10:51820", "10.7.0.2", "1.1.1.1"), listOf(info.name, info.server, info.address, info.dns))
        assertTrue(info.everything)
        assertFalse("private key must not be readable in the file", String(stored.readBytes(), Charsets.ISO_8859_1).contains(secret))
        VpnConfig.reload()
        assertEquals("Home PC", VpnConfig.info.value?.name)
        assertEquals(secret, VpnConfig.load()!!.`interface`.keyPair.privateKey.toBase64())
        VpnConfig.remove()
        assertFalse(stored.exists()); assertNull(VpnConfig.load())
    }

    @Test fun damagedFileOrLostKeyMeansNoConfigInsteadOfACrash() {
        VpnConfig.import(sampleVpn(), null)
        VpnConfig.key = { SecretKeySpec(ByteArray(32) { 9 }, "AES") }
        VpnConfig.reload()
        assertNull(VpnConfig.info.value); assertNull(VpnConfig.load())
        for (bad in listOf(ByteArray(0), byteArrayOf(12, 1, 2), byteArrayOf(-5, 0, 0))) { stored.writeBytes(bad); VpnConfig.reload(); assertNull(VpnConfig.info.value) }
    }

    @Test fun badFilesAreExplainedAndNeverReplaceAGoodOne() {
        assertNull(VpnConfig.import(sampleVpn(), "good"))
        val secret = "THIS-IS-NOT-A-KEY"
        val cases = listOf("", "hello", "[Interface]\nPrivateKey = $secret", sampleVpn(extra = "PostUp = reboot"), "x".repeat(70_000),
            sampleVpn().replace(Regex("Address.*"), ""), sampleVpn().replace(Regex("Endpoint.*"), ""), sampleVpn().replace("1.1.1.1", "1.1.1.1.1/x"))
        for (text in cases) {
            val why = VpnConfig.import(text, "bad")
            assertNotNull(text.take(40), why)
            assertFalse(why!!, why.contains(secret))
        }
        assertTrue(VpnConfig.import(sampleVpn(extra = "PostUp = reboot"), null)!!.contains("PostUp"))
        assertEquals("good", VpnConfig.info.value?.name)
    }

    @Test fun trafficIsAddedUpFromAllPeers() {
        val t = WireGuard.parseTraffic("private_key=ab\npublic_key=aa\nlast_handshake_time_sec=100\ntx_bytes=5\nrx_bytes=7\npublic_key=bb\nlast_handshake_time_sec=250\ntx_bytes=1\nrx_bytes=2\n")
        assertEquals(WireGuard.Traffic(9, 6, 250_000), t)
        assertEquals(WireGuard.Traffic(0, 0, 0), WireGuard.parseTraffic(null))
    }

    @Test fun onlyOneAppListIsEverUsed() {
        val none = emptySet<String>()
        val plain = parse(sampleVpn())
        assertEquals(none to setOf("a"), WireGuard.apps(plain, Settings(apps = setOf("a", "me")), "me"))
        assertEquals(setOf("a") to none, WireGuard.apps(plain, Settings(apps = setOf("a", "me"), appMode = AppMode.ONLY), "me"))
        assertEquals(none to none, WireGuard.apps(plain, Settings(appMode = AppMode.ONLY), "me"))
        assertEquals(setOf("z") to none, WireGuard.apps(parse(sampleVpn(extra = "IncludedApplications = z")), Settings(apps = setOf("a")), "me"))
        assertEquals(none to setOf("x", "a"), WireGuard.apps(parse(sampleVpn(extra = "ExcludedApplications = x")), Settings(apps = setOf("a")), "me"))
    }

    @Test fun vpnWithoutAServerSaysSoAndStopsCleanly() {
        Shield.settings.update { it.copy(vpn = true) }
        val service = Robolectric.buildService(OzviaVpnService::class.java).create()
        service.get().onStartCommand(android.content.Intent(app, OzviaVpnService::class.java).setAction(OzviaVpnService.ACTION_START), 0, 1)
        assertEquals(Status.ERROR, Shield.state.value.status)
        assertTrue(Shield.state.value.message!!.contains("VPN tab"))
        service.destroy()
    }

    @Test fun includeOnlyWithNoAppsDoesNotStart() {
        Shield.settings.update { it.copy(appMode = AppMode.ONLY, apps = emptySet(), vpn = false) }
        val service = Robolectric.buildService(OzviaVpnService::class.java).create()
        service.get().onStartCommand(android.content.Intent(app, OzviaVpnService::class.java).setAction(OzviaVpnService.ACTION_START), 0, 1)
        assertEquals(Status.ERROR, Shield.state.value.status)
        assertTrue(Shield.state.value.message!!.contains("Apps tab"))
        service.destroy()
    }

    @Test fun vpnStaysOnThisPhoneWhenSyncing() {
        val secret = KeyPair().privateKey.toBase64()
        VpnConfig.import(sampleVpn(secret), "Home")
        Shield.settings.update { it.copy(vpn = true) }
        val sent = Cloud.export(Shield.settings.value).toString()
        assertFalse(sent.contains(secret)); assertFalse(sent.contains("192.0.2.10")); assertFalse(sent.contains("\"vpn\""))
    }

    /* ---- ISP ---- */

    private fun pick(m: DesyncMethod) = Shield.settings.update { Isp.remember(it.copy(presetId = "custom", desync = it.desync.copy(method = m))) }
    private val method get() = Shield.settings.value.desync.method

    @Test fun eachIspKeepsItsOwnMethod() {
        Isp.onNetwork(Isp.Link.WIFI, "Carrier")
        Isp.chooseWifi("TurkNet"); pick(DesyncMethod.DISORDER)
        Isp.onNetwork(Isp.Link.MOBILE, "Carrier")
        assertEquals("a new ISP starts with the current method", DesyncMethod.DISORDER, method)
        pick(DesyncMethod.CHUNKS)
        Isp.onNetwork(Isp.Link.WIFI, "Carrier"); assertEquals(DesyncMethod.DISORDER, method)
        Isp.onNetwork(Isp.Link.MOBILE, "Carrier"); assertEquals(DesyncMethod.CHUNKS, method)
        Shield.settings.update { it.copy(ispAuto = false) }
        Isp.onNetwork(Isp.Link.WIFI, "Carrier"); assertEquals("switching is off", DesyncMethod.CHUNKS, method)
    }

    @Test fun unknownIspChangesNothing() {
        Isp.onNetwork(Isp.Link.WIFI, "")
        pick(DesyncMethod.SPLIT)
        assertTrue(Shield.settings.value.ispSetups.isEmpty())
        assertNull(Isp.key(Shield.settings.value))
    }

    @Test fun ispSetupsSurviveARoundTripAndBadData() {
        Isp.onNetwork(Isp.Link.WIFI, ""); Isp.chooseWifi("Türk Telekom"); pick(DesyncMethod.OOB)
        val s = Shield.settings.value
        dev.ozvia.app.data.SettingsStore(app).update { s }
        assertEquals(s, dev.ozvia.app.data.SettingsStore(app).value)
        assertEquals(s.ispSetups, Cloud.import(Settings(), JSONObject(Cloud.export(s).toString())).ispSetups)
        assertTrue(Isp.fromJson(JSONObject("""{"wifi:a":5,"wifi:b":{"method":"NOPE"}}""")).isEmpty())
        assertEquals(8, Isp.fromJson(JSONObject("""{"wifi:c":{"method":"OOB","ttl":999}}""")).values.single().desync.disorderTtl)
        repeat(40) { Isp.chooseWifi("isp $it"); pick(if (it % 2 == 0) DesyncMethod.SPLIT else DesyncMethod.OOB) }
        assertTrue(Shield.settings.value.ispSetups.size <= 20)
    }
}
