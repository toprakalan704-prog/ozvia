package dev.ozvia.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    fun add(read: () -> Pair<String, String?>?) {
        if (busy) return
        scope.launch {
            busy = true
            problem = withContext(Dispatchers.IO) {
                val (text, name) = runCatching(read).getOrNull() ?: return@withContext "Could not read that config."
                VpnConfig.import(text, name)
            }
            busy = false
            if (problem == null) Shield.settings.update { it.copy(vpn = true) }
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) add { readFile(ctx, uri) }
    }
    fun choose() = runCatching { pick.launch(arrayOf("*/*")) }
        .onFailure { problem = "This phone has no file picker. Paste the WireGuard config instead." }
    fun paste() {
        val text = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        if (text.isNullOrBlank()) problem = "The clipboard is empty. Copy your WireGuard .conf text first."
        else add { text to null }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("VPN", style = MaterialTheme.typography.headlineMedium, color = c.text)
        Text("Sends your traffic through your own WireGuard server, such as your PC or router at home.", style = MaterialTheme.typography.bodyMedium, color = c.muted)

        problem?.let { err ->
            VGap(12)
            NoticeCard(NsIcons.Info, "Could not add server", "$err Tap to dismiss.", c.bad) { problem = null }
        }

        val v = info
        if (v == null) {
            VGap(14)
            NsCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(NsIcons.Key)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Add your WireGuard server", style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text("Import a .conf file from your home PC, router, or VPN provider.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
                VGap(14)
                PrimaryButton(if (busy) "Importing…" else "Choose .conf file", NsIcons.Down, Modifier.fillMaxWidth(), loading = busy) { choose() }
                VGap(8)
                GhostButton("Paste from clipboard", NsIcons.Logs, Modifier.fillMaxWidth(), enabled = !busy) { paste() }
            }

            SectionLabel("How to set it up")
            NsCard(Modifier.fillMaxWidth()) {
                SetupStep(1, "Create a config", "Export a standard WireGuard .conf file from your home PC, router, or trusted provider.")
                VGap(10)
                SetupStep(2, "Import it here", "Choose the file or copy its text and tap Paste from clipboard. Your private key stays encrypted on this phone.")
                VGap(10)
                SetupStep(3, "Connect from Home", "Switch the Home tab to VPN and tap the shield. Ozvia verifies the server handshake automatically.")
            }
        } else {
            VGap(14)
            NsCard(Modifier.fillMaxWidth(), highlight = s.vpn) {
                ToggleRow(
                    v.name,
                    if (s.vpn) "Home connects to this server" else "Home currently uses Bypass",
                    s.vpn,
                    NsIcons.Key,
                ) { on -> Shield.settings.update { it.copy(vpn = on) } }
                VGap(6)
                HorizontalDivider(color = c.outline)
                VGap(6)
                Fact("Server", v.server)
                Fact("Your tunnel IP", v.address)
                Fact("DNS", v.dns.ifEmpty { "From your phone" })
                Fact("Traffic covered", if (v.everything) "All internet traffic" else "Only the server's addresses")
            }
            VGap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Replace config", NsIcons.Refresh, Modifier.weight(1f), enabled = !busy) { choose() }
                GhostButton("Remove", NsIcons.Trash, Modifier.weight(1f), color = c.bad, enabled = !busy) { confirmRemove = true }
            }
        }

        SectionLabel("Bypass vs VPN — honest facts")
        NsCard(Modifier.fillMaxWidth()) {
            CompareLine("Bypass (local)", "Runs entirely on this phone to pass ISP filters. Does NOT hide your IP address.")
            VGap(8)
            CompareLine("VPN (WireGuard)", "Encrypts traffic to your server. Sites see your server's IP, and the server operator can see which sites you visit.")
            VGap(8)
            HorizontalDivider(color = c.outline)
            VGap(8)
            Bullet("Neither Bypass nor VPN makes you anonymous.")
            Bullet("VPN and Bypass can't run at the same time; Bypass DNS & blocking pause while VPN is active.")
            Bullet("Your WireGuard private key stays encrypted in Android Keystore and is never synced.")
        }
        Spacer(Modifier.height(28.dp))
    }

    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        title = { Text("Remove this server?") },
        text = { Text("The config and its private key are deleted from this phone. Keep your .conf file if you want to add it again later.") },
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
private fun SetupStep(number: Int, title: String, body: String) {
    val c = Ns.c
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.text)
            Text(body, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
    }
}

@Composable
private fun CompareLine(label: String, detail: String) {
    val c = Ns.c
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall, color = c.text)
        Spacer(Modifier.height(2.dp))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = c.muted)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    val c = Ns.c
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.width(118.dp))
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
