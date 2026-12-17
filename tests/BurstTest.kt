package com.pebble.battery

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Short screen-on bursts on phones whose charge counter lags the clock. A counter that updates every 15/30/60 s books the charge of a burst to the screen-off time that follows it,
 * which used to make Active read 10 to 45% low and Idle 35 to 210% high while the 24 h average stayed right. These runs replay a phone the way the Hub stores readings
 * (MoveTracker included) and compare what Rates shows with what the simulated battery really drew.
 */
private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }
private fun sm(t: Long, uah: Long, screen: Boolean, level: Int = 80) = Sample(t, level, -500, 3900, 310, PLUG_NONE, uah, screen, 5_000_000L + t, 5_000_000L + t, STATUS_DISCHARGING)

private const val T0 = 1_700_000_000_000L
private const val H = 3_600_000.0
private const val CAP = 5000

private enum class G(val label: String) { SMOOTH("smooth"), STEP1("1 mAh steps"), HELD15("every 15 s"), HELD30("every 30 s"), HELD60("every 60 s"), NONE_CURRENT("no counter") }

private class Ph(val gauge: G, seed: Int) {
    val rnd = Random(seed)
    var q = CAP * 0.9
    var heldUah = 0L; var heldAt = -1
    var up = 5_000_000L
    var onMah = 0.0; var offMah = 0.0; var onMs = 0L; var offMs = 0L
    fun truth(screen: Boolean, sec: Int) = if (screen) 650.0 + 120 * Math.sin(sec / 37.0) else if (sec % 613 < 31) 300.0 else 30.0
    fun uah(sec: Int): Long = when (gauge) {
        G.SMOOTH -> (q * 1000).toLong()
        G.STEP1 -> (floor(q) * 1000).toLong()
        G.HELD15, G.HELD30, G.HELD60 -> {
            val p = when (gauge) { G.HELD15 -> 15; G.HELD30 -> 30; else -> 60 }
            if (heldAt < 0 || sec - heldAt >= p) { heldAt = sec; heldUah = (q * 1000).toLong() }
            heldUah
        }
        G.NONE_CURRENT -> 0L
    }
    fun reading(sec: Int, screen: Boolean, i: Double): Sample {
        val noise = rnd.nextDouble(-1.0, 1.0) * (if (screen) 90.0 else 6.0)
        val mA = -(i + noise).roundToInt()
        val lvl = (100.0 * q / CAP).roundToInt()
        return Sample(T0 + sec * 1000L, lvl, mA, 3900, 310, PLUG_NONE, uah(sec), screen, up, 5_000_000L + sec * 1000L, STATUS_DISCHARGING)
    }
    fun advance(screen: Boolean, i: Double) {
        q -= i / 3600.0; up += if (screen) 1000 else 200
        if (screen) { onMah += i / 3600.0; onMs += 1000 } else { offMah += i / 3600.0; offMs += 1000 }
    }
}

private class Res(val onTruth: Double, val offTruth: Double, val onShown: Double?, val offShown: Double?, val avgTruth: Double, val avgShown: Double?)

/** plan in seconds */
private fun run(g: G, plan: List<Pair<Boolean, Int>>, seed: Int = 1): Res {
    val ph = Ph(g, seed)
    val curLog = CurrentLog()
    val tracker = MoveTracker()
    val stored = ArrayList<Sample>()
    val total = plan.sumOf { it.second }
    var idx = 0; var left = plan[0].second
    var prevScreen = plan.first().first
    var onShown: Double? = null; var offShown: Double? = null; var avgShown: Double? = null
    for (sec in 0..total) {
        val screen = plan[idx].first
        val i = ph.truth(screen, sec)
        val read = screen || sec % 60 == 0 || screen != prevScreen || sec == 0
        if (read) {
            val s = ph.reading(sec, screen, i)
            curLog.add(s.t, s.mA.toFloat())
            val prev = stored.lastOrNull()
            val changed = prev == null || s.level != prev.level || s.screen != prev.screen
            val routine = prev == null || s.t - prev.t >= 48_000L || changed
            val mv = tracker.onRead(s, prev)
            if (mv != null) stored.add(mv)
            if (routine && stored.lastOrNull() !== s) stored.add(s)
            if (sec == total) {
                val fine = curLog.snapshot()
                val w = if (stored.last().t < s.t) stored + s else stored
                val w1 = RateCalc.window(w, T0, s.t, fine = fine)
                val w24 = RateCalc.window(w, s.t - 24 * 3_600_000L, s.t, fine = fine)
                val d = RateCalc.refine(null, w1, w24, s.level, CAP)
                onShown = d?.onPctPerH?.takeIf { it >= 0.05 }; offShown = d?.offPctPerH?.takeIf { it >= 0.05 }; avgShown = d?.pctPerH
            }
        }
        prevScreen = screen
        if (sec == total) break
        ph.advance(screen, i)
        left--
        if (left <= 0 && idx + 1 < plan.size) { idx++; left = plan[idx].second }
    }
    val onT = ph.onMah * 100.0 / CAP / (ph.onMs / H)
    val offT = ph.offMah * 100.0 / CAP / (ph.offMs / H)
    val avgT = (ph.onMah + ph.offMah) * 100.0 / CAP / ((ph.onMs + ph.offMs) / H)
    return Res(onT, offT, onShown, offShown, avgT, avgShown)
}

private fun burstPlan(onS: Int, offS: Int, hours: Double): List<Pair<Boolean, Int>> {
    val out = ArrayList<Pair<Boolean, Int>>()
    var t = 0; val end = (hours * 3600).toInt()
    var k = 0
    while (t < end) {
        out.add(false to offS + (k % 3) * 40); out.add(true to onS + (k % 4) * 15)
        t += offS + (k % 3) * 40 + onS + (k % 4) * 15; k++
    }
    return out
}

private fun errPct(shown: Double?, truth: Double): Double = if (shown == null) Double.NaN else (shown - truth) / truth * 100.0
private fun fmt(e: Double) = if (e.isNaN()) "none" else "%+.1f%%".format(e)

private val PATTERNS = listOf(40 to 240, 60 to 300, 90 to 600, 30 to 120)

private fun accuracy() {
    println("--- Active and Idle on short bursts, by counter type (error against what the simulated battery really drew)")
    // How far each is allowed to be off. The held counters keep a small, known Idle shortfall (the charge of a burst's last seconds lands after the screen went off).
    class Tol(val on: Double, val off: Double, val avg: Double)
    val tol = mapOf(
        G.SMOOTH to Tol(4.0, 8.0, 3.0), G.STEP1 to Tol(5.0, 8.0, 3.0),
        G.HELD15 to Tol(6.0, 16.0, 3.0), G.HELD30 to Tol(6.0, 18.0, 3.0), G.HELD60 to Tol(7.0, 20.0, 3.0),
    )
    for ((on, off) in PATTERNS) for (g in tol.keys) for (seed in 1..2) {
        val r = run(g, burstPlan(on, off, 3.0), seed)
        val eOn = errPct(r.onShown, r.onTruth); val eOff = errPct(r.offShown, r.offTruth); val eAvg = errPct(r.avgShown, r.avgTruth)
        val t = tol.getValue(g)
        val tag = "${g.label}, on ~$on s / off ~$off s, run $seed"
        check("Active within ${t.on.toInt()}%: $tag", abs(eOn) <= t.on, fmt(eOn))
        check("Idle within ${t.off.toInt()}%: $tag", abs(eOff) <= t.off, fmt(eOff))
        check("Average within ${t.avg.toInt()}%: $tag", abs(eAvg) <= t.avg, fmt(eAvg))
    }
    // Without a counter only the current is left, and the screen-off part of it rests on an assumed sleeping draw (SLEEP_MA) because reading the current wakes the phone. This
    // simulated phone draws 30 mA between short 300 mA wake-ups, so the assumption leaves Idle and with it the average low. That is a known limit of such phones, not something
    // this change touches (a counter-less run never goes through the spreading), so Active is held to the same bar and the average only to a loose one that catches a real break.
    for ((on, off) in PATTERNS) {
        val r = run(G.NONE_CURRENT, burstPlan(on, off, 3.0), 1)
        val eOn = errPct(r.onShown, r.onTruth); val eAvg = errPct(r.avgShown, r.avgTruth)
        check("No counter: Active within 10%, on ~$on s / off ~$off s", abs(eOn) <= 10.0, fmt(eOn))
        check("No counter (known limit): average within 20%, on ~$on s / off ~$off s", abs(eAvg) <= 20.0, fmt(eAvg))
    }
}

private fun moveTracker() {
    println("--- MoveTracker: which reading is stored because the counter moved")
    val base = sm(T0, 5_000_000L, true)
    // the first read has nothing to compare with
    val a = MoveTracker()
    check("first read stores nothing", a.onRead(base, null) == null)
    // no move, nothing stored
    val quiet = sm(T0 + 1000, 5_000_000L, true)
    check("a counter that did not move stores nothing", a.onRead(quiet, base) == null)
    // a move of 1 mAh is stored at once, and it is that read
    val m1 = sm(T0 + 2000, 4_999_000L, true)
    check("a 1 mAh move is stored at the read that saw it", a.onRead(m1, base) === m1)
    // another move 1 s later is held back (10 s apart at most), then the read AT the move comes out, not the one that arrives when the wait is over
    val m2 = sm(T0 + 3000, 4_998_000L, true)
    check("a second move within 10 s is held back", a.onRead(m2, m1) == null)
    var out: Sample? = null; var at = 0L
    for (k in 4..12) { val s = sm(T0 + k * 1000L, 4_998_000L, true); val r = a.onRead(s, m1); if (r != null && out == null) { out = r; at = s.t } }
    check("the held move is released once 10 s have passed", out != null && at == T0 + 12_000, "released at ${(at - T0) / 1000} s")
    check("what is released is the read at the move, not the later one", out === m2)
    // a move that is still waiting when the screen goes off is stored then, so the last charge of the burst is booked to the screen-on time
    val b = MoveTracker()
    b.onRead(base, null); b.onRead(m1, base)
    val m3 = sm(T0 + 4000, 4_997_000L, true)
    check("held move at screen-off: held while the screen is on", b.onRead(m3, m1) == null)
    val off = sm(T0 + 5000, 4_997_000L, false)
    check("held move at screen-off: released when the screen goes off", b.onRead(off, m1) === m3)
    check("a released move is not stored twice", b.onRead(sm(T0 + 6000, 4_997_000L, false), m3) == null)
    // a reading stored meanwhile already holds the value, so nothing more is stored for the move
    val c = MoveTracker()
    c.onRead(base, null); c.onRead(m1, base)
    val m4 = sm(T0 + 4000, 4_997_000L, true)
    c.onRead(m4, m1)
    val storedMeanwhile = sm(T0 + 5000, 4_997_000L, true)       // the routine rule stored this read, which holds the same counter value as the held move
    check("a reading stored in between replaces the held move", c.onRead(sm(T0 + 6000, 4_997_000L, true), storedMeanwhile) == null)
    // phones without a counter, or the counter reporting 0
    val d = MoveTracker()
    d.onRead(sm(T0, 0L, true), null)
    check("no counter: nothing is stored for a move", d.onRead(sm(T0 + 1000, 0L, true), sm(T0, 0L, true)) == null)
    // a screen-off read with nothing pending stores nothing
    val e = MoveTracker()
    e.onRead(base, null)
    check("screen off with nothing held stores nothing", e.onRead(sm(T0 + 1000, 5_000_000L, false), base) == null)
}

private fun spreadCheck() {
    println("--- a counter update is split over the time since the last one (nothing is created or lost)")
    // 60 s of screen on at 600 mA, then 60 s of screen off at 30 mA, counter updating every 60 s: 10 mAh + 0.5 mAh
    val r = run(G.HELD60, burstPlan(60, 300, 3.0), 3)
    val sumShown = r.avgShown ?: Double.NaN
    check("average kept on a 60 s counter", !sumShown.isNaN() && abs(sumShown - r.avgTruth) / r.avgTruth <= 0.03, "shown $sumShown truth ${r.avgTruth}")
    val onShown = r.onShown ?: Double.NaN
    check("Active is not lower than the real figure by a fifth (it was, before)", !onShown.isNaN() && onShown >= r.onTruth * 0.8, "shown $onShown truth ${r.onTruth}")
}

fun main() {
    accuracy()
    moveTracker()
    spreadCheck()
    println("\n$count checks, $fails failed")
    if (fails > 0) kotlin.system.exitProcess(1)
}
