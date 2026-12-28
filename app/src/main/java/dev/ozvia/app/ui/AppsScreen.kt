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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.ozvia.app.data.AppMode
import dev.ozvia.app.data.Shield
import dev.ozvia.app.data.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class AppEntry(val pkg: String, val label: String, val system: Boolean, val icon: ImageBitmap? = null)

private sealed interface AppsLoadState {
    data object Loading : AppsLoadState
    data class Loaded(val apps: List<AppEntry>) : AppsLoadState
    data class Error(val message: String) : AppsLoadState
}

internal object AppsDirectoryCache {
    @Volatile var cached: List<AppEntry>? = null
    val icons = ConcurrentHashMap<String, ImageBitmap>()
    /** Optional test/preview override so Robolectric renders real rows instead of an empty PackageManager. */
    @Volatile var overrideForTests: List<AppEntry>? = null

    fun clear() {
        cached = null
        icons.clear()
        overrideForTests = null
    }
}

private fun queryLaunchableApps(pm: PackageManager, self: String): List<AppEntry> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .mapNotNull { it.activityInfo?.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != self }
        .map { ai ->
            val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName)
            AppEntry(
                pkg = ai.packageName,
                label = label.ifBlank { ai.packageName },
                system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }
        .sortedBy { it.label.lowercase() }
}

@Composable
fun AppsScreen() {
    val c = Ns.c
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val s by Shield.settings.state.collectAsState()
    val state by Shield.state.collectAsState()
    var reloadNonce by remember { mutableIntStateOf(0) }
    var loadState by remember {
        val initial = AppsDirectoryCache.overrideForTests ?: AppsDirectoryCache.cached
        mutableStateOf<AppsLoadState>(if (initial != null) AppsLoadState.Loaded(initial) else AppsLoadState.Loading)
    }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }

    LaunchedEffect(reloadNonce) {
        val preset = AppsDirectoryCache.overrideForTests ?: AppsDirectoryCache.cached
        if (preset != null && reloadNonce == 0) {
            loadState = AppsLoadState.Loaded(preset)
            return@LaunchedEffect
        }
        loadState = AppsLoadState.Loading
        loadState = runCatching {
            val loaded = withContext(Dispatchers.IO) { queryLaunchableApps(ctx.packageManager, ctx.packageName) }
            AppsDirectoryCache.cached = loaded
            AppsLoadState.Loaded(loaded)
        }.getOrElse { err ->
            AppsLoadState.Error(err.message?.take(120) ?: "Could not read installed apps on this device.")
        }
    }

    val allApps = (loadState as? AppsLoadState.Loaded)?.apps.orEmpty()
    val visible = remember(allApps, query, showSystem, s.apps) {
        allApps.filter { (showSystem || !it.system || it.pkg in s.apps) && (query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true)) }
            .sortedByDescending { it.pkg in s.apps }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Apps", style = MaterialTheme.typography.headlineMedium, color = c.text)
                Text(
                    if (s.appMode == AppMode.BYPASS) "Selected apps skip Ozvia completely."
                    else "Only selected apps go through Ozvia.",
                    style = MaterialTheme.typography.bodyMedium, color = c.muted,
                )
            }
            if (loadState is AppsLoadState.Loaded && allApps.isNotEmpty()) {
                Pill("${allApps.size} apps", color = c.muted)
            }
        }

        Spacer(Modifier.height(12.dp))
        Segmented(listOf("Exclude apps", "Include only"), s.appMode.ordinal, { i ->
            Shield.settings.update { it.copy(appMode = AppMode.entries[i]) }
        })
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(),
            leadingIcon = { Icon(NsIcons.Search, null, tint = c.muted, modifier = Modifier.size(18.dp)) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).clickable { query = "" }, contentAlignment = Alignment.Center) {
                        Icon(NsIcons.Close, "Clear search", tint = c.muted, modifier = Modifier.size(16.dp))
                    }
                }
            } else null,
            placeholder = { Text("Search installed apps") },
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (s.apps.isEmpty()) "No apps selected" else "${s.apps.size} selected",
                style = MaterialTheme.typography.labelMedium,
                color = if (s.apps.isEmpty()) c.muted else c.accent,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (showSystem) "Hide system" else "Show system",
                style = MaterialTheme.typography.labelMedium,
                color = c.muted,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showSystem = !showSystem
                }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            if (s.apps.isNotEmpty()) {
                Text(
                    "Clear all",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.bad,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        Shield.settings.update { it.copy(apps = emptySet()) }
                    }.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }

        if (s.appMode == AppMode.ONLY && s.apps.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            NoticeCard(NsIcons.Info, "Pick at least one app", "In Include only mode, Ozvia needs at least one app selected before it can start.", c.warn)
        } else if (state.status == Status.ON) {
            Text("Changes apply right away.", style = MaterialTheme.typography.bodySmall, color = c.accent, modifier = Modifier.padding(vertical = 2.dp))
        }

        Spacer(Modifier.height(8.dp))
        when (val st = loadState) {
            is AppsLoadState.Loading -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item {
                        Text("Loading installed apps…", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    items(6) { SkeletonListRow() }
                    item { Spacer(Modifier.height(6.dp)); AppsRulesGuideCard() }
                }
            }

            is AppsLoadState.Error -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    item {
                        StateCard(
                            icon = NsIcons.Info,
                            title = "Could not load apps",
                            body = st.message,
                            tint = c.bad,
                            actionLabel = "Try again",
                            onAction = { AppsDirectoryCache.cached = null; reloadNonce++ },
                        )
                    }
                    item { AppsRulesGuideCard() }
                }
            }

            is AppsLoadState.Loaded -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (visible.isEmpty()) {
                        item {
                            val hasHiddenSystem = !showSystem && allApps.any { it.system }
                            StateCard(
                                icon = if (query.isNotBlank()) NsIcons.Search else NsIcons.Apps,
                                title = if (query.isNotBlank()) "No apps match \"$query\"" else "No launchable apps shown",
                                body = when {
                                    query.isNotBlank() -> "Check the spelling or clear your search to see all installed apps."
                                    hasHiddenSystem -> "Only system apps were found here. Show system apps to include them in your rules."
                                    else -> "Apps installed on this phone with a launcher icon will appear here."
                                },
                                tint = c.accent,
                                actionLabel = when {
                                    query.isNotBlank() -> "Clear search"
                                    hasHiddenSystem -> "Show system apps"
                                    else -> "Refresh list"
                                },
                                onAction = {
                                    when {
                                        query.isNotBlank() -> query = ""
                                        hasHiddenSystem -> showSystem = true
                                        else -> { AppsDirectoryCache.cached = null; reloadNonce++ }
                                    }
                                },
                            )
                        }
                    } else {
                        items(visible, key = { it.pkg }) { app ->
                            val sel = app.pkg in s.apps
                            AppListRow(app = app, selected = sel) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                Shield.settings.update { cur -> cur.copy(apps = if (sel) cur.apps - app.pkg else cur.apps + app.pkg) }
                            }
                        }
                    }
                    item(key = "__guide") {
                        Spacer(Modifier.height(8.dp))
                        AppsRulesGuideCard()
                    }
                }
            }
        }
    }
}

@Composable
private fun AppListRow(app: AppEntry, selected: Boolean, onClick: () -> Unit) {
    val c = Ns.c
    val ctx = LocalContext.current
    val iconBitmap by produceState(app.icon ?: AppsDirectoryCache.icons[app.pkg], app.pkg) {
        if (value == null) {
            val decoded = withContext(Dispatchers.IO) {
                runCatching { ctx.packageManager.getApplicationIcon(app.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
            }
            if (decoded != null) {
                AppsDirectoryCache.icons[app.pkg] = decoded
                value = decoded
            }
        }
    }

    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (selected) c.accent.copy(alpha = if (c.dark) 0.10f else 0.08f) else c.surface)
            .border(1.dp, if (selected) c.accent.copy(alpha = 0.65f) else c.outline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconBitmap != null) {
            Image(iconBitmap!!, null, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
        } else {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(c.surface2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    app.label.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.accent,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (app.system) {
                    Spacer(Modifier.width(6.dp))
                    Pill("System", color = c.muted)
                }
            }
            Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(7.dp))
                .background(if (selected) c.accent else c.surface2)
                .border(1.dp, if (selected) c.accent else c.outline, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(NsIcons.Check, null, tint = c.onAccent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun AppsRulesGuideCard() {
    val c = Ns.c
    NsCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(NsIcons.Filter, size = 34)
            Spacer(Modifier.width(10.dp))
            Text("How per-app rules work", style = MaterialTheme.typography.titleMedium, color = c.text)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "• Exclude apps is great for banking, local network, or carrier apps that work better directly.\n" +
                "• Include only lets you send just a browser or messaging app through Ozvia.\n" +
                "• Rules apply to both Bypass and VPN mode, and Ozvia never routes its own diagnostic checks through itself.",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
        )
    }
}
