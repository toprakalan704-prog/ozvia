package dev.ozvia.app.ui

// Ozvia – One UI 9.5-style building blocks.
// New names (OneUi*) so nothing clashes with the existing Components.kt.
// Migrate screen by screen: wrap a tab in OneUiPage { ... } and swap
// NsCard/ToggleRow/NavRow for OneUiGroup/OneUiSwitchRow/OneUiRow.

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/* ------------------------------------------------ Collapsing large-title page */

/**
 * One UI's signature layout: a tall header with a big title that sits in the
 * thumb-friendly lower part of the screen, shrinking into a normal toolbar as
 * you scroll.
 *
 * NOTE: this pads for the status bar itself. If your root Scaffold already
 * applies status-bar insets, pass applyStatusBarInset = false.
 */
@Composable
fun OneUiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    state: LazyListState = rememberLazyListState(),
    applyStatusBarInset: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val c = Ns.c
    val density = LocalDensity.current
    val base = Modifier.fillMaxSize().background(c.bg)
    BoxWithConstraints(if (applyStatusBarInset) base.statusBarsPadding().then(modifier) else base.then(modifier)) {
        val expanded: Dp = (maxHeight * 0.30f).coerceIn(176.dp, 300.dp)
        val collapsed: Dp = 60.dp
        val rangePx = with(density) { (expanded - collapsed).toPx() }

        val fraction by remember(state, rangePx) {
            derivedStateOf {
                if (state.firstVisibleItemIndex > 0) 1f
                else (state.firstVisibleItemScrollOffset / rangePx).coerceIn(0f, 1f)
            }
        }

        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            // Space for the expanded header; its scroll offset drives the collapse.
            item(key = "__oneui_header_space") { Spacer(Modifier.height(expanded)) }
            content()
        }

        // Header drawn on top, same colour as the page so cards slide under it.
        val headerH = lerp(expanded.value, collapsed.value, fraction).dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(headerH)
                .background(c.bg),
        ) {
            // Large title, fades + drifts up as it collapses.
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 28.dp, end = 28.dp, bottom = 22.dp)
                    .graphicsLayer {
                        alpha = (1f - fraction * 1.7f).coerceIn(0f, 1f)
                        translationY = -fraction * 24.dp.toPx()
                    },
            ) {
                Text(title, style = NsType.LargeTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(subtitle, style = NsType.RowSub, color = c.muted, maxLines = 2)
                }
            }
            // Toolbar row: small title appears once collapsed; actions always visible.
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(collapsed)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = NsType.ToolbarTitle,
                    color = c.text,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { alpha = ((fraction - 0.6f) / 0.4f).coerceIn(0f, 1f) },
                )
                actions()
            }
        }
    }
}

/* ------------------------------------------------------------ Grouped cards */

/** Header above a group, One UI style: sentence case, accent-free, small. */
@Composable
fun OneUiGroupHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = NsType.GroupHeader,
        color = Ns.c.muted,
        modifier = modifier.padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 8.dp),
    )
}

/**
 * A rounded white card holding several rows, with inset dividers between them
 * (the One UI Settings look). Pass each row as its own lambda.
 */
@Composable
fun OneUiGroup(
    rows: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
    header: String? = null,
    dividerInset: Dp = 68.dp,
) {
    val c = Ns.c
    Column(modifier.fillMaxWidth()) {
        if (header != null) OneUiGroupHeader(header)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(NsShape.Card)
                .background(c.surface),
        ) {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = dividerInset, end = 20.dp), thickness = 1.dp, color = c.outline)
                row()
            }
        }
    }
}

/** A single free-form card (for Home hero, speed graph, etc.). */
@Composable
fun OneUiCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ns.c
    Column(
        modifier
            .fillMaxWidth()
            .clip(NsShape.Card)
            .background(c.surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/* -------------------------------------------------------------------- Rows */

@Composable
private fun RowIcon(icon: ImageVector, tint: Color) {
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp)) }
}

/** Tappable row with optional icon, description, value text and trailing slot. */
@Composable
fun OneUiRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Ns.c.accent,
    value: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Ns.c
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            RowIcon(icon, iconTint)
            Spacer(Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = NsType.RowTitle, color = c.text)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = NsType.RowSub, color = c.muted)
            }
            // One UI shows the current choice under the title in accent colour.
            if (value != null) {
                Spacer(Modifier.height(2.dp))
                Text(value, style = NsType.RowSub.copy(fontWeight = FontWeight.Medium), color = c.accent, maxLines = 2)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.size(12.dp))
            trailing()
        }
    }
}

/** Row with a One UI-style switch; the whole row toggles. */
@Composable
fun OneUiSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = Ns.c.accent,
    enabled: Boolean = true,
) {
    OneUiRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconTint = iconTint,
        enabled = enabled,
        modifier = modifier,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = if (enabled) onCheckedChange else null,
                enabled = enabled,
                colors = oneUiSwitchColors(),
            )
        },
    )
}

@Composable
fun oneUiSwitchColors() = Ns.c.let { c ->
    SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = c.accent,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = if (c.dark) Color(0xFF4A4A50) else Color(0xFFC9C9CF),
        uncheckedBorderColor = Color.Transparent,
    )
}

/* ------------------------------------------------------------------ Buttons */

@Composable
fun OneUiPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val c = Ns.c
    Row(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(NsShape.Button)
            .background(if (enabled) c.accent else c.surface2)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (enabled) c.onAccent else c.muted
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
        }
        Text(text, style = NsType.Button, color = fg)
    }
}

/* ---------------------------------------------------------------- Tab bar */

data class OneUiTab(val label: String, val icon: ImageVector)

/**
 * Bottom tabs the Samsung way: no pill, no elevation, same colour as the page.
 * Selected tab = full-strength icon + bold label; others are muted.
 */
@Composable
fun OneUiTabBar(
    tabs: List<OneUiTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Ns.c
    Column(modifier.fillMaxWidth().background(c.bg)) {
        HorizontalDivider(thickness = 1.dp, color = c.outline.copy(alpha = 0.6f))
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { i, tab ->
                val isSel = i == selected
                val tint by animateColorAsState(if (isSel) c.text else c.muted, label = "tabTint")
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(tab.icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tab.label,
                        style = NsType.Label.copy(fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium),
                        color = tint,
                    )
                }
            }
        }
    }
}

/* ----------------------------------------------------------- Home helpers */

/** Two-line stat tile that never truncates the value to "Cloudfla...". */
@Composable
fun OneUiStat(label: String, value: String, modifier: Modifier = Modifier) {
    val c = Ns.c
    Column(
        modifier
            .clip(NsShape.Chip)
            .background(c.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(label, style = NsType.Label, color = c.muted, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(value, style = NsType.RowTitle.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 2)
    }
}
