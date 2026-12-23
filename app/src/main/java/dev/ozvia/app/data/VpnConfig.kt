package dev.ozvia.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.wireguard.config.BadConfigException
import com.wireguard.config.Config
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the screens may show. The private key never leaves [VpnConfig]. */
data class VpnInfo(
    val name: String,
    val server: String,
    val address: String,
    val dns: String,
    /** Whether all internet traffic goes through the server, or only some addresses. */
    val everything: Boolean,
    val added: Long,
)

/**
 * The user's own WireGuard configuration, for VPN mode. The file holds a private key, so it is stored
 * encrypted with a key kept in Android's keystore, and it is never synced to a home cloud or logged.
 */
object VpnConfig {
    private const val ALIAS = "ozvia-vpn"
    private const val MAX = 64 * 1024
    private lateinit var file: File
    private val _info = MutableStateFlow<VpnInfo?>(null)
    val info: StateFlow<VpnInfo?> = _info

    /** Replaced in unit tests, which have no Android keystore. */
    internal var key: () -> SecretKey = ::keystoreKey

    /** [again] is for tests, where every test has its own app folder. */
    fun init(context: Context, again: Boolean = false) {
        if (::file.isInitialized && !again) return
        file = File(context.applicationContext.noBackupFilesDir, "vpn.bin")
        reload()
    }

    internal fun reload() {
        _info.value = runCatching { read()?.let { (name, text) -> describe(name, parse(text), file.lastModified()) } }.getOrNull()
    }

    /** Saves a WireGuard file. Returns null when it worked, or what is wrong with it. */
    fun import(text: String, fileName: String?): String? {
        if (text.isBlank()) return "Nothing to import."
        if (text.length > MAX) return "This file is too big for a WireGuard config."
        val config = try { parse(text) } catch (e: BadConfigException) { return explain(e) } catch (_: Exception) { return "This isn't a WireGuard config." }
        if (config.`interface`.addresses.isEmpty()) return "The config has no Address line."
        if (config.peers.none { it.endpoint.isPresent }) return "The config has no server (Endpoint)."
        val name = fileName?.substringAfterLast('/')?.removeSuffix(".conf")?.filter { it.isLetterOrDigit() || it in " ._-" }?.trim()?.take(30)
            ?.ifEmpty { null } ?: "My server"
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            val data = cipher.doFinal("$name\n$text".toByteArray())
            val part = File(file.path + ".part")
            part.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + data)
            if (!part.renameTo(file)) { part.delete(); return "Could not save the config on this phone." }
            _info.value = describe(name, config, System.currentTimeMillis())
            null
        } catch (e: Exception) { "Could not save the config on this phone (${e.javaClass.simpleName})." }
    }

    fun load(): Config? = runCatching { read()?.let { parse(it.second) } }.getOrNull()

    fun remove() {
        file.delete()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
        _info.value = null
    }

    private fun parse(text: String): Config = Config.parse(text.removePrefix("\uFEFF").reader().buffered())

    private fun read(): Pair<String, String>? {
        if (!file.exists()) return null
        val b = file.readBytes()
        val iv = b[0].toInt()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 1, iv)) }
        val text = String(cipher.doFinal(b, 1 + iv, b.size - 1 - iv))
        return text.substringBefore('\n') to text.substringAfter('\n')
    }

    private fun describe(name: String, c: Config, added: Long) = VpnInfo(
        name,
        server = c.peers.firstNotNullOf { it.endpoint.orElse(null) }.let { if (':' in it.host) "[${it.host}]:${it.port}" else "${it.host}:${it.port}" },
        address = c.`interface`.addresses.joinToString { it.address.hostAddress.orEmpty() },
        dns = c.`interface`.dnsServers.joinToString { it.hostAddress.orEmpty() },
        everything = c.peers.any { p -> p.allowedIps.any { it.mask == 0 } },
        added = added,
    )

    /** Never includes the offending text for keys: it could end up in a screenshot. */
    private fun explain(e: BadConfigException): String {
        val where = e.location.getName()
        return when (e.reason) {
            BadConfigException.Reason.INVALID_KEY -> "$where is not a valid key."
            BadConfigException.Reason.MISSING_SECTION -> "The [${if (e.section == BadConfigException.Section.CONFIG) "Interface" else e.section.getName()}] part is missing."
            BadConfigException.Reason.MISSING_ATTRIBUTE -> "$where is missing."
            BadConfigException.Reason.UNKNOWN_ATTRIBUTE -> "Android can't use the line \"${e.text?.toString()?.substringBefore('=')?.trim()?.take(30)}\". Remove it and try again."
            BadConfigException.Reason.UNKNOWN_SECTION -> "This isn't a WireGuard config."
            BadConfigException.Reason.SYNTAX_ERROR -> "This isn't a WireGuard config."
            else -> "$where has a value WireGuard can't use."
        }
    }

    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
            )
            generateKey()
        }
    }
}
