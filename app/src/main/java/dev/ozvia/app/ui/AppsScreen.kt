package dev.ozvia.app.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.ozvia.app.data.AppMode
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(val pkg: String, val label: String, val system: Boolean, val icon: ImageBitmap?)

private var cachedApps: List<AppEntry>? = null

private fun loadApps(pm: PackageManager, self: String): List<AppEntry> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != self }
        .map { ai ->
            val icon = runCatching { pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap() }.getOrNull()
            AppEntry(ai.packageName, pm.getApplicationLabel(ai).toString(), ai.flags and ApplicationInfo.FLAG_SYSTEM != 0, icon)
        }
        .sortedBy { it.label.lowercase() }
}

@Composable
fun AppsScreen() {
    val c = Ns.c
    val ctx = LocalContext.current
    val s by Shield.settings.state.collectAsState()
    val state by Shield.state.collectAsState()
    var apps by remember { mutableStateOf(cachedApps) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (apps == null) apps = withContext(Dispatchers.IO) { loadApps(ctx.packageManager, ctx.packageName) }.also { cachedApps = it }
    }
    val visible = remember(apps, query, showSystem, s.apps) {
        apps.orEmpty().filter { (showSystem || !it.system || it.pkg in s.apps) && (query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true)) }
            .sortedByDescending { it.pkg in s.apps }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Text("Apps", style = MaterialTheme.typography.headlineMedium, color = c.text)
        Text(
            if (s.appMode == AppMode.BYPASS) "Picked apps skip Ozvia." else "Only picked apps use Ozvia.",
            style = MaterialTheme.typography.bodyMedium, color = c.muted,
        )
        Spacer(Modifier.height(14.dp))
        Segmented(listOf("Exclude", "Include only"), s.appMode.ordinal, { i -> Shield.settings.update { it.copy(appMode = AppMode.entries[i]) } })
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
            leadingIcon = { Icon(NsIcons.Search, null, tint = c.muted, modifier = Modifier.size(18.dp)) },
            placeholder = { Text("Search apps") },
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${s.apps.size} selected", style = MaterialTheme.typography.labelMedium, color = c.accent)
            Spacer(Modifier.weight(1f))
            Text(if (showSystem) "Hide system" else "Show system", style = MaterialTheme.typography.labelMedium, color = c.muted,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { showSystem = !showSystem }.padding(6.dp))
            if (s.apps.isNotEmpty()) Text("Clear", style = MaterialTheme.typography.labelMedium, color = c.bad,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Shield.settings.update { it.copy(apps = emptySet()) } }.padding(6.dp))
        }
        if (s.appMode == AppMode.ONLY && s.apps.isEmpty()) {
            Text("Pick at least one app, or Ozvia will not start.", style = MaterialTheme.typography.bodySmall, color = c.warn, modifier = Modifier.padding(vertical = 4.dp))
        }
        if (state.status == Status.ON) {
            Text("Applies right away.", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(vertical = 2.dp))
        }
        Spacer(Modifier.height(6.dp))
        if (apps == null) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }
        } else if (visible.isEmpty()) {
            Text("No apps match.", style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(20.dp))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(visible, key = { it.pkg }) { app ->
                    val sel = app.pkg in s.apps
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) c.accent.copy(alpha = 0.08f) else c.surface)
                            .border(1.dp, if (sel) c.accent.copy(alpha = 0.6f) else c.outline, RoundedCornerShape(14.dp))
                            .clickable { Shield.settings.update { st -> st.copy(apps = if (sel) st.apps - app.pkg else st.apps + app.pkg) } }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (app.icon != null) Image(app.icon, null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
                        else Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(c.surface2))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(
                            Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (sel) c.accent else c.surface2).border(1.dp, if (sel) c.accent else c.outline, RoundedCornerShape(7.dp)),
                            contentAlignment = Alignment.Center,
                        ) { if (sel) Icon(NsIcons.Check, null, tint = c.bg, modifier = Modifier.size(16.dp)) }
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}
