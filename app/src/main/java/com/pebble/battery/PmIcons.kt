package com.pebble.battery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Icons copied from PackageMe (assets/www/index.html + app.js SVG table): 24x24, 2px round-capped outline strokes.
 * The SVG path data is used as-is; Icon() tints them with the current theme.
 */
object PmIcons {
    private fun icon(name: String, w: Float, fill: Boolean, vararg d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            d.forEach { p ->
                addPath(
                    PathParser().parsePathString(p).toNodes(),
                    fill = if (fill) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
    val Back: ImageVector by lazy { icon("Back", 2.2f, false, "M15 18l-6-6 6-6") }
    val Forward: ImageVector by lazy { icon("Forward", 2.2f, false, "M9 18l6-6-6-6") }
    val Chevron: ImageVector by lazy { icon("Chevron", 2.2f, false, "M9 18l6-6-6-6") }
    val Home: ImageVector by lazy { icon("Home", 2.0f, false, "M3 9l9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", "M9 22V12h6v10") }
    val Refresh: ImageVector by lazy { icon("Refresh", 2.0f, false, "M23 4v6h-6", "M20.49 15a9 9 0 1 1-2.12-9.36L23 10") }
    val Shield: ImageVector by lazy { icon("Shield", 2.0f, false, "M12 3l7 3v6c0 4.2-2.9 7.9-7 9-4.1-1.1-7-4.8-7-9V6z", "M9 12l2.5 2.5 4-4.5") }
    val Link: ImageVector by lazy { icon("Link", 2.0f, false, "M10 13a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1", "M14 11a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1") }
    val Close: ImageVector by lazy { icon("Close", 2.4f, false, "M18 6L6 18M6 6l12 12") }
    val Check: ImageVector by lazy { icon("Check", 2.6f, false, "M20 6L9 17l-5-5") }
    val Grid: ImageVector by lazy { icon("Grid", 2.0f, false, "M4.5 3h4A1.5 1.5 0 0 1 10 4.5v4A1.5 1.5 0 0 1 8.5 10h-4A1.5 1.5 0 0 1 3 8.5v-4A1.5 1.5 0 0 1 4.5 3z", "M15.5 3h4A1.5 1.5 0 0 1 21 4.5v4a1.5 1.5 0 0 1-1.5 1.5h-4A1.5 1.5 0 0 1 14 8.5v-4A1.5 1.5 0 0 1 15.5 3z", "M4.5 14h4A1.5 1.5 0 0 1 10 15.5v4A1.5 1.5 0 0 1 8.5 21h-4A1.5 1.5 0 0 1 3 19.5v-4A1.5 1.5 0 0 1 4.5 14z", "M15.5 14h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1-1.5 1.5h-4a1.5 1.5 0 0 1-1.5-1.5v-4A1.5 1.5 0 0 1 15.5 14z") }
    val Info: ImageVector by lazy { icon("Info", 2.0f, false, "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0z", "M12 11v5", "M12 8h.01") }
    val Gear: ImageVector by lazy { icon("Gear", 2.0f, false, "M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0z", "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1 0 2.83 2 2 0 0 1-2.83 0l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-2 2 2 2 0 0 1-2-2v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83 0 2 2 0 0 1 0-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1-2-2 2 2 0 0 1 2-2h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 0-2.83 2 2 0 0 1 2.83 0l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 2-2 2 2 0 0 1 2 2v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 0 2 2 0 0 1 0 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 2 2 2 2 0 0 1-2 2h-.09a1.65 1.65 0 0 0-1.51 1z") }
    /** PackageMe star (filled form is used for a saved favourite). */
    private const val STAR = "M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5-5.8-3-5.8 3 1.1-6.5L2.6 9.4l6.5-.9z"
    val Star: ImageVector by lazy { icon("Star", 2f, false, STAR) }
    val StarFilled: ImageVector by lazy { icon("StarFilled", 2f, true, STAR) }
    /** Three dots (menu). Drawn thick so the round caps read as dots. */
    val More: ImageVector by lazy { icon("More", 3.4f, false, "M12 5.5h.01", "M12 12h.01", "M12 18.5h.01") }
    val Telegram: ImageVector by lazy { icon("Telegram", 0f, true, "M21.9 4.3 18.6 20c-.2 1.1-.9 1.3-1.8.8l-4.9-3.6-2.4 2.3c-.3.3-.5.5-1 .5l.4-5 9.1-8.2c.4-.4-.1-.6-.6-.2L6.1 13.4l-4.8-1.5c-1-.3-1.1-1 .2-1.5l18.9-7.3c.9-.3 1.6.2 1.5 1.2z") }
}
