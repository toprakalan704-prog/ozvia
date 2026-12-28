package dev.ozvia.app

import dev.ozvia.app.data.Cloud
import dev.ozvia.app.data.CloudState
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.File
import java.nio.file.Files

/** The app's own cloud code against two real Ozvia Cloud servers, like a PC and a laptop. Needs Node. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class CloudServerTest {
    private class Server(val process: Process, val out: BufferedReader, val url: String)

    private val running = mutableListOf<Server>()

    private fun start(): Server {
        val module = File("../cloud/server.mjs").canonicalFile.toURI()
        val dir = Files.createTempDirectory("ozvia-cloud").toString().replace("\\", "/")
        // Emails are printed instead of sent.
        val js = """
            import { createServer } from "$module";
            const cfg = { secret: "s".repeat(32), invited: ["me@example.com"], email: { resendKey: "x" }, dataDir: "$dir" };
            const s = createServer(cfg, { sendMail: async (_, to, code) => console.log(code) });
            s.listen(0, "127.0.0.1", () => console.log(s.address().port));
        """.trimIndent()
        val script = File(dir, "start-test-server.mjs").apply { writeText(js) }
        val p = ProcessBuilder("node", script.absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val out = p.inputStream.bufferedReader()
        return Server(p, out, "http://127.0.0.1:" + out.readLine()).also { running += it }
    }

    @Before fun setUp() {
        assumeTrue(runCatching { ProcessBuilder("node", "--version").start().waitFor() == 0 }.getOrDefault(false))
        Shield.init(RuntimeEnvironment.getApplication())
        Cloud.forget()
    }

    @After fun tearDown() { running.forEach { it.process.destroyForcibly() }; Cloud.forget(); Shield.settings.update { Settings() } }

    private fun run(work: () -> Unit): CloudState {
        work()
        val end = System.currentTimeMillis() + 20_000
        while (Cloud.state.value.busy && System.currentTimeMillis() < end) Thread.sleep(20)
        return Cloud.state.value.also { assertFalse("timed out", it.busy) }
    }

    @Test fun signInSaveRestoreDeleteAcrossTwoPcs() {
        val pc = start(); val laptop = start()
        // The app only takes https addresses from users, so plain local ones are set directly here.
        Cloud.setState(CloudState(servers = listOf(pc.url, laptop.url)))

        run { Cloud.sendCode("me@example.com") }.let { assertFalse(it.message, it.isError) }
        val code = pc.out.readLine()
        run { Cloud.verifyCode(if (code == "000000") "000001" else "000000") }.let { assertTrue(it.isError); assertNull(it.email) }
        assertEquals("me@example.com", run { Cloud.verifyCode(code) }.email)

        Shield.settings.update { it.copy(theme = ThemeMode.LIGHT, customBlock = "first.example") }
        assertEquals("Saved to 2 of 2 servers", run { Cloud.save() }.message)

        // Laptop off: the newer save only reaches the PC.
        laptop.process.destroyForcibly().waitFor()
        Shield.settings.update { it.copy(customBlock = "second.example") }
        assertEquals("Saved to 1 of 2 servers", run { Cloud.save() }.message)

        Shield.settings.update { Settings() }
        assertEquals("Settings restored", run { Cloud.restore() }.message)
        assertEquals("second.example", Shield.settings.value.customBlock)
        assertEquals(ThemeMode.LIGHT, Shield.settings.value.theme)

        // A copy is still on the laptop, so this must not claim everything is gone.
        assertTrue(run { Cloud.deleteData() }.isError)

        // Everything off: a clear error, still signed in, and settings untouched.
        pc.process.destroyForcibly().waitFor()
        run { Cloud.restore() }.let { assertTrue(it.isError); assertEquals("me@example.com", it.email) }
        assertEquals("second.example", Shield.settings.value.customBlock)
    }

    @Test fun strangersCannotSignIn() {
        Cloud.setState(CloudState(servers = listOf(start().url)))
        run { Cloud.sendCode("stranger@example.com") }
        assertTrue(run { Cloud.verifyCode("123456") }.isError)
        assertNull(Cloud.state.value.email)
    }
}
