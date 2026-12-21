package dev.ozvia.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val CardShape = RoundedCornerShape(18.dp)

@Composable
fun NsCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(16.dp), highlight: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Ns.c
    val border = if (highlight) BorderStroke(1.5.dp, c.accent) else BorderStroke(1.dp, c.outline)
    Column(
        modifier
            .clip(CardShape)
            .background(c.surface)
            .border(border, CardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Ns.c.muted, modifier = modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color = Ns.c.accent, size: Int = 40) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.32f).dp)).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.52f).dp))
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, icon: ImageVector? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = Ns.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon, size = 36); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.text else c.muted)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.onAccent, uncheckedTrackColor = c.surface2, uncheckedBorderColor = c.outline, uncheckedThumbColor = c.muted),
        )
    }
}

@Composable
fun NavRow(title: String, subtitle: String?, icon: ImageVector, trailing: String? = null, onClick: () -> Unit) {
    val c = Ns.c
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, size = 36)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelMedium, color = c.accent, modifier = Modifier.padding(horizontal = 6.dp))
        Icon(NsIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(18.dp))
    }
}

/** Radio-style selectable card. */
@Composable
fun ChoiceCard(title: String, subtitle: String, selected: Boolean, badge: String? = null, onClick: () -> Unit) {
    val c = Ns.c
    val bg by animateColorAsState(if (selected) c.accent.copy(alpha = if (c.dark) 0.10f else 0.12f) else c.surface, label = "bg")
    val border by animateColorAsState(if (selected) c.accent else c.outline, label = "border")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).border(1.dp, border, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (selected) c.accent else c.muted, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(c.accent))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                if (badge != null) { Spacer(Modifier.width(8.dp)); Pill(badge) }
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
    }
}

@Composable
fun Pill(text: String, color: Color = Ns.c.accent, filled: Boolean = false) {
    Text(
        text, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
        color = if (filled) Ns.c.onAccent else color,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = if (filled) 1f else 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Ns.c
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface2).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (sel) c.surface else Color.Transparent)
                    .then(if (sel) Modifier.border(1.dp, c.outline, RoundedCornerShape(10.dp)) else Modifier)
                    .clickable { onSelect(i) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(o, style = MaterialTheme.typography.labelLarge, color = if (sel) c.text else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun StatTile(label: String, value: String, icon: ImageVector, modifier: Modifier = Modifier, tint: Color = Ns.c.accent, sub: String? = null) {
    val c = Ns.c
    NsCard(modifier, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, color = c.text, maxLines = 1)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Live area chart of the last minute (download filled, upload line). */
@Composable
fun SpeedGraph(down: List<Long>, up: List<Long>, modifier: Modifier = Modifier) {
    val c = Ns.c
    Canvas(modifier) {
        val max = (maxOf(down.maxOrNull() ?: 0L, up.maxOrNull() ?: 0L)).coerceAtLeast(32 * 1024L).toFloat() * 1.15f
        val w = size.width; val h = size.height
        // grid
        for (i in 1..3) drawLine(c.outline.copy(alpha = 0.6f), Offset(0f, h * i / 4f), Offset(w, h * i / 4f), strokeWidth = 1f)
        fun path(values: List<Long>, close: Boolean): Path {
            val p = Path()
            val n = values.size
            values.forEachIndexed { i, v ->
                val x = if (n <= 1) 0f else w * i / (n - 1)
                val y = h - (v / max) * h
                if (i == 0) p.moveTo(x, y) else {
                    val px = w * (i - 1) / (n - 1); val py = h - (values[i - 1] / max) * h
                    val mx = (px + x) / 2
                    p.cubicTo(mx, py, mx, y, x, y)
                }
            }
            if (close) { p.lineTo(w, h); p.lineTo(0f, h); p.close() }
            return p
        }
        drawPath(path(down, true), Brush.verticalGradient(listOf(c.accent.copy(alpha = 0.35f), c.accent.copy(alpha = 0.02f))))
        drawPath(path(down, false), c.accent, style = Stroke(width = 2.2.dp.toPx()))
        drawPath(path(up, false), c.upload, style = Stroke(width = 1.6.dp.toPx()))
    }
}

@Composable
fun PrimaryButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Ns.c
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(if (enabled) c.accent else c.surface2).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (enabled) c.onAccent else c.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (enabled) c.onAccent else c.muted)
    }
}

@Composable
fun GhostButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, color: Color = Ns.c.accent, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = color, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
fun RowScope.Gap(w: Int = 10) = Spacer(Modifier.width(w.dp))

@Composable
fun ColumnScope.VGap(h: Int = 10) = Spacer(Modifier.height(h.dp))
