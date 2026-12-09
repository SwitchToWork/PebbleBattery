package com.pebble.battery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Icons for the Insight pages, drawn on the same 24 px grid with a round 2 px stroke as [BIcons] and the Pebble set. */
object XIcons {
    private fun icon(name: String, vararg d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            d.forEach { p ->
                addPath(PathParser().parsePathString(p).toNodes(), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()

    val Trend: ImageVector by lazy { icon("Trend", "M3 17l6-6 4 4 8-8", "M15 7h6v6") }
    val Columns: ImageVector by lazy { icon("Columns", "M6 20V11", "M12 20V4", "M18 20v-6") }
    val Expand: ImageVector by lazy { icon("Expand", "M15 3h6v6", "M9 21H3v-6", "M21 3l-7 7", "M3 21l7-7") }
    val Shrink: ImageVector by lazy { icon("Shrink", "M4 14h6v6", "M20 10h-6V4", "M14 10l7-7", "M3 21l7-7") }
    val ZoomIn: ImageVector by lazy { icon("ZoomIn", "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z", "M21 21l-4.3-4.3", "M11 8v6", "M8 11h6") }
    val ZoomOut: ImageVector by lazy { icon("ZoomOut", "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z", "M21 21l-4.3-4.3", "M8 11h6") }
    val Sun: ImageVector by lazy { icon("Sun", "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z", "M12 2v2", "M12 20v2", "M4.9 4.9l1.4 1.4", "M17.7 17.7l1.4 1.4", "M2 12h2", "M20 12h2", "M4.9 19.1l1.4-1.4", "M17.7 6.3l1.4-1.4") }
    val Moon: ImageVector by lazy { icon("Moon", "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z") }
    val Zzz: ImageVector by lazy { icon("Zzz", "M4 5h6L4 12h6", "M13 12h5l-5 6h5") }
    val Eye: ImageVector by lazy { icon("Eye", "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z", "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z") }
    val Plug: ImageVector by lazy { icon("Plug", "M9 2v6", "M15 2v6", "M6 8h12v4a6 6 0 0 1-12 0V8z", "M12 18v4") }
}
