package com.pebble.battery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Battery icons, drawn on the same grid as PmIcons (24x24, round-capped outline strokes), so they sit next to the zip's icons without a visible seam.
 * Use PmIcons for Back, Forward, Close, Check, Home, Refresh, Shield, Link, Grid, Info, Gear, Star, More; use BIcons for everything else.
 */
object BIcons {
    private fun icon(name: String, w: Float, vararg d: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            d.forEach { p ->
                addPath(PathParser().parsePathString(p).toNodes(), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = w, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()
    val Plus: ImageVector by lazy { icon("Plus", 2.4f, "M12 5v14M5 12h14") }
    val Battery: ImageVector by lazy { icon("Battery", 2.0f, "M3 8a2 2 0 0 1 2-2h11a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", "M21 10.5v3") }
    val Charging: ImageVector by lazy { icon("Charging", 2.0f, "M3 8a2 2 0 0 1 2-2h11a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", "M21 10.5v3", "M11.5 8.2L9 12h4l-2.5 3.8") }
    val Bolt: ImageVector by lazy { icon("Bolt", 2.0f, "M13 2L3 14h9l-1 8 10-12h-9z") }
    val Thermo: ImageVector by lazy { icon("Thermo", 2.0f, "M14 14.76V3.5a2.5 2.5 0 0 0-5 0v11.26a4.5 4.5 0 1 0 5 0z") }
    val Heart: ImageVector by lazy { icon("Heart", 2.0f, "M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z") }
    val Moon: ImageVector by lazy { icon("Moon", 2.0f, "M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z") }
    val Sun: ImageVector by lazy { icon("Sun", 2.0f, "M17 12a5 5 0 1 1-10 0 5 5 0 0 1 10 0z", "M12 1v2M12 21v2M4.22 4.22l1.42 1.42M18.36 18.36l1.42 1.42M1 12h2M21 12h2M4.22 19.78l1.42-1.42M18.36 5.64l1.42-1.42") }
    val Bell: ImageVector by lazy { icon("Bell", 2.0f, "M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9", "M13.73 21a2 2 0 0 1-3.46 0") }
    val Gauge: ImageVector by lazy { icon("Gauge", 2.0f, "M4.5 18a9 9 0 1 1 15 0", "M12 13l4-4") }
    val Clock: ImageVector by lazy { icon("Clock", 2.0f, "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0z", "M12 6v6l4 2") }
    val Bars: ImageVector by lazy { icon("Bars", 2.2f, "M18 20V10M12 20V4M6 20v-6") }
    val Phone: ImageVector by lazy { icon("Phone", 2.0f, "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z", "M12 18h.01") }
    val Plug: ImageVector by lazy { icon("Plug", 2.0f, "M12 22v-5", "M9 8V2", "M15 8V2", "M18 8v5a4 4 0 0 1-4 4h-4a4 4 0 0 1-4-4V8z") }
    val History: ImageVector by lazy { icon("History", 2.0f, "M1 4v6h6", "M3.51 15a9 9 0 1 0 2.13-9.36L1 10", "M12 7v5l3 2") }
    val Download: ImageVector by lazy { icon("Download", 2.0f, "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M7 10l5 5 5-5", "M12 15V3") }
    val Lock: ImageVector by lazy { icon("Lock", 2.0f, "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M7 11V7a5 5 0 0 1 10 0v4") }
    val Bluetooth: ImageVector by lazy { icon("Bluetooth", 2.0f, "M6.5 6.5l11 11L12 23V1l5.5 5.5-11 11") }
    val Eye: ImageVector by lazy { icon("Eye", 2.0f, "M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z", "M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0z") }
    val TrendDown: ImageVector by lazy { icon("TrendDown", 2.0f, "M23 18l-9.5-9.5-5 5L1 6", "M17 18h6v-6") }
    val Calendar: ImageVector by lazy { icon("Calendar", 2.0f, "M19 4H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2z", "M16 2v4M8 2v4M3 10h18") }
    val File: ImageVector by lazy { icon("File", 2.0f, "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z", "M14 2v6h6", "M16 13H8M16 17H8M10 9H8") }
    val Volume: ImageVector by lazy { icon("Volume", 2.0f, "M11 5L6 9H2v6h4l5 4V5z", "M19.07 4.93a10 10 0 0 1 0 14.14M15.54 8.46a5 5 0 0 1 0 7.07") }
    val LockOpen: ImageVector by lazy { icon("LockOpen", 2.0f, "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M7 11V7a5 5 0 0 1 9.9-1") }
    val Play: ImageVector by lazy { icon("Play", 2.0f, "M5 3l14 9-14 9z") }
    val Pause: ImageVector by lazy { icon("Pause", 2.2f, "M6 4v16M18 4v16") }
    val Next: ImageVector by lazy { icon("Next", 2.2f, "M5 4l10 8-10 8z", "M19 5v14") }
    val Prev: ImageVector by lazy { icon("Prev", 2.2f, "M19 4L9 12l10 8z", "M5 5v14") }
    val Message: ImageVector by lazy { icon("Message", 2.0f, "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z") }
    val Wifi: ImageVector by lazy { icon("Wifi", 2.0f, "M5 12.55a11 11 0 0 1 14.08 0", "M1.42 9a16 16 0 0 1 21.16 0", "M8.53 16.11a6 6 0 0 1 6.95 0", "M12 20h.01") }
    val Upload: ImageVector by lazy { icon("Upload", 2.0f, "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M17 8l-5-5-5 5", "M12 3v12") }
    val Trash: ImageVector by lazy { icon("Trash", 2.0f, "M3 6h18", "M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6", "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2") }
    val External: ImageVector by lazy { icon("External", 2.0f, "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6", "M15 3h6v6", "M10 14L21 3") }
    val Minus: ImageVector by lazy { icon("Minus", 2.4f, "M5 12h14") }
}
