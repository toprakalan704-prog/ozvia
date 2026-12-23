package dev.ozvia.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import dev.ozvia.app.data.VpnConfig
import dev.ozvia.app.vpn.OzviaVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** VPN mode: the user's own WireGuard server. */
@Composable
fun VpnScreen() {
    val c = Ns.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Shield.settings.state.collectAsState()
    val info by VpnConfig.info.collectAsState()
    val state by Shield.state.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    fun add(read: () -> Pair<String, String?>?) {
        scope.launch {
            problem = withContext(Dispatchers.IO) {
                val (text, name) = runCatching(read).getOrNull() ?: return@withContext "Could not read that."
                VpnConfig.import(text, name)
            }
            if (problem == null) Shield.settings.update { it.copy(vpn = true) }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) add { readFile(ctx, uri) } }
    fun choose() = runCatching { pick.launch(arrayOf("*/*")) }.onFailure { problem = "This phone has no file picker. Paste the config instead." }
    fun paste() {
        val text = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        if (text.isNullOrBlank()) problem = "The clipboard is empty." else add { text to null }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("VPN", style = MaterialTheme.typography.headlineMedium, color = c.text)
        Text("Sends your traffic through your own WireGuard server, like your PC at home.", style = MaterialTheme.typography.bodyMedium, color = c.muted)

        problem?.let {
            VGap(12)
            NoticeCard(NsIcons.Info, "Not added", it, c.bad)
        }

        val v = info
        if (v == null) {
            VGap(14)
            NsCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(NsIcons.Key)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Add your server", style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text("Use a WireGuard .conf file from your PC or a VPN provider.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
                VGap(14)
                PrimaryButton("Choose file", NsIcons.Down, Modifier.fillMaxWidth()) { choose() }
                VGap(8)
                GhostButton("Paste from clipboard", NsIcons.Logs, Modifier.fillMaxWidth()) { paste() }
            }
        } else {
            VGap(14)
            NsCard(Modifier.fillMaxWidth(), highlight = s.vpn) {
                ToggleRow(v.name, if (s.vpn) "Home connects to this server" else "Home uses Bypass", s.vpn, NsIcons.Key) { on -> Shield.settings.update { it.copy(vpn = on) } }
                VGap(6)
                Fact("Server", v.server)
                Fact("Your address", v.address)
                Fact("DNS", v.dns.ifEmpty { "From your phone" })
                Fact("Covers", if (v.everything) "All traffic" else "Only the server's addresses")
            }
            VGap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Replace", NsIcons.Refresh, Modifier.weight(1f)) { choose() }
                GhostButton("Remove", NsIcons.Trash, Modifier.weight(1f), color = c.bad) { confirmRemove = true }
            }
        }

        SectionLabel("Good to know")
        NsCard(Modifier.fillMaxWidth()) {
            Bullet("Sites see your server's IP address, not your phone's.")
            Bullet("Whoever runs the server can see which sites you visit, so use one you trust.")
            Bullet("VPN and Bypass can't run together. Bypass methods, DNS and blocking are off while the VPN is on.")
            Bullet("The file has a private key. It's encrypted on this phone and never synced.")
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove this server?") },
        text = { Text("The config and its key are deleted from this phone. Keep the file if you want to add it again.") },
        confirmButton = {
            TextButton({
                confirmRemove = false
                if (s.vpn && state.status in listOf(Status.ON, Status.CONNECTING)) OzviaVpnService.stop(ctx)
                VpnConfig.remove()
                Shield.settings.update { it.copy(vpn = false) }
            }) { Text("Remove", color = c.bad) }
        },
        dismissButton = { TextButton({ confirmRemove = false }) { Text("Cancel") } },
        containerColor = c.surface, titleContentColor = c.text, textContentColor = c.muted,
    )
}

private fun readFile(ctx: Context, uri: Uri): Pair<String, String?>? {
    val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    // One byte over the limit is enough for VpnConfig to refuse it, however big the file is.
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readNBytes(64 * 1024 + 1) } ?: return null
    return String(bytes) to name
}

@Composable
private fun Fact(label: String, value: String) {
    val c = Ns.c
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.width(112.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Bullet(text: String) {
    val c = Ns.c
    Row(Modifier.padding(vertical = 3.dp)) {
        Text("•", color = c.accent)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
}
