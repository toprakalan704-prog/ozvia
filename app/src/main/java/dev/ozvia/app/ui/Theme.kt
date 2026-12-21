package dev.ozvia.app.ui

// Ozvia theme, One UI 9.5 style.
// Keeps the names the screens already use (NsColors, LightNs/DarkNs, LocalNs, Ns.c, NexTheme)
// and every Material text style the 0.3.x screens rely on, with the new palette and shapes.
//
//  - One UI surfaces: grey page + flat white cards (light), true black + dark grey cards (dark).
//  - ONE brand green shared by the launcher icon, the mark, the UI and the notification.
//  - NsType: One UI-style scale for new screens (OneUi.kt). FontFamily.Default renders
//    as Samsung's own One UI font on Galaxy phones.

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.data.ThemeMode

/* ---------------------------------------------------------------- Brand */

object Brand {
    val Green900 = Color(0xFF003822)
    val Green700 = Color(0xFF087F52) // light-mode accent, 4.9:1 on white
    val Green600 = Color(0xFF0FA36A) // launcher icon background
    val Green400 = Color(0xFF2FD08C) // dark-mode accent
    val Green200 = Color(0xFFA6EFCB)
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
    /** Soft accent fill behind the status mark or a selected preset. */
    val accentSoft: Color = accent.copy(alpha = if (dark) 0.16f else 0.10f),
)

val LightNs = NsColors(
    dark = false,
    bg = Color(0xFFF3F3F5), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEBEBEF), outline = Color(0xFFE4E4E8),
    text = Color(0xFF111114), muted = Color(0xFF6B6B72), accent = Brand.Green700, onAccent = Color.White,
    upload = Color(0xFF5B6B85), warn = Color(0xFF9A6000), bad = Color(0xFFD93A3A),
)

val DarkNs = NsColors(
    dark = true,
    bg = Color(0xFF000000), surface = Color(0xFF17171A), surface2 = Color(0xFF242428), outline = Color(0xFF2A2A2F),
    text = Color(0xFFF2F2F5), muted = Color(0xFF9A9AA2), accent = Brand.Green400, onAccent = Brand.Green900,
    upload = Color(0xFF8FA3C2), warn = Color(0xFFF5B13D), bad = Color(0xFFFF6B6B),
)

val LocalNs = staticCompositionLocalOf { DarkNs }

object Ns {
    val c: NsColors @Composable get() = LocalNs.current
}

/* ------------------------------------------------------------ Typography */

/** One UI-style scale for the new components in OneUi.kt. */
object NsType {
    private val f = FontFamily.Default
    val LargeTitle = TextStyle(fontFamily = f, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
    val ToolbarTitle = TextStyle(fontFamily = f, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val Hero = TextStyle(fontFamily = f, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val RowTitle = TextStyle(fontFamily = f, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
    val RowSub = TextStyle(fontFamily = f, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    val GroupHeader = TextStyle(fontFamily = f, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
    val Figure = TextStyle(fontFamily = f, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val Label = TextStyle(fontFamily = f, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val Button = TextStyle(fontFamily = f, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
}

/** Material styles the existing screens use, kept so 0.3.x layouts don't shift. */
private val type = Typography(
    displaySmall = NsType.LargeTitle,
    headlineLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
)

/* ---------------------------------------------------------------- Shape */

object NsShape {
    val Card = RoundedCornerShape(26.dp)
    val Button = RoundedCornerShape(50)
    val Chip = RoundedCornerShape(18.dp)
    val Input = RoundedCornerShape(16.dp)
}

/* ---------------------------------------------------------------- Theme */

@Composable
fun NexTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val ns = if (dark) DarkNs else LightNs
    val scheme = if (dark) darkColorScheme(
        primary = ns.accent, onPrimary = ns.onAccent, secondary = ns.upload, background = ns.bg, surface = ns.surface,
        surfaceVariant = ns.surface2, onSurface = ns.text, onSurfaceVariant = ns.muted, outline = ns.outline, error = ns.bad,
        surfaceContainerHighest = ns.surface2, surfaceContainer = ns.surface,
    ) else lightColorScheme(
        primary = ns.accent, onPrimary = ns.onAccent, secondary = ns.upload, background = ns.bg, surface = ns.surface,
        surfaceVariant = ns.surface2, onSurface = ns.text, onSurfaceVariant = ns.muted, outline = ns.outline, error = ns.bad,
        surfaceContainerHighest = ns.surface2, surfaceContainer = ns.surface,
    )
    CompositionLocalProvider(LocalNs provides ns) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/** Endless decorative animations. Screenshot tests turn this off so frames settle. */
object Motion { @Volatile var enabled = true }
