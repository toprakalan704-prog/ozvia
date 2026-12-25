package dev.ozvia.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The Ozvia mark: a wall split in two with a path slipping through the gap.
// Geometry lives on a 108x108 grid, the same as the launcher icon.

/**
 * The Ozvia mark. [split] 0..1 pushes the two halves of the wall further apart (the gap opening),
 * [check] 0..1 draws the path through it, and [glow] adds a soft halo behind.
 * Colours follow the theme unless given.
 */
@Composable
fun OzviaMark(
    size: Dp,
    modifier: Modifier = Modifier,
    split: Float = 0f,
    check: Float = 1f,
    glow: Float = 0f,
    wall: Color = Ns.c.text,
    path: Color = Ns.c.accent,
) {
    Canvas(modifier.size(size)) { drawMark(split, check, glow, wall, path) }
}

fun DrawScope.drawMark(split: Float, check: Float, glow: Float, wall: Color, path: Color) {
    val k = size.minDimension / 108f
    val open = split * 10f * k
    if (glow > 0f) {
        drawCircle(
            Brush.radialGradient(listOf(path.copy(alpha = 0.26f * glow), Color.Transparent), center = Offset(54f * k, 54f * k), radius = 60f * k),
            radius = 60f * k, center = Offset(54f * k, 54f * k),
        )
    }
    val r = CornerRadius(8f * k, 8f * k)
    drawRoundRect(wall, topLeft = Offset(46f * k, 8f * k - open), size = Size(16f * k, 36f * k), cornerRadius = r)
    drawRoundRect(wall, topLeft = Offset(46f * k, 64f * k + open), size = Size(16f * k, 36f * k), cornerRadius = r)
    if (check > 0f) {
        val full = Path().apply {
            moveTo(12f * k, 72f * k)
            cubicTo(30f * k, 72f * k, 36f * k, 54f * k, 54f * k, 54f * k)
            cubicTo(72f * k, 54f * k, 78f * k, 36f * k, 96f * k, 36f * k)
        }
        val drawn = if (check >= 1f) full else Path().also { out ->
            val m = PathMeasure(); m.setPath(full, false)
            m.getSegment(0f, m.length * check.coerceIn(0f, 1f), out, true)
        }
        drawPath(drawn, path, style = Stroke(width = 11f * k, cap = StrokeCap.Round))
    }
}

/** Lowercase wordmark, as on the website and launcher. */
@Composable
fun Wordmark(fontSize: Int = 26, modifier: Modifier = Modifier) {
    val c = Ns.c
    Text("ozvia", color = c.text, fontFamily = Heading, fontWeight = FontWeight.ExtraBold, fontSize = fontSize.sp, letterSpacing = (-0.6).sp, modifier = modifier)
}

/** Mark + wordmark in a row, for toolbars. */
@Composable
fun OzviaLogo(modifier: Modifier = Modifier, markSize: Dp = 26.dp, fontSize: Int = 22) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OzviaMark(markSize)
        Spacer(Modifier.size(8.dp))
        Wordmark(fontSize)
    }
}

/** Cold-start intro: the gap closes in, the path draws through it, the wordmark fades in. ~1.2 s. */
@Composable
fun IntroSplash(onDone: () -> Unit) {
    val split = remember { Animatable(1f) }
    val check = remember { Animatable(0f) }
    val text = remember { Animatable(0f) }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { glow.animateTo(1f, tween(900)) }
        split.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
        launch { text.animateTo(1f, tween(380)) }
        check.animateTo(1f, tween(420, easing = LinearEasing))
        delay(380)
        onDone()
    }
    SplashFrame(split.value, check.value, text.value, glow.value)
}

@Composable
fun SplashFrame(split: Float, check: Float, textAlpha: Float, glow: Float) {
    val c = Ns.c
    Box(Modifier.fillMaxSize().background(c.bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            OzviaMark(120.dp, split = split, check = check, glow = glow)
            Spacer(Modifier.height(28.dp))
            Box(Modifier.alpha(textAlpha)) { Wordmark(40) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.alpha(textAlpha)) {
                Text("Local  ·  Private  ·  Free", color = c.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
