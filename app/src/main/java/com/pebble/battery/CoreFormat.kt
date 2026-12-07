package com.pebble.battery

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Text formatting for numbers and durations. Pure, so it is tested on the JVM. */

fun fmtDur(ms: Long): String {
    val m = ms.coerceAtLeast(0) / 60_000
    return when {
        m < 1 -> "<1m"
        m < 60 -> "${m}m"
        m < 24 * 60 -> "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m"
        else -> "${m / 1440}d ${(m % 1440) / 60}h"
    }
}

/** "47m 52s", "6h 06m", "0s": like fmtDur but with seconds under an hour. */
fun fmtDurS(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return when {
        h >= 24 -> "${h / 24}d ${h % 24}h"
        h >= 1 -> "${h}h ${m.toString().padStart(2, '0')}m"
        m >= 1 -> "${m}m ${s.toString().padStart(2, '0')}s"
        else -> "${s}s"
    }
}

fun fmtMin(min: Int): String = fmtDur(min.toLong() * 60_000)

fun fmtMah(mAh: Int): String = String.format(Locale.US, "%,d mAh", mAh)

fun fmtW(w: Double): String = if (w < 0.05) "<0.1 W" else String.format(Locale.US, "%.1f W", w)

fun cToF(c: Double): Double = c * 9.0 / 5.0 + 32.0

fun fmtTemp(tenthC: Int, f: Boolean): String {
    val c = tenthC / 10.0
    return if (f) String.format(Locale.US, "%.1f°F", cToF(c)) else String.format(Locale.US, "%.1f°C", c)
}

fun fmtPct1(v: Double): String = String.format(Locale.US, "%.1f%%", v)

fun fmtMa(mA: Int): String = String.format(Locale.US, "%s%,d mA", if (mA >= 0) "+" else "-", abs(mA))

/** Whole-number percent from a 0..1 share. */
fun pctOf(part: Double, whole: Double): Int = if (whole <= 0) 0 else (part * 100 / whole).roundToInt()

fun fmtBytes(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", b / 1024.0 / 1024.0)
}

/** One word for a health percentage. */
fun healthWord(percent: Int): String = when { percent <= 0 -> "Unknown"; percent >= 90 -> "Excellent"; percent >= 80 -> "Good"; percent >= 70 -> "Fair"; else -> "Worn" }
