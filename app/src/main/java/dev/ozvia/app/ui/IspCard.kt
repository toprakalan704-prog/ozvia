package dev.ozvia.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.ozvia.app.data.Isp
import dev.ozvia.app.data.Settings
import dev.ozvia.app.data.Shield

/** Which ISP the phone is on. Ozvia keeps one method for each. */
@Composable
internal fun IspCard(s: Settings) {
    val link by Isp.link.collectAsState()
    val carrier by Isp.carrier.collectAsState()
    var picking by remember { mutableStateOf(false) }

    SectionLabel("Your ISP")
    NsCard(Modifier.fillMaxWidth()) {
        NavRow("Wi-Fi", s.wifiIsp.ifEmpty { "Choose your provider" }, NsIcons.Wifi, trailing = if (link == Isp.Link.WIFI) "In use" else null) { picking = true }
        if (carrier.isNotEmpty()) InfoRow("Mobile data", carrier, NsIcons.Signal, if (link == Isp.Link.MOBILE) "In use" else null)
        ToggleRow("Remember per ISP", "Each one keeps its own method", s.ispAuto, NsIcons.Refresh) { v -> Shield.settings.update { it.copy(ispAuto = v) } }
    }
    if (picking) IspPicker(s.wifiIsp, onPick = { Isp.chooseWifi(it); picking = false }, onClose = { picking = false })
}

@Composable
private fun InfoRow(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, trailing: String?) {
    val c = Ns.c
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, size = 36)
        Gap(12)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(value, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelMedium, color = c.accent, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
internal fun IspPicker(current: String, onPick: (String) -> Unit, onClose: () -> Unit) {
    val c = Ns.c
    var other by remember { mutableStateOf(if (current in Isp.names) "" else current) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Wi-Fi provider") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Isp.names.forEach { name ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(name) }.padding(vertical = 11.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f))
                        if (name == current) Icon(NsIcons.Check, "Selected", tint = c.accent, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(other, { other = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Another provider") }, colors = fieldColors())
            }
        },
        confirmButton = { TextButton({ onPick(other) }, enabled = other.isNotBlank()) { Text("Use this name", color = if (other.isNotBlank()) c.accent else c.muted) } },
        dismissButton = { TextButton({ if (current.isEmpty()) onClose() else onPick("") }) { Text(if (current.isEmpty()) "Cancel" else "Clear", color = c.muted) } },
        containerColor = c.surface, titleContentColor = c.text, textContentColor = c.muted,
    )
}
