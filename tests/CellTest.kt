package com.pebble.battery

import kotlin.random.Random

/** The two-cell suggestion: it must fire for a counter that steadily reports about half of the declared size, and for nothing else a real phone does. */
private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private const val T0 = 1_700_000_000_000L

/** [n] readings between [lo]% and [hi]% from a battery whose counter reports [ratio] of [design] mAh (at 100%), with [jitter] of relative noise. */
private fun readings(n: Int, design: Int, ratio: Double, jitter: Double, lo: Int = 35, hi: Int = 90, seed: Int = 1): List<Sample> {
    val r = Random(seed)
    return (0 until n).map { i ->
        val level = lo + (i * 7) % (hi - lo + 1)
        val uah = (design * 1000.0 * ratio * level / 100.0 * (1 + (if (jitter > 0.0) r.nextDouble(-jitter, jitter) else 0.0))).toLong()
        Sample(T0 + i * 60_000L, level, -400, 3900, 300, PLUG_NONE, uah, i % 3 != 0, 5_000_000L + i * 60_000L, 5_000_000L + i * 60_000L, STATUS_DISCHARGING)
    }
}

fun main() {
    for (design in listOf(3000, 4500, 5000, 6000)) {
        check("half-size counter is suspected (declared $design mAh)", CellCheck.suspectsTwoCell(readings(60, design, 0.5, 0.02), design))
        check("half-size counter with 8% noise is still suspected ($design)", CellCheck.suspectsTwoCell(readings(60, design, 0.5, 0.08), design))
        check("a counter that reports the declared size is not ($design)", !CellCheck.suspectsTwoCell(readings(60, design, 1.0, 0.03), design))
        check("a healthy battery a little under its design is not ($design, 90%)", !CellCheck.suspectsTwoCell(readings(60, design, 0.9, 0.03), design))
        check("a worn battery is not ($design, 75%)", !CellCheck.suspectsTwoCell(readings(60, design, 0.75, 0.03), design))
        check("a badly worn one is not ($design, 65%)", !CellCheck.suspectsTwoCell(readings(60, design, 0.65, 0.03), design))
        check("a counter already doubled is not ($design)", !CellCheck.suspectsTwoCell(readings(60, design, 1.0, 0.0), design))
    }
    check("an unsteady counter that averages out to half is not", !CellCheck.suspectsTwoCell(readings(60, 5000, 0.5, 0.45), 5000))
    check("too few readings say nothing", !CellCheck.suspectsTwoCell(readings(19, 5000, 0.5, 0.02), 5000))
    check("no declared size says nothing", !CellCheck.suspectsTwoCell(readings(60, 5000, 0.5, 0.02), 0))
    check("a size too small to be a phone battery says nothing", !CellCheck.suspectsTwoCell(readings(60, 500, 0.5, 0.02), 500))
    check("readings at low levels only are not used", !CellCheck.suspectsTwoCell(readings(60, 5000, 0.5, 0.02, lo = 5, hi = 25), 5000))
    check("readings with no counter say nothing", !CellCheck.suspectsTwoCell(readings(60, 5000, 0.5, 0.02).map { it.copy(uah = 0L) }, 5000))
    // old history (halved) then new (doubled): the last 400 are mixed, which must not be called steady
    val mixed = readings(30, 5000, 0.5, 0.02) + readings(30, 5000, 1.0, 0.02)
    check("a history that changed halfway is not called steady", !CellCheck.suspectsTwoCell(mixed, 5000))
    // only the latest 400 readings count
    val old = readings(500, 5000, 1.0, 0.02) + readings(400, 5000, 0.5, 0.02)
    check("only the latest readings count", CellCheck.suspectsTwoCell(old, 5000))
    println("\n$count checks, $fails failed")
    if (fails > 0) kotlin.system.exitProcess(1)
}
