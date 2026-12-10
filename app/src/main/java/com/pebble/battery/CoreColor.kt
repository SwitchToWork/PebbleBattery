package com.pebble.battery

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colour maths for the custom accent picker. A colour is an ARGB Long (0xFFRRGGBB), like Settings.customAccent. */
object CoreColor {
    /** Hue 0 to 360, saturation and brightness 0 to 1. */
    class Hsv(val h: Float, val s: Float, val v: Float)

    private fun r(c: Long) = ((c shr 16) and 0xFF).toInt()
    private fun g(c: Long) = ((c shr 8) and 0xFF).toInt()
    private fun b(c: Long) = (c and 0xFF).toInt()
    private fun rgb(r: Int, g: Int, b: Int): Long = 0xFF000000L or (r.coerceIn(0, 255).toLong() shl 16) or (g.coerceIn(0, 255).toLong() shl 8) or b.coerceIn(0, 255).toLong()

    fun toHsv(argb: Long): Hsv {
        val rf = r(argb) / 255f; val gf = g(argb) / 255f; val bf = b(argb) / 255f
        val mx = max(rf, max(gf, bf)); val mn = min(rf, min(gf, bf)); val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == rf -> 60f * (((gf - bf) / d) % 6f)
            mx == gf -> 60f * ((bf - rf) / d + 2f)
            else -> 60f * ((rf - gf) / d + 4f)
        }
        return Hsv(if (h < 0f) h + 360f else h, if (mx == 0f) 0f else d / mx, mx)
    }

    fun fromHsv(h: Float, s: Float, v: Float): Long {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f); val vv = v.coerceIn(0f, 1f)
        val c = vv * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = vv - c
        val (rp, gp, bp) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return rgb(((rp + m) * 255f).roundToInt(), ((gp + m) * 255f).roundToInt(), ((bp + m) * 255f).roundToInt())
    }

    fun toHex(argb: Long): String = String.format("#%02X%02X%02X", r(argb), g(argb), b(argb))

    /** "#1B6EF3", "1b6ef3", "#abc" and "abc" all work; anything else gives null. */
    fun parseHex(text: String): Long? {
        var t = text.trim().removePrefix("#")
        if (t.length == 3) t = t.map { "$it$it" }.joinToString("")
        if (t.length != 6 || !t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return 0xFF000000L or t.toLong(16)
    }

    private fun lin(v: Int): Double { val c = v / 255.0; return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4) }

    /** Relative luminance as in WCAG, 0 (black) to 1 (white). */
    fun luminance(argb: Long): Double = 0.2126 * lin(r(argb)) + 0.7152 * lin(g(argb)) + 0.0722 * lin(b(argb))

    fun contrast(a: Long, b: Long): Double { val la = luminance(a); val lb = luminance(b); return (max(la, lb) + 0.05) / (min(la, lb) + 0.05) }

    private const val LIGHT_CARD = 0xFFFFFFFFL
    private const val DARK_CARD = 0xFF242527L

    /**
     * The accent is used as text, icons and thin lines on the cards, so a colour that nearly matches the card (a pale yellow on white, a navy on a dark card) would
     * vanish. This returns the colour itself when it stands out enough (contrast 3 to 1, the level the guidelines ask for large text and icons), and otherwise the
     * nearest colour of the same hue that does: darker on a light theme, lighter on a dark one.
     */
    fun fit(argb: Long, dark: Boolean, minContrast: Double = 3.0): Long {
        val color = argb or 0xFF000000L
        val bg = if (dark) DARK_CARD else LIGHT_CARD
        if (contrast(color, bg) >= minContrast) return color
        val hsv = toHsv(color)
        if (dark) {
            var v = hsv.v
            for (i in 0 until 40) { v = min(1f, v + 0.03f); val c = fromHsv(hsv.h, hsv.s, v); if (contrast(c, bg) >= minContrast) return c; if (v >= 1f) break }
            var s = hsv.s
            for (i in 0 until 40) { s = max(0f, s - 0.04f); val c = fromHsv(hsv.h, s, 1f); if (contrast(c, bg) >= minContrast) return c; if (s <= 0f) break }
            return 0xFFFFFFFFL
        }
        var v = hsv.v
        for (i in 0 until 40) { v = max(0f, v - 0.03f); val c = fromHsv(hsv.h, hsv.s, v); if (contrast(c, bg) >= minContrast) return c; if (v <= 0f) break }
        return 0xFF000000L
    }
}
