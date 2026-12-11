package com.pebble.battery

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private const val T0 = 1_700_000_000_000L
private const val H = 3_600_000.0
private const val CAP = 5000

/** How the phone's charge counter behaves. */
private enum class LiveGauge(val label: String) {
    SMOOTH("smooth counter"),          // moves a little every second
    STEP1("1 mAh steps"),
    STEP50("50 mAh steps (moves with the percent)"),
    HELD30("updates every 30 s"),
    HELD60("updates every 60 s"),
    HELD60_STEP5("updates every 60 s, 5 mAh steps"),
    NONE_CURRENT("no counter, current only"),
    NONE_AT_ALL("no counter, no current"),
}

/** One simulated second as the phone's battery driver reports it. */
private class LivePhone(val gauge: LiveGauge, val seed: Int = 1, val bursty: Boolean = false) {
    val rnd = Random(seed)
    var q = CAP * 0.9
    var heldUah = 0L; var heldAt = -1
    var up = 5_000_000L
    var onMah = 0.0; var offMah = 0.0; var onMs = 0L; var offMs = 0L

    fun truth(screen: Boolean, sec: Int) = if (screen) (if (bursty) (if ((sec / 7 + (sec / 53) * 3) % 5 == 0) 1600.0 else 380.0 + 60 * Math.sin(sec / 11.0)) else 650.0 + 120 * Math.sin(sec / 37.0)) else if (sec % 613 < 31) 300.0 else 30.0

    fun uah(sec: Int): Long = when (gauge) {
        LiveGauge.SMOOTH -> (q * 1000).toLong()
        LiveGauge.STEP1 -> (floor(q) * 1000).toLong()
        LiveGauge.STEP50 -> (floor(q / 50.0) * 50.0 * 1000).toLong()
        LiveGauge.HELD30, LiveGauge.HELD60, LiveGauge.HELD60_STEP5 -> {
            val p = if (gauge == LiveGauge.HELD30) 30 else 60
            if (heldAt < 0 || sec - heldAt >= p) { heldAt = sec; heldUah = ((if (gauge == LiveGauge.HELD60_STEP5) floor(q / 5.0) * 5.0 else q) * 1000).toLong() }
            heldUah
        }
        LiveGauge.NONE_CURRENT, LiveGauge.NONE_AT_ALL -> 0L
    }

    fun reading(sec: Int, screen: Boolean, i: Double): Sample {
        val noise = rnd.nextDouble(-1.0, 1.0) * (if (screen) 90.0 else 6.0)
        val mA = if (gauge == LiveGauge.NONE_AT_ALL) 0 else -(i + noise).roundToInt()
        // on a phone whose counter is the percent in disguise the level comes first and the counter is derived from it, so they step together
        val lvl = if (gauge == LiveGauge.STEP50) (100.0 * (floor(q / 50.0) * 50.0) / CAP).roundToInt() else (100.0 * q / CAP).roundToInt()
        return Sample(T0 + sec * 1000L, lvl, mA, 3900, 310, PLUG_NONE, uah(sec), screen, up, 5_000_000L + sec * 1000L, STATUS_DISCHARGING)
    }

    fun advance(sec: Int, screen: Boolean, i: Double) {
        q -= i / 3600.0; up += if (screen) 1000 else 200
        if (screen) { onMah += i / 3600.0; onMs += 1000 } else { offMah += i / 3600.0; offMs += 1000 }
    }
}

/** What the screen showed at one second. */
private class LiveShown(val sec: Int, val screen: Boolean, val active: Double?, val idle: Double?, val avg: Double?, val minLeft: Int?, val onMah: Double, val onMs: Long)

/**
 * The same walk Hub.recompute makes every second: the readings stored so far (one every 48 s, and one at each change of the screen or the level) plus the live reading that is not
 * stored yet, then the rate window from the start of the discharge, then [RateCalc.refine]. While the screen is off the service only reads once a minute.
 */
private class LiveRun(val phone: LivePhone, val shown: List<LiveShown>, val stored: List<Sample>)

private fun runLikeHub(gauge: LiveGauge, plan: List<Pair<Boolean, Int>>, seed: Int = 1, storeOnMove: Boolean = true, useFine: Boolean = true, bursty: Boolean = false): LiveRun {
    val ph = LivePhone(gauge, seed, bursty)
    val curLog = CurrentLog()
    var lastMoveStore = 0L
    val stored = ArrayList<Sample>()
    val shown = ArrayList<LiveShown>()
    val total = plan.sumOf { it.second } * 60
    var idx = 0; var left = plan[0].second * 60
    var prevScreen = plan.first().first
    for (sec in 0..total) {
        val screen = plan[idx].first
        val i = ph.truth(screen, sec)
        val read = screen || sec % 60 == 0 || screen != prevScreen || sec == 0
        if (read) {
            val s = ph.reading(sec, screen, i)
            curLog.add(s.t, s.mA.toFloat())
            val prev = stored.lastOrNull()
            val changed = prev == null || s.level != prev.level || s.screen != prev.screen
            // the rule the Hub uses: a reading is also stored when the charge counter moved by 1 mAh (screen on), but not twice within 10 s
            val moved = storeOnMove && s.screen && prev != null && prev.uah > 0 && s.uah > 0 && abs(s.uah - prev.uah) >= 1000 && s.t - lastMoveStore >= 10_000L
            if (prev == null || s.t - prev.t >= 48_000L || changed || moved) { stored.add(s); if (moved) lastMoveStore = s.t }
            val fine = curLog.snapshot()
            val w = if (stored.last().t < s.t) stored + s else stored
            val now = s.t
            val w1 = RateCalc.window(w, T0, now, fine = if (useFine) fine else null)
            val w24 = RateCalc.window(w, now - 24 * 3_600_000L, now, fine = if (useFine) fine else null)
            val d = RateCalc.refine(null, w1, w24, s.level, CAP)
            shown.add(LiveShown(sec, screen, d?.onPctPerH?.takeIf { it >= 0.05 }, d?.offPctPerH?.takeIf { it >= 0.05 }, d?.pctPerH, d?.minLeft, w1.onMah, w1.onMs))
        }
        prevScreen = screen
        if (sec == total) break
        ph.advance(sec, screen, i)
        left--
        if (left <= 0 && idx + 1 < plan.size) { idx++; left = plan[idx].second * 60 }
    }
    return LiveRun(ph, shown, stored)
}

private class LiveStats(val truth: Double, val min: Double, val max: Double, val down: Int, val up: Int, val flat: Int, val fall: Double, val err: Double, val firstSec: Int)

private fun stats(run: LiveRun, from: Int = 0): LiveStats? {
    val ph = run.phone
    val trueOn = ph.onMah * 100.0 / CAP / (ph.onMs / H)
    val a = run.shown.filter { it.screen && it.active != null && it.sec >= from }
    if (a.isEmpty()) return null
    var down = 0; var up = 0; var flat = 0
    for (k in 1 until a.size) { val d = a[k].active!! - a[k - 1].active!!; if (d < -1e-9) down++ else if (d > 1e-9) up++ else flat++ }
    var worst = 0.0; var runMax = 0.0
    for (x in a) { runMax = maxOf(runMax, x.active!!); worst = maxOf(worst, (runMax - x.active) / trueOn) }
    return LiveStats(trueOn, a.minOf { it.active!! }, a.maxOf { it.active!! }, down, up, flat, worst, a.maxOf { abs(it.active!! - trueOn) / trueOn }, a.first().sec)
}

private fun line(g: LiveGauge, st: LiveStats?): String =
    if (st == null) "%-42s no Active shown at all".format(g.label)
    else "%-42s truth %.2f %%/h | shown %.2f..%.2f | steps: down %d up %d flat %d | biggest fall from a peak %.0f%% | worst error %.0f%% | first shown at %d s".format(
        g.label, st.truth, st.min, st.max, st.down, st.up, st.flat, st.fall * 100, st.err * 100, st.firstSec)

private fun report(g: LiveGauge, run: LiveRun) = println(line(g, stats(run)))

fun main() {
    val on0 = 30 * 60                                    // the screen comes on after 30 minutes
    val plan = listOf(false to 30, true to 25)           // 30 min screen off, then 25 min of screen on
    println("--- steady load: what Active shows, second by second, once the screen has been on for 10 minutes")
    for (g in LiveGauge.values()) {
        val run = runLikeHub(g, plan)
        val late = stats(run, on0 + 600)
        println(line(g, late))
        check("${g.label}: Active is shown", stats(run) != null)
        if (late == null) continue
        check("${g.label}: Active within 8% of the true figure after 10 min", late.err < 0.08, "error %.1f%%".format(late.err * 100))
        // the screen-on time keeps ticking every second even when the rate holds
        val ons = run.shown.filter { it.screen }.map { it.onMs }
        check("${g.label}: screen-on time is counted up every second", (1 until ons.size).all { ons[it] > ons[it - 1] })
        when (g) {
            // these only learn something at an update, so between updates the figure must hold still instead of sliding down
            LiveGauge.HELD30, LiveGauge.HELD60, LiveGauge.NONE_AT_ALL -> {
                check("${g.label}: holds still between updates (${late.flat} of ${late.down + late.up + late.flat} seconds)", late.flat >= 0.9 * (late.down + late.up + late.flat))
                check("${g.label}: no slide, biggest fall from a peak under 5%", late.fall < 0.05, "%.1f%%".format(late.fall * 100))
            }
            LiveGauge.STEP1, LiveGauge.HELD60_STEP5 -> check("${g.label}: biggest fall from a peak under 8%", late.fall < 0.08, "%.1f%%".format(late.fall * 100))
            else -> check("${g.label}: biggest fall from a peak under 8%", late.fall < 0.08, "%.1f%%".format(late.fall * 100))
        }
    }

    println("--- the same, from the first minutes (counter phones that update every 60 s)")
    for (g in listOf(LiveGauge.HELD30, LiveGauge.HELD60)) {
        val st = stats(runLikeHub(g, plan))
        println(line(g, st))
        check("${g.label}: from the first figure on, it never slides more than 8% below an earlier one", st != null && st.fall < 0.08, st?.let { "%.1f%%".format(it.fall * 100) } ?: "")
        check("${g.label}: from the first figure on, within 8% of the truth", st != null && st.err < 0.08, st?.let { "%.1f%%".format(it.err * 100) } ?: "")
    }

    println("--- bursty load (380 mA with 1.6 A spikes)")
    for (g in LiveGauge.values()) {
        val run = runLikeHub(g, plan, bursty = true)
        val late = stats(run, on0 + 600)
        println(line(g, late))
        if (late != null) check("${g.label}, bursty: within 15% after 10 min", late.err < 0.15, "%.1f%%".format(late.err * 100))
    }
    // the readings that were stored alone (one every 48 s) cannot follow a load like that, the short-interval points can
    val coarse = stats(runLikeHub(LiveGauge.NONE_CURRENT, plan, bursty = true, useFine = false), on0 + 600)
    val fineS = stats(runLikeHub(LiveGauge.NONE_CURRENT, plan, bursty = true, useFine = true), on0 + 600)
    println(line(LiveGauge.NONE_CURRENT, coarse) + "   <- without the short-interval points")
    check("bursty load, current only: the short-interval points are far closer than one reading per 48 s", fineS != null && coarse != null && fineS.err < coarse.err / 3, "fine %.0f%% vs coarse %.0f%%".format((fineS?.err ?: 0.0) * 100, (coarse?.err ?: 0.0) * 100))

    println("--- screen off for 3 hours, then 8 minutes on: the Idle figure")
    // (a counter with big steps, 5 mAh against 30 mA of idle drain, is too coarse to measure idle with, so the current readings are used there; see the wake-up tests in RateTest)
    for (g in listOf(LiveGauge.SMOOTH, LiveGauge.STEP1, LiveGauge.HELD30, LiveGauge.HELD60)) {
        val run = runLikeHub(g, listOf(false to 180, true to 8))
        val ph = run.phone
        val truthOff = ph.offMah * 100.0 / CAP / (ph.offMs / H)
        val idles = run.shown.filter { !it.screen && it.sec > 3600 && it.idle != null }
        val worst = idles.maxOfOrNull { abs(it.idle!! - truthOff) / truthOff } ?: 1.0
        println("%-42s truth %.3f %%/h | worst error %.1f%% over %d readings".format(g.label, truthOff, worst * 100, idles.size))
        check("${g.label}: Idle within 12% of the truth after the first hour", idles.isNotEmpty() && worst < 0.12, "%.1f%%".format(worst * 100))
    }

    println("--- what the app tells about the phone's counter")
    fun kind(g: LiveGauge) = GaugeProbe.probe(runLikeHub(g, plan).stored, T0 + 55 * 60_000L)
    check("probe: smooth counter", kind(LiveGauge.SMOOTH).kind == GaugeProbe.Kind.SMOOTH, kind(LiveGauge.SMOOTH).text)
    check("probe: 1 mAh steps count as smooth", kind(LiveGauge.STEP1).kind == GaugeProbe.Kind.SMOOTH, kind(LiveGauge.STEP1).text)
    check("probe: update every 60 s", kind(LiveGauge.HELD60).kind == GaugeProbe.Kind.STEPS && kind(LiveGauge.HELD60).everyS in 55..65, kind(LiveGauge.HELD60).text)
    check("probe: update every 30 s", kind(LiveGauge.HELD30).kind == GaugeProbe.Kind.STEPS && kind(LiveGauge.HELD30).everyS in 25..35, kind(LiveGauge.HELD30).text)
    check("probe: counter that follows the percent", kind(LiveGauge.STEP50).kind == GaugeProbe.Kind.PERCENT, kind(LiveGauge.STEP50).text)
    check("probe: no counter", kind(LiveGauge.NONE_CURRENT).kind == GaugeProbe.Kind.NONE && kind(LiveGauge.NONE_AT_ALL).kind == GaugeProbe.Kind.NONE)
    check("probe: too few readings", GaugeProbe.probe(emptyList(), T0).kind == GaugeProbe.Kind.UNKNOWN)

    println("--- the older level-step estimate (used while nothing better exists) must not slide between two steps either")
    run {
        // the percent drops by 1 every 7 minutes with the screen on; readings every 48 s; look at the Active figure every second between two steps
        val st = ArrayList<Sample>()
        for (k in 0..80) {
            val t = k * 48_000L; val lvl = 90 - (t / 420_000L).toInt()
            st.add(Sample(T0 + t, lvl, 0, 3900, 310, PLUG_NONE, 0L, true, t, t, STATUS_DISCHARGING))
        }
        val lastStep = (80 * 48_000L / 420_000L) * 420_000L                     // when the level last dropped
        var lo = Double.MAX_VALUE; var hi = 0.0
        for (sec in 0..400) {
            val t = 80 * 48_000L + sec * 1000L
            if (t >= lastStep + 420_000L) break
            val lvl = 90 - (t / 420_000L).toInt()
            val live = Sample(T0 + t, lvl, 0, 3900, 310, PLUG_NONE, 0L, true, t, t, STATUS_DISCHARGING)
            val d = DrainEst.estimate(st + live, T0 + t, lvl) ?: continue
            lo = minOf(lo, d.onPctPerH); hi = maxOf(hi, d.onPctPerH)
        }
        println("level steps only: Active %.2f..%.2f %%/h between two steps (truth 8.57)".format(lo, hi))
        check("level steps only: the figure holds still between two steps", hi > 0 && (hi - lo) < 1e-9, "%.3f..%.3f".format(lo, hi))
        check("level steps only: and it is right (8.6 %/h)", abs(hi - 8.571) < 0.3, "%.3f".format(hi))
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
