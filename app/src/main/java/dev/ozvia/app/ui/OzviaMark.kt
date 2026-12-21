package dev.ozvia.app.ui

// The Ozvia mark: a path slipping through a gap in a wall.
// Drawn in code so it stays sharp at any size and follows the theme.
// Geometry is on a 108×108 grid, the same as the launcher icon.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun OzviaMark(
    size: Dp,
    modifier: Modifier = Modifier,
    wall: Color = Ns.c.text,
    path: Color = Ns.c.accent,
) {
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 108f
        val r = CornerRadius(8f * k, 8f * k)
        // Two halves of the wall, with the gap in the middle.
        drawRoundRect(wall, topLeft = Offset(46f * k, 8f * k), size = Size(16f * k, 36f * k), cornerRadius = r)
        drawRoundRect(wall, topLeft = Offset(46f * k, 64f * k), size = Size(16f * k, 36f * k), cornerRadius = r)
        // The path through it.
        val p = Path().apply {
            moveTo(12f * k, 72f * k)
            cubicTo(30f * k, 72f * k, 36f * k, 54f * k, 54f * k, 54f * k)
            cubicTo(72f * k, 54f * k, 78f * k, 36f * k, 96f * k, 36f * k)
        }
        drawPath(p, path, style = Stroke(width = 11f * k, cap = StrokeCap.Round))
    }
}

/** Mark + lowercase wordmark, for the Home toolbar and the splash screen. */
@Composable
fun OzviaLogo(modifier: Modifier = Modifier, markSize: Dp = 26.dp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OzviaMark(markSize)
        Spacer(Modifier.width(8.dp))
        Text(
            "ozvia",
            style = NsType.ToolbarTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
            color = Ns.c.text,
        )
    }
}
