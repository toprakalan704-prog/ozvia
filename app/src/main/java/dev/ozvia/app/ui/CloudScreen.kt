package dev.ozvia.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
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
    val haptics = LocalHapticFeedback.current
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
            Text("Account & home cloud", style = MaterialTheme.typography.headlineMedium, color = c.text)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Optional. Backs up your Ozvia settings to your own PC. Your internet traffic never goes through it.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted,
        )

        s.message?.let { msg ->
            Spacer(Modifier.height(12.dp))
            NoticeCard(
                icon = if (s.isError) NsIcons.Info else NsIcons.Check,
                title = if (s.isError) "Connection issue" else "Home cloud",
                body = msg,
                tint = if (s.isError) c.bad else c.accent,
            )
        }

        SectionLabel("Your servers")
        NsCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                servers, { servers = it }, Modifier.fillMaxWidth(), colors = fieldColors(), enabled = !s.busy,
                placeholder = { Text("https://pc.example.com") }, minLines = 2, maxLines = 4,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            VGap(6)
            Text("One HTTPS address per line, like your home PC and laptop.", style = MaterialTheme.typography.bodySmall, color = c.muted)
            VGap(10)
            GhostButton(
                text = if (s.busy) "Checking servers…" else "Check servers",
                icon = NsIcons.Network,
                modifier = Modifier.fillMaxWidth(),
                loading = s.busy,
            ) { Cloud.connect(servers) }

            if (s.online.isNotEmpty()) {
                VGap(12)
                HorizontalDivider(color = c.outline)
                VGap(8)
                s.servers.forEach { server ->
                    val name = s.online[server]
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (name != null) c.accent else c.muted))
                        Spacer(Modifier.width(8.dp))
                        Text(name ?: server.removePrefix("https://"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.text)
                        Pill(if (name != null) "Online" else "Offline", color = if (name != null) c.accent else c.muted)
                    }
                }
            }
        }

        if (s.email != null) {
            SectionLabel("Signed in")
            NsCard(Modifier.fillMaxWidth()) {
                Text(s.email!!, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(
                    if (s.lastSync == 0L) "Not synced yet" else "Last sync " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.lastSync)),
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
                VGap(14)
                PrimaryButton("Save to my cloud", NsIcons.Up, Modifier.fillMaxWidth(), enabled = !s.busy, loading = s.busy) { Cloud.save() }
                VGap(8)
                GhostButton("Restore to this phone", NsIcons.Down, Modifier.fillMaxWidth(), enabled = !s.busy) { ask = Ask.RESTORE }
            }
            VGap()
            NsCard(Modifier.fillMaxWidth()) {
                NavRow("Sign out", "Settings on this phone stay", NsIcons.Close) { Cloud.signOut() }
                NavRow("Delete my cloud data", "From all your servers", NsIcons.Trash) { ask = Ask.DELETE }
            }
        } else if (s.codeSentTo != null) {
            SectionLabel("Enter your 6-digit code")
            NsCard(Modifier.fillMaxWidth()) {
                Text("Check the inbox for ${s.codeSentTo}.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                VGap(8)
                OutlinedTextField(
                    code, { v -> code = v.filter { it.isDigit() }.take(6) }, Modifier.fillMaxWidth(), colors = fieldColors(), singleLine = true,
                    label = { Text("6-digit code") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                VGap(10)
                PrimaryButton("Sign in", NsIcons.Check, Modifier.fillMaxWidth(), enabled = !s.busy && code.length == 6, loading = s.busy) { Cloud.verifyCode(code) }
                TextButton({ Cloud.cancelCode() }) { Text("Use another way", color = c.muted) }
            }
        } else if (s.signIn.isNotEmpty()) {
            SectionLabel("Sign in")
            NsCard(Modifier.fillMaxWidth()) {
                if ("google" in s.signIn) {
                    ProviderSignInButton(
                        label = "Continue with Google",
                        enabled = !s.busy,
                        icon = {
                            Box(
                                Modifier.size(22.dp).clip(CircleShape).background(Color.White),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(BrandIcons.GoogleG, contentDescription = "Google", modifier = Modifier.size(16.dp))
                            }
                        },
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        Cloud.startBrowser(ctx, "google")
                    }
                    VGap(10)
                }
                if ("microsoft" in s.signIn) {
                    ProviderSignInButton(
                        label = "Continue with Microsoft",
                        enabled = !s.busy,
                        icon = { MicrosoftLogoIcon(size = 18.dp) },
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        Cloud.startBrowser(ctx, "microsoft")
                    }
                    VGap(10)
                }
                if ("email" in s.signIn) {
                    if ("google" in s.signIn || "microsoft" in s.signIn) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            HorizontalDivider(Modifier.weight(1f), color = c.outline)
                            Text("  or email code  ", style = MaterialTheme.typography.labelSmall, color = c.muted)
                            HorizontalDivider(Modifier.weight(1f), color = c.outline)
                        }
                        VGap(8)
                    }
                    OutlinedTextField(
                        email, { email = it }, Modifier.fillMaxWidth(), colors = fieldColors(), singleLine = true,
                        label = { Text("Email address") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    )
                    VGap(10)
                    PrimaryButton("Email me a code", null, Modifier.fillMaxWidth(), enabled = !s.busy && "@" in email, loading = s.busy) { Cloud.sendCode(email) }
                }
            }
        } else if (s.servers.isNotEmpty()) {
            VGap(10)
            StateCard(
                icon = NsIcons.Network,
                title = "Ready to check your servers",
                body = "Tap Check servers above to verify your PC is online and see available sign-in methods.",
                tint = c.accent,
                actionLabel = "Check now",
                onAction = { Cloud.connect(servers) },
            )
        } else {
            VGap(12)
            StateCard(
                icon = NsIcons.Lock,
                title = "No home cloud added yet",
                body = "Ozvia works completely offline without an account. Add your own PC's HTTPS address above only if you want to back up settings between your devices.",
                tint = c.accent,
            )
        }

        if (s.servers.isNotEmpty()) {
            VGap()
            NsCard(Modifier.fillMaxWidth()) { NavRow("Turn off home cloud", "Forget servers and sign out", NsIcons.Power) { Cloud.forget() } }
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

@Composable
private fun ProviderSignInButton(
    label: String,
    enabled: Boolean,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val c = Ns.c
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (c.dark) c.surface2 else Color.White)
            .border(1.dp, c.outline, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.text else c.muted,
        )
    }
}

private enum class Ask(val title: String, val text: String, val action: String) {
    RESTORE("Restore settings?", "The settings on this phone are replaced with the copy from your cloud.", "Restore"),
    DELETE("Delete cloud data?", "Your saved copy is removed from all your servers. This can't be undone.", "Delete"),
}
