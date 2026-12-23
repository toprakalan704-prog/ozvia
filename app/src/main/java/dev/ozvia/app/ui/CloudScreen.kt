package dev.ozvia.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ozvia.app.data.Cloud
import java.text.DateFormat
import java.util.Date

/** Optional sync with the user's own PCs. */
@Composable
fun CloudScreen(onBack: () -> Unit) {
    val c = Ns.c
    val ctx = LocalContext.current
    val s by Cloud.state.collectAsState()
    var servers by rememberSaveable(s.servers) { mutableStateOf(s.servers.joinToString("\n")) }
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable(s.codeSentTo) { mutableStateOf("") }
    var ask by remember { mutableStateOf<Ask?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(NsIcons.Back, "Back", tint = c.text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("Account and home cloud", style = MaterialTheme.typography.headlineMedium, color = c.text)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Optional. Keeps your Ozvia settings on your own PC. Your internet traffic never goes through it.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted,
        )

        s.message?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = if (s.isError) c.bad else c.accent)
        }

        SectionLabel("Servers")
        NsCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                servers, { servers = it }, Modifier.fillMaxWidth(), colors = fieldColors(), enabled = !s.busy,
                placeholder = { Text("https://pc.example.com") }, minLines = 2, maxLines = 4,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            VGap(6)
            Text("One address per line, like your PC and your laptop.", style = MaterialTheme.typography.bodySmall, color = c.muted)
            VGap()
            GhostButton(if (s.busy) "One moment" else "Check servers", NsIcons.Network, Modifier.fillMaxWidth()) { Cloud.connect(servers) }
            if (s.online.isNotEmpty()) {
                VGap(14)
                s.servers.forEach { server ->
                    val name = s.online[server]
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(name ?: server.removePrefix("https://"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = c.text)
                        Text(if (name != null) "On" else "Off", style = MaterialTheme.typography.bodyLarge, color = if (name != null) c.accent else c.muted)
                    }
                }
            }
        }

        if (s.email != null) {
            SectionLabel("Account")
            NsCard(Modifier.fillMaxWidth()) {
                Text(s.email!!, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(
                    if (s.lastSync == 0L) "Not synced yet" else "Last sync " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSync)),
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
                VGap(14)
                PrimaryButton("Save to my cloud", NsIcons.Up, Modifier.fillMaxWidth(), enabled = !s.busy) { Cloud.save() }
                VGap()
                GhostButton("Restore to this phone", NsIcons.Down, Modifier.fillMaxWidth()) { ask = Ask.RESTORE }
            }
            VGap()
            NsCard(Modifier.fillMaxWidth()) {
                NavRow("Sign out", "Settings on this phone stay", NsIcons.Close) { Cloud.signOut() }
                NavRow("Delete my cloud data", "From all your servers", NsIcons.Trash) { ask = Ask.DELETE }
            }
        } else if (s.codeSentTo != null) {
            SectionLabel("Enter your code")
            NsCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    code, { v -> code = v.filter { it.isDigit() }.take(6) }, Modifier.fillMaxWidth(), colors = fieldColors(), singleLine = true,
                    label = { Text("6-digit code") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                VGap()
                PrimaryButton("Sign in", null, Modifier.fillMaxWidth(), enabled = !s.busy && code.length == 6) { Cloud.verifyCode(code) }
                TextButton({ Cloud.cancelCode() }) { Text("Use another way", color = c.muted) }
            }
        } else if (s.signIn.isNotEmpty()) {
            SectionLabel("Sign in")
            NsCard(Modifier.fillMaxWidth()) {
                if ("google" in s.signIn) { GhostButton("Continue with Google", null, Modifier.fillMaxWidth()) { Cloud.startBrowser(ctx, "google") }; VGap() }
                if ("microsoft" in s.signIn) { GhostButton("Continue with Microsoft", null, Modifier.fillMaxWidth()) { Cloud.startBrowser(ctx, "microsoft") }; VGap() }
                if ("email" in s.signIn) {
                    OutlinedTextField(
                        email, { email = it }, Modifier.fillMaxWidth(), colors = fieldColors(), singleLine = true,
                        label = { Text("Email") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    VGap()
                    PrimaryButton("Email me a code", null, Modifier.fillMaxWidth(), enabled = !s.busy && "@" in email) { Cloud.sendCode(email) }
                }
            }
        } else if (s.servers.isNotEmpty()) {
            VGap()
            Text("Tap Check servers to see how you can sign in.", style = MaterialTheme.typography.bodySmall, color = c.muted)
        }

        if (s.servers.isNotEmpty()) {
            VGap()
            NsCard(Modifier.fillMaxWidth()) { NavRow("Turn off my cloud", "Forget servers and sign out", NsIcons.Power) { Cloud.forget() } }
        }
        Spacer(Modifier.height(28.dp))
    }

    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(a.title) }, text = { Text(a.text) },
            confirmButton = { TextButton({ ask = null; if (a == Ask.RESTORE) Cloud.restore() else Cloud.deleteData() }) { Text(a.action, color = if (a == Ask.DELETE) c.bad else c.accent) } },
            dismissButton = { TextButton({ ask = null }) { Text("Cancel") } },
            containerColor = c.surface, titleContentColor = c.text, textContentColor = c.muted,
        )
    }
}

private enum class Ask(val title: String, val text: String, val action: String) {
    RESTORE("Restore settings?", "The settings on this phone are replaced with the copy from your cloud.", "Restore"),
    DELETE("Delete cloud data?", "Your saved copy is removed from all your servers. This can't be undone.", "Delete"),
}
