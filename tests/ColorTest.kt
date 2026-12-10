package com.pebble.battery

import kotlin.math.abs

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private fun ch(c: Long, shift: Int) = ((c shr shift) and 0xFF).toInt()
private fun close(a: Long, b: Long, tol: Int = 1) = listOf(16, 8, 0).all { abs(ch(a, it) - ch(b, it)) <= tol }

fun main() {
    // ---------------------------------------------------------------- hex
    check("six digits with #", CoreColor.parseHex("#1B6EF3") == 0xFF1B6EF3L)
    check("six digits without #, lower case", CoreColor.parseHex("1b6ef3") == 0xFF1B6EF3L)
    check("three digits", CoreColor.parseHex("#abc") == 0xFFAABBCCL && CoreColor.parseHex("F00") == 0xFFFF0000L)
    check("spaces around it", CoreColor.parseHex("  #FFF  ") == 0xFFFFFFFFL)
    check("bad input", listOf("", "#", "#12", "#12345", "#1234567", "zzzzzz", "#12 456", "#GGGGGG", "0x1B6EF3").all { CoreColor.parseHex(it) == null })
    check("to hex", CoreColor.toHex(0xFF1B6EF3L) == "#1B6EF3" && CoreColor.toHex(0xFF000000L) == "#000000" && CoreColor.toHex(0xFF0A0B0CL) == "#0A0B0C")
    check("hex round trip", listOf(0xFF1B6EF3L, 0xFF12B76AL, 0xFFEC4899L, 0xFF000001L).all { CoreColor.parseHex(CoreColor.toHex(it)) == it })

    // ---------------------------------------------------------------- hsv
    run {
        val red = CoreColor.toHsv(0xFFFF0000L); val green = CoreColor.toHsv(0xFF00FF00L); val blue = CoreColor.toHsv(0xFF0000FFL)
        check("pure red, green and blue hues", red.h == 0f && abs(green.h - 120f) < 0.01f && abs(blue.h - 240f) < 0.01f && red.s == 1f && red.v == 1f)
        val grey = CoreColor.toHsv(0xFF808080L); val black = CoreColor.toHsv(0xFF000000L); val white = CoreColor.toHsv(0xFFFFFFFFL)
        check("grey, black and white have no saturation", grey.s == 0f && black.s == 0f && black.v == 0f && white.s == 0f && white.v == 1f)
        check("from hsv gives the primaries", CoreColor.fromHsv(0f, 1f, 1f) == 0xFFFF0000L && CoreColor.fromHsv(120f, 1f, 1f) == 0xFF00FF00L && CoreColor.fromHsv(240f, 1f, 1f) == 0xFF0000FFL)
        check("hue wraps", CoreColor.fromHsv(360f, 1f, 1f) == 0xFFFF0000L && CoreColor.fromHsv(-120f, 1f, 1f) == 0xFF0000FFL && CoreColor.fromHsv(480f, 1f, 1f) == 0xFF00FF00L)
        check("values are clamped", CoreColor.fromHsv(0f, 2f, 3f) == 0xFFFF0000L && CoreColor.fromHsv(0f, -1f, -1f) == 0xFF000000L)
        check("no saturation is grey", CoreColor.fromHsv(200f, 0f, 0.5f).let { ch(it, 16) == ch(it, 8) && ch(it, 8) == ch(it, 0) })
        var worst = 0
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            val c = 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
            val h = CoreColor.toHsv(c); val back = CoreColor.fromHsv(h.h, h.s, h.v)
            worst = maxOf(worst, abs(ch(c, 16) - ch(back, 16)), abs(ch(c, 8) - ch(back, 8)), abs(ch(c, 0) - ch(back, 0)))
        }
        check("hsv round trip is within one step on 4096 colours", worst <= 1, "worst $worst")
    }

    // ---------------------------------------------------------------- contrast
    run {
        check("black on white is 21 to 1", abs(CoreColor.contrast(0xFF000000L, 0xFFFFFFFFL) - 21.0) < 0.01)
        check("a colour against itself is 1", abs(CoreColor.contrast(0xFF1B6EF3L, 0xFF1B6EF3L) - 1.0) < 1e-9)
        check("luminance of white and black", abs(CoreColor.luminance(0xFFFFFFFFL) - 1.0) < 1e-6 && CoreColor.luminance(0xFF000000L) == 0.0)
    }

    // ---------------------------------------------------------------- fit
    run {
        val light = 0xFFFFFFFFL; val dark = 0xFF242527L
        val keep = listOf(0xFF1B6EF3L, 0xFF8B5CF6L, 0xFFD97706L, 0xFF4C6B2FL)
        check("a colour that already stands out on light is left alone", keep.all { CoreColor.fit(it, false) == it })
        val liked = listOf(0xFFFFEB3BL, 0xFFFFFF00L, 0xFFFFFFFFL, 0xFFF5F5F5L, 0xFFAEEA00L, 0xFF80DEEAL)
        check("pale colours are darkened on a light theme until they stand out", liked.all { CoreColor.contrast(CoreColor.fit(it, false), light) >= 3.0 }, liked.map { CoreColor.toHex(CoreColor.fit(it, false)) }.toString())
        val yellow = CoreColor.toHsv(CoreColor.fit(0xFFFFEB3BL, false)); val y0 = CoreColor.toHsv(0xFFFFEB3BL)
        check("the hue stays", abs(yellow.h - y0.h) < 8f, "${yellow.h} vs ${y0.h}")
        val darkish = listOf(0xFF000000L, 0xFF101010L, 0xFF0D1B4CL, 0xFF0000FFL, 0xFF1A237EL, 0xFF3E2723L)
        check("dark colours are lightened on a dark theme until they stand out", darkish.all { CoreColor.contrast(CoreColor.fit(it, true), dark) >= 3.0 }, darkish.map { CoreColor.toHex(CoreColor.fit(it, true)) }.toString())
        val blue = CoreColor.toHsv(CoreColor.fit(0xFF0000FFL, true))
        check("pure blue on a dark theme keeps a blue hue", abs(blue.h - 240f) < 20f, "${blue.h}")
        check("a bright colour on a dark theme is left alone", CoreColor.fit(0xFFFFEB3BL, true) == 0xFFFFEB3BL)
        check("the result is opaque", CoreColor.fit(0x00123456L, false) ushr 24 == 0xFFL)
        var allOk = true
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val c = 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
            if (CoreColor.contrast(CoreColor.fit(c, false), light) < 3.0 || CoreColor.contrast(CoreColor.fit(c, true), dark) < 3.0) allOk = false
        }
        check("every one of 216 colours ends up readable on both themes", allOk)
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
