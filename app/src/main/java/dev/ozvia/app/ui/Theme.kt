package dev.ozvia.app.ui

// Ozvia – "One UI 9.5" theme
// Drop-in replacement for Theme.kt. Keeps the same NsColors fields, LightNs/DarkNs,
// LocalNs, Ns.c and NexTheme(mode, content) so existing screens keep compiling.
//
// What changed vs 0.3.7:
//  - One UI surfaces: grey page background + flat white cards (light),
//    true black background + dark grey cards (dark). No shadows, no outlines on cards.
//  - ONE brand green ramp shared by the logo, the UI and the notification/HUD (see Brand).
//  - A real type scale (NsType) built on the system font, which is Samsung's own
//    One UI font on Galaxy phones.
//  - Corner radii in one place (NsShape) so every card/button uses the same curve.

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.data.ThemeMode

/* ---------------------------------------------------------------- Brand */

/** The single Ozvia green. Use these for the logo, app icon, notification
 *  icon tint and Quick Settings tile so everything matches. */
object Brand {
    val Green900 = Color(0xFF003822)
    val Green700 = Color(0xFF087F52) // light-mode accent, text-safe on white (4.9:1)
    val Green600 = Color(0xFF0FA36A)
    val Green500 = Color(0xFF1DBA7C)
    val Green400 = Color(0xFF2FD08C) // dark-mode accent
    val Green200 = Color(0xFFA6EFCB)
    val Green50 = Color(0xFFE6F8EF)

    /** Launcher icon background and the path in the mark. */
    val Icon = Green600
}

/* --------------------------------------------------------------- Colors */

@Immutable
data class NsColors(
    val dark: Boolean,
    val bg: Color,        // page background
    val surface: Color,   // cards
    val surface2: Color,  // pressed rows, chips, inputs
    val outline: Color,   // dividers inside cards
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val upload: Color,
    val warn: Color,
    val bad: Color,
    /** Soft accent fill, e.g. behind the status mark on Home or a selected preset. */
    val accentSoft: Color = accent.copy(alpha = if (dark) 0.16f else 0.10f),
)

val LightNs = NsColors(
    dark = false,
    bg = Color(0xFFF3F3F5),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFEBEBEF),
    outline = Color(0xFFE4E4E8),
    text = Color(0xFF111114),
    muted = Color(0xFF6B6B72),
    accent = Brand.Green700,
    onAccent = Color.White,
    upload = Color(0xFF5B6B85),
    warn = Color(0xFF9A6000),
    bad = Color(0xFFD93A3A),
)

val DarkNs = NsColors(
    dark = true,
    bg = Color(0xFF000000),
    surface = Color(0xFF17171A),
    surface2 = Color(0xFF242428),
    outline = Color(0xFF2A2A2F),
    text = Color(0xFFF2F2F5),
    muted = Color(0xFF9A9AA2),
    accent = Brand.Green400,
    onAccent = Brand.Green900,
    upload = Color(0xFF8FA3C2),
    warn = Color(0xFFF5B13D),
    bad = Color(0xFFFF6B6B),
)

/* ------------------------------------------------------------ Typography */

/** One UI-style type scale. FontFamily.Default renders as Samsung's own
 *  One UI font on Galaxy devices, which is the most authentic choice. */
object NsType {
    private val f = FontFamily.Default

    /** Big collapsing page title ("Bypass", "Settings"). */
    val LargeTitle = TextStyle(fontFamily = f, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
    /** Title in the collapsed toolbar. */
    val ToolbarTitle = TextStyle(fontFamily = f, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    /** Status hero, e.g. "Protected". */
    val Hero = TextStyle(fontFamily = f, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    /** Row title inside a card. */
    val RowTitle = TextStyle(fontFamily = f, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
    /** Row description under a title. */
    val RowSub = TextStyle(fontFamily = f, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    /** Group header above a card ("Network", "Privacy"). Sentence case, not caps. */
    val GroupHeader = TextStyle(fontFamily = f, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
    /** Big numbers (speed, blocked count). */
    val Figure = TextStyle(fontFamily = f, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    /** Small label on stat tiles and tabs. */
    val Label = TextStyle(fontFamily = f, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val Button = TextStyle(fontFamily = f, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp, lineHeight = 22.sp)
}

private val NsMaterialType = Typography(
    displaySmall = NsType.LargeTitle,
    headlineMedium = NsType.Hero,
    titleLarge = NsType.ToolbarTitle,
    titleMedium = NsType.RowTitle,
    bodyLarge = NsType.RowTitle,
    bodyMedium = NsType.RowSub,
    labelLarge = NsType.Button,
    labelMedium = NsType.Label,
)

/* ---------------------------------------------------------------- Shape */

object NsShape {
    /** One UI's big, soft card radius. */
    val Card = RoundedCornerShape(26.dp)
    val Button = RoundedCornerShape(50)
    val Chip = RoundedCornerShape(18.dp)
    val Input = RoundedCornerShape(16.dp)
}

/* ---------------------------------------------------------------- Theme */

val LocalNs = staticCompositionLocalOf { LightNs }

object Ns {
    val c: NsColors
        @Composable @ReadOnlyComposable get() = LocalNs.current
}

@Composable
fun NexTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    // If your enum values are named differently (e.g. SYSTEM/DARK/LIGHT), rename here.
    val dark = when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        else -> isSystemInDarkTheme()
    }
    val c = if (dark) DarkNs else LightNs
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent,
            background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text,
            surfaceVariant = c.surface2, onSurfaceVariant = c.muted,
            outline = c.outline, outlineVariant = c.outline,
            error = c.bad,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.onAccent,
            background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text,
            surfaceVariant = c.surface2, onSurfaceVariant = c.muted,
            outline = c.outline, outlineVariant = c.outline,
            error = c.bad,
        )
    }
    CompositionLocalProvider(LocalNs provides c) {
        MaterialTheme(colorScheme = scheme, typography = NsMaterialType, content = content)
    }
}
