package dev.ozvia.app.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import dev.ozvia.app.engine.DesyncMethod
import dev.ozvia.app.engine.DnsProtocol
import dev.ozvia.app.engine.SplitPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

data class CloudState(
    val servers: List<String> = emptyList(),
    /** Computer name of each server that answered the last check. Empty until a check is done. */
    val online: Map<String, String> = emptyMap(),
    val signIn: Set<String> = emptySet(),
    val email: String? = null,
    val codeSentTo: String? = null,
    val lastSync: Long = 0L,
    val busy: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

/**
 * Optional sync with Ozvia Cloud, a small server people run on their own PCs (see /cloud).
 * Nothing here runs or connects anywhere until the user enters a server address.
 */
object Cloud {
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CloudState())
    val state: StateFlow<CloudState> = _state

    /** Whether the My cloud page is open. Lives here so a finished browser sign-in can bring it back. */
    val open = MutableStateFlow(false)

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("ozvia_cloud", Context.MODE_PRIVATE)
        _state.value = CloudState(
            servers = parseServers(prefs.getString("servers", "")!!),
            email = prefs.getString("email", null),
            lastSync = prefs.getLong("lastSync", 0),
        )
    }

    /** One https address per line. Plain http is refused: it would show the login to anyone on the network. */
    fun parseServers(text: String): List<String> = text.lines().mapNotNull { raw ->
        val s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return@mapNotNull null
        val u = runCatching { URI(if ("://" in s) s else "https://$s") }.getOrNull()
        if (u?.scheme != "https" || u.host.isNullOrEmpty() || u.userInfo != null) null
        else "https://${u.host.lowercase()}" + if (u.port > 0) ":${u.port}" else ""
    }.distinct().take(4)

    fun connect(text: String) = job {
        val list = parseServers(text)
        if (list.isEmpty()) throw IOException("Enter an https:// address")
        // A login belongs to the servers it was made on. Never send it to a different one.
        if (list.toSet() != _state.value.servers.toSet()) signOutLocal()
        prefs.edit().putString("servers", list.joinToString("\n")).apply()
        _state.update { it.copy(servers = list, online = emptyMap(), signIn = emptySet()) }
        val up = list.associateWith { s -> runCatching { call(s, "GET", "/health") }.getOrNull() }.filterValues { it != null }
        if (up.isEmpty()) throw IOException("No server answered. Is Ozvia Cloud running on your PC?")
        val ways = up.values.flatMap { h -> h!!.optJSONArray("signIn")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList() }.toSet()
        val names = up.mapValues { (s, h) -> h!!.optString("name").take(40).ifEmpty { s.removePrefix("https://") } }
        _state.update { it.copy(online = names, signIn = ways) }
        "${up.size} of ${list.size} servers online"
    }

    fun sendCode(email: String) = job {
        val to = email.trim()
        // The code only exists on the server that made it, so remember which one that was.
        val server = firstOnline("email") { call(it, "POST", "/auth/email/start", JSONObject().put("email", to)) }
        prefs.edit().putString("codeServer", server).apply()
        _state.update { it.copy(codeSentTo = to) }
        "If $to is invited, a code is on its way"
    }

    fun verifyCode(code: String) = job {
        val server = prefs.getString("codeServer", null) ?: throw IOException("Ask for a new code")
        signedIn(call(server, "POST", "/auth/email/verify", JSONObject().put("email", _state.value.codeSentTo).put("code", code.trim())))
    }

    fun cancelCode() = _state.update { it.copy(codeSentTo = null, message = null) }

    /** Opens Google or Microsoft in the browser. The password never passes through Ozvia. */
    fun startBrowser(context: Context, provider: String) = job {
        val server = firstOnline(provider) { }
        val verifier = b64(ByteArray(32).also { SecureRandom().nextBytes(it) })
        prefs.edit().putString("verifier", verifier).putString("loginServer", server).apply()
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$server/auth/$provider/start?challenge=$challenge")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "Finish signing in in your browser"
    }

    /** Handles ozvia://login. Any app can send this link, so it only counts for a login started here. */
    fun finishBrowser(uri: Uri?): Boolean {
        if (uri?.scheme != "ozvia" || uri.host != "login") return false
        val verifier = prefs.getString("verifier", null) ?: return true
        val server = prefs.getString("loginServer", null) ?: return true
        open.value = true
        job {
            uri.getQueryParameter("error")?.let { throw IOException(it.take(120)) }
            val code = uri.getQueryParameter("code") ?: throw IOException("Sign-in was cancelled")
            val answer = call(server, "POST", "/auth/app", JSONObject().put("code", code).put("verifier", verifier))
            prefs.edit().remove("verifier").remove("loginServer").apply()
            signedIn(answer)
        }
        return true
    }

    /** Saves to every server that is on, one version above the newest copy any of them has. */
    fun save() = job {
        val found = readAll()
        val version = found.values.maxOf { it.optLong("version") } + 1
        val body = JSONObject().put("version", version).put("data", export(Shield.settings.value))
        val saved = found.keys.count { s -> runCatching { call(s, "PUT", "/sync", body, auth = true) }.isSuccess }
        if (saved == 0) throw IOException("Could not save. Try again.")
        synced()
        "Saved to $saved of ${_state.value.servers.size} servers"
    }

    fun restore() = job {
        val newest = readAll().values.maxBy { it.optLong("version") }
        val data = newest.optJSONObject("data") ?: throw IOException("Nothing saved yet")
        Shield.settings.update { import(it, data) }
        synced()
        "Settings restored"
    }

    fun deleteData() = job {
        val list = _state.value.servers
        val done = list.count { s -> runCatching { call(s, "DELETE", "/sync", auth = true) }.isSuccess }
        if (done < list.size) throw IOException("Deleted on $done of ${list.size} servers. Try again when the others are on.")
        signOutLocal()
        "Your cloud data is deleted"
    }

    fun signOut() { signOutLocal(); _state.update { it.copy(message = null) } }

    fun forget() {
        prefs.edit().clear().apply()
        _state.value = CloudState()
    }

    private fun readAll(): Map<String, JSONObject> {
        var refused: AuthException? = null
        val found = _state.value.servers.mapNotNull { s ->
            try { s to call(s, "GET", "/sync", auth = true) } catch (e: AuthException) { refused = e; null } catch (_: IOException) { null }
        }.toMap()
        if (found.isEmpty()) throw refused ?: IOException("No server answered. Is your PC on?")
        return found
    }

    private fun firstOnline(way: String, use: (String) -> Unit): String {
        var last: IOException? = null
        for (s in _state.value.servers) try {
            val ways = call(s, "GET", "/health").optJSONArray("signIn") ?: JSONArray()
            if ((0 until ways.length()).none { ways.getString(it) == way }) continue
            use(s)
            return s
        } catch (e: IOException) { last = e }
        throw last ?: IOException("This sign-in is not set up on your server")
    }

    private fun signedIn(r: JSONObject): String {
        val email = r.getString("email")
        prefs.edit().putString("token", r.getString("token")).putString("email", email).remove("codeServer").apply()
        _state.update { it.copy(email = email, codeSentTo = null) }
        return "Signed in"
    }

    private fun synced() {
        val t = System.currentTimeMillis()
        prefs.edit().putLong("lastSync", t).apply()
        _state.update { it.copy(lastSync = t) }
    }

    private fun signOutLocal() {
        prefs.edit().remove("token").remove("email").remove("lastSync").remove("verifier").remove("loginServer").remove("codeServer").apply()
        _state.update { it.copy(email = null, codeSentTo = null, lastSync = 0) }
    }

    private fun job(work: () -> String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null, isError = false) }
        scope.launch {
            val (msg, bad) = try { work() to false } catch (e: AuthException) {
                signOutIfOld(e); (e.message ?: "Sign in again") to true
            } catch (e: IOException) {
                (if (e is ServerException || e.javaClass == IOException::class.java) e.message ?: "Something went wrong" else "Could not reach your server") to true
            } catch (_: Exception) { "Something went wrong" to true }
            _state.update { it.copy(busy = false, message = msg, isError = bad) }
        }
    }

    /** The server no longer accepts our token (expired, or the invite was removed). */
    private fun signOutIfOld(e: AuthException) { if (e.usedToken) signOutLocal() }

    private open class ServerException(message: String) : IOException(message)
    private class AuthException(message: String, val usedToken: Boolean) : ServerException(message)

    private fun call(server: String, method: String, path: String, body: JSONObject? = null, auth: Boolean = false): JSONObject {
        val c = URL(server + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 5000; c.readTimeout = 10_000
            c.instanceFollowRedirects = false
            c.useCaches = false
            if (auth) c.setRequestProperty("Authorization", "Bearer " + (prefs.getString("token", null) ?: throw AuthException("Sign in first", true)))
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = c.responseCode
            val text = (if (status in 200..299) c.inputStream else c.errorStream)?.use { i -> String(i.readNBytes(MAX_ANSWER)) }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status == 401) throw AuthException(json?.optString("error").orEmpty().ifEmpty { "Sign in again" }, auth)
            if (status !in 200..299) throw ServerException(json?.optString("error").orEmpty().take(120).ifEmpty { "Server error $status" })
            return json ?: throw ServerException("That address is not an Ozvia Cloud server")
        } finally { c.disconnect() }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    /** What gets synced. The VPN config holds a private key and never leaves the phone. Site name logging, start on boot and first-run state stay per phone. */
    internal fun export(s: Settings): JSONObject = JSONObject()
        .put("preset", s.presetId)
        .put("method", s.desync.method.name).put("position", s.desync.position.name)
        .put("fixedOffset", s.desync.fixedOffset).put("chunkSize", s.desync.chunkSize).put("chunkCount", s.desync.chunkCount)
        .put("disorderTtl", s.desync.disorderTtl).put("allPorts", s.desync.allPorts)
        .put("httpHostSplit", s.desync.httpHostSplit).put("httpMixCase", s.desync.httpMixCase).put("httpRemoveSpace", s.desync.httpRemoveSpace)
        .put("dnsProvider", s.resolver.providerId).put("dnsProtocol", s.resolver.protocol.name)
        .put("customDoh", s.resolver.customDoh).put("customDot", s.resolver.customDot).put("customPlain", s.resolver.customPlain)
        .put("blockQuic", s.blockQuic).put("preferIpv4", s.preferIpv4).put("adBlock", s.adBlock)
        .put("customBlock", s.customBlock).put("allowList", s.allowList)
        .put("appMode", s.appMode.name).put("apps", JSONArray(s.apps.sorted()))
        .put("theme", s.theme.name).put("notificationSpeed", s.notificationSpeed).put("probeSites", s.probeSites)
        .put("wifiIsp", s.wifiIsp).put("ispAuto", s.ispAuto).put("ispSetups", Isp.toJson(s.ispSetups))

    /** Missing or unknown values keep what the phone already has. */
    internal fun import(s: Settings, j: JSONObject): Settings {
        fun <E : Enum<E>> enum(key: String, all: List<E>, old: E) = all.firstOrNull { it.name == j.optString(key) } ?: old
        val d = s.desync; val r = s.resolver
        return s.copy(
            presetId = j.optString("preset", s.presetId),
            desync = d.copy(
                method = enum("method", DesyncMethod.entries, d.method), position = enum("position", SplitPosition.entries, d.position),
                fixedOffset = j.optInt("fixedOffset", d.fixedOffset).coerceIn(1, 1000), chunkSize = j.optInt("chunkSize", d.chunkSize).coerceIn(1, 1000),
                chunkCount = j.optInt("chunkCount", d.chunkCount).coerceIn(1, 200), disorderTtl = j.optInt("disorderTtl", d.disorderTtl).coerceIn(1, 8),
                allPorts = j.optBoolean("allPorts", d.allPorts), httpHostSplit = j.optBoolean("httpHostSplit", d.httpHostSplit),
                httpMixCase = j.optBoolean("httpMixCase", d.httpMixCase), httpRemoveSpace = j.optBoolean("httpRemoveSpace", d.httpRemoveSpace),
            ),
            resolver = r.copy(
                providerId = j.optString("dnsProvider", r.providerId), protocol = enum("dnsProtocol", DnsProtocol.entries, r.protocol),
                customDoh = j.optString("customDoh", r.customDoh), customDot = j.optString("customDot", r.customDot), customPlain = j.optString("customPlain", r.customPlain),
            ),
            blockQuic = j.optBoolean("blockQuic", s.blockQuic), preferIpv4 = j.optBoolean("preferIpv4", s.preferIpv4), adBlock = j.optBoolean("adBlock", s.adBlock),
            customBlock = j.optString("customBlock", s.customBlock), allowList = j.optString("allowList", s.allowList),
            appMode = enum("appMode", AppMode.entries, s.appMode),
            apps = j.optJSONArray("apps")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }.toSet() } ?: s.apps,
            theme = enum("theme", ThemeMode.entries, s.theme), notificationSpeed = j.optBoolean("notificationSpeed", s.notificationSpeed),
            probeSites = j.optString("probeSites", s.probeSites),
            wifiIsp = j.optString("wifiIsp", s.wifiIsp).take(40), ispAuto = j.optBoolean("ispAuto", s.ispAuto),
            ispSetups = j.optJSONObject("ispSetups")?.let(Isp::fromJson) ?: s.ispSetups,
        )
    }

    /** For screenshot tests. */
    internal fun setState(s: CloudState) { _state.value = s }

    private const val MAX_ANSWER = 256 * 1024
}
