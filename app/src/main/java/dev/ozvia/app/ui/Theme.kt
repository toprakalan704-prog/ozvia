package dev.ozvia.app.ui

// Ozvia theme: white, green, black and dark blue, shared with Cutvia, the websites and the launcher icon.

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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ozvia.app.R
import dev.ozvia.app.data.ThemeMode

/* ---------------------------------------------------------------- Brand */

object Brand {
    val Ink = Color(0xFF04160E)      // text on green
    val Green700 = Color(0xFF087F52) // light-mode accent, 4.9:1 on white
    val Green400 = Color(0xFF2FD08C) // dark-mode accent
    val Navy = Color(0xFF1D4A86)
    val Sky = Color(0xFF8DB9FF)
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
    bg = Color(0xFFEEF2F8), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFE3EAF4), outline = Color(0xFFD3DDEB),
    text = Color(0xFF0B1424), muted = Color(0xFF4A5B76), accent = Brand.Green700, onAccent = Color.White,
    upload = Brand.Navy, warn = Color(0xFF8A5600), bad = Color(0xFFC62F35),
)

val DarkNs = NsColors(
    dark = true,
    bg = Color(0xFF05080F), surface = Color(0xFF0B1424), surface2 = Color(0xFF17253F), outline = Color(0xFF1E2F4D),
    text = Color(0xFFF6F9FD), muted = Color(0xFFA3B3CC), accent = Brand.Green400, onAccent = Brand.Ink,
    upload = Brand.Sky, warn = Color(0xFFF5B13D), bad = Color(0xFFFF7A7E),
)

val LocalNs = staticCompositionLocalOf { DarkNs }

object Ns {
    val c: NsColors @Composable get() = LocalNs.current
}

/* ------------------------------------------------------------ Typography */

/** One UI-style scale for the new components in OneUi.kt. */
private fun manrope(weight: Int) = Font(R.font.manrope, weight = FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
private fun inter(weight: Int) = Font(R.font.inter, weight = FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Manrope for headings, Inter for everything else. Same pair as Cutvia. Both are under the SIL Open Font License. */
val Heading = FontFamily(manrope(700), manrope(800))
val Body = FontFamily(inter(400), inter(500), inter(600), inter(700))

object NsType {
    private val f = Body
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

private fun head(size: Double, line: Int) = TextStyle(fontFamily = Heading, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
private fun body(size: Double, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = Body, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val type = Typography(
    displaySmall = head(32.0, 38),
    headlineLarge = head(28.0, 34),
    headlineMedium = head(24.0, 30),
    headlineSmall = head(20.0, 26),
    titleLarge = body(18.0, 23, FontWeight.SemiBold),
    titleMedium = body(15.5, 20, FontWeight.SemiBold),
    titleSmall = body(13.0, 17, FontWeight.SemiBold),
    bodyLarge = body(15.0, 21),
    bodyMedium = body(14.0, 19),
    bodySmall = body(13.0, 18),
    labelLarge = body(14.0, 18, FontWeight.SemiBold),
    labelMedium = body(12.5, 16, FontWeight.SemiBold),
    labelSmall = body(11.5, 15, FontWeight.SemiBold),
)

/* ---------------------------------------------------------------- Shape */

object NsShape {
    val Card = RoundedCornerShape(20.dp)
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
