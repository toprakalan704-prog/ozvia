package dev.ozvia.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Official 4-color Google "G" icon vector for the "Continue with Google" sign-in button. */
object BrandIcons {
    val GoogleG: ImageVector by lazy {
        ImageVector.Builder("google_g", 20.dp, 20.dp, 48f, 48f).apply {
            // Red top arc
            addPath(
                pathData = addPathNodes("M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"),
                fill = SolidColor(Color(0xFFEA4335)),
            )
            // Blue right bar & lower-right curve
            addPath(
                pathData = addPathNodes("M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"),
                fill = SolidColor(Color(0xFF4285F4)),
            )
            // Yellow left curve
            addPath(
                pathData = addPathNodes("M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"),
                fill = SolidColor(Color(0xFFFBBC05)),
            )
            // Green bottom arc
            addPath(
                pathData = addPathNodes("M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"),
                fill = SolidColor(Color(0xFF34A853)),
            )
        }.build()
    }
}

/** Official 4-square Microsoft mark for the "Continue with Microsoft" sign-in button. */
@Composable
fun MicrosoftLogoIcon(size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val gap = this.size.minDimension * 0.095f
        val sq = (this.size.minDimension - gap) / 2f
        val s = Size(sq, sq)
        drawRect(Color(0xFFF25022), Offset(0f, 0f), s)
        drawRect(Color(0xFF7FBA00), Offset(sq + gap, 0f), s)
        drawRect(Color(0xFF00A4EF), Offset(0f, sq + gap), s)
        drawRect(Color(0xFFFFB900), Offset(sq + gap, sq + gap), s)
    }
}

/** Small stroke icon set drawn for Ozvia (24x24 grid). */
object NsIcons {
    private fun icon(name: String, vararg paths: String, stroke: Float = 1.9f): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (p in paths) {
            b.addPath(
                pathData = addPathNodes(p), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    private const val CIRCLE = "M12 3a9 9 0 1 0 0.001 0Z"

    val Shield = icon("shield", "M12 2.8 L19.5 5.6 V11.3 C19.5 15.9 16.4 19.6 12 21.2 C7.6 19.6 4.5 15.9 4.5 11.3 V5.6 Z")
    val ShieldCheck = icon("shieldCheck", "M12 2.8 L19.5 5.6 V11.3 C19.5 15.9 16.4 19.6 12 21.2 C7.6 19.6 4.5 15.9 4.5 11.3 V5.6 Z", "M8.7 12 L11 14.3 L15.4 9.8")
    val Power = icon("power", "M12 3.5 V11.5", "M7.1 6.6 A7.2 7.2 0 1 0 16.9 6.6")
    val Home = icon("home", "M4 10.5 L12 4 L20 10.5", "M6 9.2 V20 H18 V9.2", "M10 20 V14.5 H14 V20")
    val Apps = icon("apps", "M5 5 H10 V10 H5 Z", "M14 5 H19 V10 H14 Z", "M5 14 H10 V19 H5 Z", "M14 14 H19 V19 H14 Z")
    val Logs = icon("logs", "M6.5 3.5 H14 L18.5 8 V20.5 H6.5 Z", "M14 3.5 V8 H18.5", "M9.5 12.5 H15.5", "M9.5 16 H15.5")
    val Tune = icon("tune", "M4 7 H11", "M15 7 H20", "M4 17 H7", "M11 17 H20", "M13 4.5 V9.5", "M9 14.5 V19.5", "M4 12 H15", "M19 12 H20", "M17 9.5 V14.5")
    val Globe = icon("globe", CIRCLE, "M3.2 12 H20.8", "M12 3 C15 6 15 18 12 21 C9 18 9 6 12 3 Z")
    val Lock = icon("lock", "M6 11 H18 V20 H6 Z", "M8.5 11 V8.2 A3.5 3.5 0 0 1 15.5 8.2 V11", "M12 14.5 V16.5")
    val Down = icon("down", "M12 4.5 V19", "M6.5 13.5 L12 19 L17.5 13.5")
    val Up = icon("up", "M12 19.5 V5", "M6.5 10.5 L12 5 L17.5 10.5")
    val Bolt = icon("bolt", "M13 2.5 L5 13.5 H11.5 L10.5 21.5 L19 10 H12.5 Z")
    val Block = icon("block", CIRCLE, "M5.8 5.8 L18.2 18.2")
    val Search = icon("search", "M10.8 4 A6.8 6.8 0 1 0 10.81 4 Z", "M15.8 15.8 L20.5 20.5")
    val Play = icon("play", "M7.5 4.5 L19 12 L7.5 19.5 Z")
    val Refresh = icon("refresh", "M19.5 12 A7.5 7.5 0 1 1 17.3 6.7", "M19.5 4 V9 H14.5")
    val Info = icon("info", CIRCLE, "M12 11 V16.5", "M12 7.8 V7.9")
    val Chevron = icon("chevron", "M9.5 6 L15.5 12 L9.5 18")
    val Back = icon("back", "M19 12 H5", "M11 6 L5 12 L11 18")
    val Split = icon("split", "M3.5 12 H9", "M15 12 H20.5", "M9 7.5 V16.5", "M15 7.5 V16.5")
    val Clock = icon("clock", CIRCLE, "M12 7.5 V12 L15 14")
    val Trash = icon("trash", "M4.5 7 H19.5", "M9.5 7 V4.5 H14.5 V7", "M6.5 7 L7.5 20 H16.5 L17.5 7")
    val Share = icon("share", "M12 3.5 V14.5", "M7.5 8 L12 3.5 L16.5 8", "M5 12.5 V20 H19 V12.5")
    val Check = icon("check", "M5.5 12.5 L10 17 L18.5 7.5")
    val Close = icon("close", "M6.5 6.5 L17.5 17.5", "M17.5 6.5 L6.5 17.5")
    val Filter = icon("filter", "M4 5 H20 L14 12.5 V19 L10 20.5 V12.5 Z")
    val Network = icon("network", "M12 4 A2.5 2.5 0 1 0 12.01 4 Z", "M5 16 A2.5 2.5 0 1 0 5.01 16 Z", "M19 16 A2.5 2.5 0 1 0 19.01 16 Z", "M12 9 V12", "M12 12 L6.5 16.5", "M12 12 L17.5 16.5")
    val Key = icon("key", "M8 11.5 A4 4 0 1 0 8.01 11.5 Z", "M11 12.8 L19.5 4.3", "M16 7.8 L18.6 10.4")
    val Wifi = icon("wifi", "M3 9.5 C8 4.8 16 4.8 21 9.5", "M6.5 13.2 C9.6 10.3 14.4 10.3 17.5 13.2", "M12 17.6 V17.7")
    val Signal = icon("signal", "M5 19 V15.5", "M9.7 19 V12", "M14.4 19 V8.5", "M19 19 V5")
    val Heart = icon("heart", "M12 20 C5 15.5 3 12 3 9 A4.5 4.5 0 0 1 12 7 A4.5 4.5 0 0 1 21 9 C21 12 19 15.5 12 20 Z")
}
