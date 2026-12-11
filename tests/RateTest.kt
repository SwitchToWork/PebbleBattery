package com.pebble.battery

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }
private fun within(name: String, got: Double?, want: Double, relTol: Double) =
    check(name, got != null && abs(got - want) <= want * relTol, "got $got want $want ±${(relTol * 100).toInt()}%")

private const val T0 = 1_700_000_000_000L
private const val H = 3_600_000.0

private class Run(val samples: List<Sample>, val onMah: Double, val offMah: Double, val onMs: Long, val offMs: Long)

/**
 * A phone with a [cap] mAh battery drawing about 650 mA with the screen on and 43 mA with it off (small bursts), simulated a second at a time.
 * Readings are taken every 60 s and when the screen changes, like the app stores them, and one more at the end (the live one).
 * [step] is the size of the charge counter's steps in mAh (0 = it moves smoothly), [current] says whether the phone reports its current at all.
 */
private fun sim(cap: Double, startPct: Double, step: Double, current: Boolean, plan: List<Pair<Boolean, Int>>, seed: Int = 1): Run {
    val rnd = Random(seed)
    var q = cap * startPct / 100.0
    var up = 5_000_000L
    val out = ArrayList<Sample>()
    var on = 0.0; var off = 0.0; var onMs = 0L; var offMs = 0L
    var sec = 0; var prevScreen = plan.first().first
    val total = plan.sumOf { it.second } * 60
    var idx = 0; var left = plan[0].second * 60
    fun reading(screen: Boolean, i: Double) = Sample(
        T0 + sec * 1000L, (100.0 * q / cap).roundToInt(), if (current) -(i + rnd.nextDouble(-1.0, 1.0) * (if (screen) 90.0 else 6.0)).roundToInt() else 0, 3900, 310, PLUG_NONE,
        (if (step > 0) floor(q / step) * step else q).times(1000).toLong(), screen, up, 5_000_000L + sec * 1000L, STATUS_DISCHARGING)
    while (sec <= total) {
        val screen = plan[idx].first
        val i = if (screen) 650.0 + 120 * Math.sin(sec / 37.0) else if (sec % 613 < 31) 300.0 else 30.0
        if (sec % 60 == 0 || screen != prevScreen || sec == total) out.add(reading(screen, i))
        prevScreen = screen
        if (sec == total) break
        q -= i / 3600.0; up += if (screen) 1000 else 200
        if (screen) { on += i / 3600.0; onMs += 1000 } else { off += i / 3600.0; offMs += 1000 }
        sec++; left--
        if (left <= 0 && idx + 1 < plan.size) { idx++; left = plan[idx].second * 60 }
    }
    return Run(out, on, off, onMs, offMs)
}

/**
 * A phone without a usable charge counter, off the whole time: it sleeps drawing [sleepMa] and wakes for 15 s in every 300 s drawing [wakeMa]. A reading can only
 * be taken while the processor is awake, so every reading shows [wakeMa] and the uptime clock only moves during the wake-ups. The true average is what the
 * battery really lost.
 */
private fun simWake(cap: Double, startPct: Double, hours: Int, sleepMa: Double, wakeMa: Double, seed: Int = 3): Run {
    val rnd = Random(seed)
    var q = cap * startPct / 100.0
    var up = 9_000_000L
    val out = ArrayList<Sample>()
    var offMah = 0.0
    val total = hours * 3600
    for (sec in 0..total) {
        val burst = sec % 300 < 15
        val i = if (burst) wakeMa else sleepMa
        if (sec % 300 == 0 || sec == total) out.add(Sample(T0 + sec * 1000L, (100.0 * q / cap).roundToInt(), -(wakeMa + rnd.nextDouble(-20.0, 20.0)).roundToInt(), 3900, 310, PLUG_NONE, 0L, false, up, 9_000_000L + sec * 1000L, STATUS_DISCHARGING))
        if (sec == total) break
        q -= i / 3600.0; offMah += i / 3600.0
        if (burst) up += 1000
    }
    return Run(out, 0.0, offMah, 0L, total * 1000L)
}

fun main() {
    val cap = 5000
    val plan = listOf(false to 30, true to 25, false to 30, true to 20)          // off, on, off, on
    val r = sim(cap.toDouble(), 90.0, 0.0, true, plan)
    val end = r.samples.last().t
    val trueOn = r.onMah * 100.0 / cap / (r.onMs / H); val trueOff = r.offMah * 100.0 / cap / (r.offMs / H)
    println("truth: screen on %.2f %%/h (%.0f mA), screen off %.2f %%/h (%.0f mA)".format(trueOn, r.onMah / (r.onMs / H), trueOff, r.offMah / (r.offMs / H)))

    // ---------------------------------------------------------------- charge counter moves smoothly
    run {
        val w = RateCalc.window(r.samples, T0, end)
        check("counter: used when it moves smoothly", w.src == SRC_COUNTER, "${w.src}")
        within("counter: screen-on rate", w.rate(true, cap), trueOn, 0.06)
        within("counter: screen-off rate", w.rate(false, cap), trueOff, 0.12)
        within("counter: screen-on mAh", w.onMah, r.onMah, 0.04)
        within("counter: screen-on time", w.onMs.toDouble(), r.onMs.toDouble(), 0.03)
        within("counter: average current while on", w.ma(true, cap).toDouble(), r.onMah / (r.onMs / H), 0.06)
        val pct = w.pct(true, cap); val h = w.onMs / H
        check("the percent shown and the rate shown are the same figure", abs(pct / h - w.rate(true, cap)!!) < 1e-9, "${pct / h} vs ${w.rate(true, cap)}")
    }
    // ---------------------------------------------------------------- charge counter in big steps: the current readings are added up instead
    run {
        val c = sim(cap.toDouble(), 90.0, 50.0, true, plan)
        val w = RateCalc.window(c.samples, T0, c.samples.last().t)
        check("coarse counter: falls back to current", w.src == SRC_CURRENT, "${w.src}")
        within("coarse counter: screen-on rate", w.rate(true, cap), trueOn, 0.08)
        // (the screen-off figure for this case is checked below with a phone whose readings are taken the way a real phone's are: only while awake)
    }
    // ---------------------------------------------------------------- no counter and no current: only the level steps are left
    run {
        val c = sim(cap.toDouble(), 90.0, 0.0, false, plan).let { s -> Run(s.samples.map { it.copy(uah = 0) }, s.onMah, s.offMah, s.onMs, s.offMs) }
        val w = RateCalc.window(c.samples, T0, c.samples.last().t)
        check("level steps only: no charge figure", w.src == SRC_NONE, "${w.src}")
        within("level steps only: screen-on rate", w.rate(true, cap), trueOn, 0.15)
        check("level steps only: no mA claimed without a battery size", w.ma(true, 0) == 0)
    }
    // ---------------------------------------------------------------- a short window gives no rate instead of a wild one
    run {
        val c = sim(cap.toDouble(), 90.0, 0.0, true, listOf(true to 1))
        val w = RateCalc.window(c.samples, T0, c.samples.last().t)
        check("one minute of screen-on is too little for a rate", w.rate(true, cap) == null)
        val d = sim(cap.toDouble(), 90.0, 0.0, true, listOf(true to 3))
        check("three minutes of screen-on is enough with a smooth counter", RateCalc.window(d.samples, T0, d.samples.last().t).rate(true, cap) != null)
        val e = sim(cap.toDouble(), 90.0, 0.0, true, listOf(false to 8))
        check("eight minutes of screen-off is not enough (wake-up bursts would look like a leak)", RateCalc.window(e.samples, T0, e.samples.last().t).rate(false, cap) == null)
    }
    // ---------------------------------------------------------------- charging time never counts
    run {
        val a = r.samples.take(20)
        val plugged = a.map { it.copy(plug = PLUG_AC, status = STATUS_CHARGING, mA = 2000) }
        val w = RateCalc.window(plugged, T0, plugged.last().t)
        check("plugged intervals add nothing", w.spanMs == 0L && w.onMah == 0.0 && w.offMah == 0.0, "$w")
        val mixed = a.take(10) + a.drop(10).map { it.copy(plug = PLUG_AC, status = STATUS_CHARGING, mA = 2000) }
        val m = RateCalc.window(mixed, T0, mixed.last().t)
        check("only the unplugged part counts", m.spanMs in 1..(11 * 60_000L), "${m.spanMs}")
    }
    // ---------------------------------------------------------------- the same walk for a charge: what went in
    run {
        val l = ArrayList<Sample>()
        for (i in 0..40) {
            val lv = 40 + i / 2
            l.add(Sample(T0 + i * 60_000L, lv, 2500, 4100, 300, PLUG_AC, (cap * 1000L * lv / 100) + (i % 2) * 1000, i < 10, 1_000_000L + i * 60_000L, 1_000_000L + i * 60_000L, STATUS_CHARGING))
        }
        val w = RateCalc.window(l, T0, l.last().t, charging = true)
        check("charge: time is plugged time", w.spanMs in 39 * 60_000L..41 * 60_000L, "${w.spanMs}")
        check("charge: screen-on part is the first ten minutes", w.onMs in 9 * 60_000L..10 * 60_000L + 1, "${w.onMs}")
        near2("charge: points added", w.onPct + w.offPct, 20.0, 1.0)
        near2("charge: mAh added is 20% of 5000", w.onMah + w.offMah, 1000.0, 20.0)
        check("charge: an unplugged walk over the same data finds nothing", RateCalc.window(l, T0, l.last().t).spanMs == 0L)
    }
    // ---------------------------------------------------------------- refine: which window each figure comes from
    run {
        val w2 = RateCalc.window(r.samples, T0, end)
        val shortRun = sim(cap.toDouble(), 90.0, 0.0, true, listOf(true to 1))
        val w1short = RateCalc.window(shortRun.samples, T0, shortRun.samples.last().t)
        val d1 = RateCalc.refine(null, w1short, w2, 66, cap)!!
        check("a one-minute discharge falls back to the last 24 h", d1.onSrc == 2 && d1.offSrc == 2 && RateCalc.basis(d1) == "last 24 h", "${d1.onSrc} ${d1.offSrc}")
        val d2 = RateCalc.refine(null, w2, w2, 66, cap)!!
        check("a long discharge is used for both", d2.onSrc == 1 && d2.offSrc == 1 && RateCalc.basis(d2) == "this discharge")
        within("refine: Active", d2.onPctPerH, trueOn, 0.06)
        check("refine: Active mA is the same rate as a current", abs(d2.onMa - d2.onPctPerH / 100 * cap) <= 2, "${d2.onMa} vs ${d2.onPctPerH / 100 * cap}")
        val bs = w2.basis!!                                   // rates are measured over the basis (see Rates), the totals over the whole window
        val on = bs.onMs / H; val off = bs.offMs / H
        val avg = (bs.pct(true, cap) + bs.pct(false, cap)) / (on + off)
        near2("refine: average is both together", d2.pctPerH, avg)
        check("refine: time left is level over the average", d2.minLeft == (66 / avg * 60).roundToInt(), "${d2.minLeft}")
        val mixed = RateCalc.refine(null, Rates(onMs = 5 * 60_000L, onMah = 60.0, src = SRC_COUNTER), w2, 66, cap)!!
        check("mixed windows are named", mixed.onSrc == 1 && mixed.offSrc == 2 && RateCalc.basis(mixed) == "active: this discharge, idle: last 24 h", RateCalc.basis(mixed))
        check("nothing known: no drain", RateCalc.refine(null, null, Rates(), 66, cap) == null)
        val old = Drain(4.0, 5.0, 0.5, 990)
        val fb = RateCalc.refine(old, null, Rates(), 66, cap)!!
        check("the older estimate is the last resort", fb.onSrc == 3 && fb.onPctPerH == 5.0 && fb.pctPerH == 4.0)
        // the figures the old build could not make agree: 21 m 52 s at -2.8 % is 7.7 %/h, and that is what is shown
        val sess = Rates(onMs = 21 * 60_000L + 52_000L, onMah = 143.0, src = SRC_COUNTER)
        near2("session example: 143 mAh of 5096 in 21m52s", sess.rate(true, 5096)!!, 143.0 * 100 / 5096 / (sess.onMs / H))
        near2("session example: about 392 mA", sess.ma(true, 5096).toDouble(), 392.0, 1.0)
    }

    // ---------------------------------------------------------------- no counter, readings only taken while awake (the screen-off trap)
    run {
        val capW = 5000
        val wk = simWake(capW.toDouble(), 80.0, 8, 12.0, 220.0)
        val trueMa = wk.offMah / (wk.offMs / H)
        val w = RateCalc.window(wk.samples, T0, wk.samples.last().t)
        check("wake-biased: the current readings are what is added up", w.src == SRC_CURRENT, "${w.src}")
        val ma = w.ma(false, capW).toDouble()
        println("wake-biased phone: truth %.1f mA, shown %d mA (every reading says 220 mA)".format(trueMa, ma.toInt()))
        within("wake-biased: screen-off current is close to the truth, not to what the readings say", ma, trueMa, 0.25)
        check("wake-biased: far below the 220 mA the readings show", ma < 60.0, "$ma")
        within("wake-biased: screen-off %/h", w.rate(false, capW), trueMa / capW * 100, 0.25)
        // a processor that never sleeps keeps the readings as they are
        val busy = wk.samples.mapIndexed { i, s -> s.copy(up = 9_000_000L + (s.real - 9_000_000L)) }
        within("awake all the time: the readings count in full", RateCalc.window(busy, T0, busy.last().t).ma(false, capW).toDouble(), 220.0, 0.05)
    }
    // ---------------------------------------------------------------- glitches: a jump no battery could make, a reading in the wrong unit
    run {
        val g = ArrayList<Sample>()
        for (m in 0..20) g.add(Sample(T0 + m * 60_000L, 80, -300, 3900, 300, PLUG_NONE, 4_000_000L - m * 5_000L, true, 1_000_000L + m * 60_000L, 5_000_000L + m * 60_000L, STATUS_DISCHARGING))
        val clean = RateCalc.window(g, T0, g.last().t)
        val jumped = g.mapIndexed { i, s -> if (i >= 10) s.copy(uah = s.uah - 400_000L) else s }          // the gauge re-learns: 400 mAh gone in one minute
        val wj = RateCalc.window(jumped, T0, jumped.last().t)
        within("a counter jump no battery could make is ignored (that one minute counts as unknown, the rest is untouched)", wj.onMah, clean.onMah - 5.0, 0.001)
        val loud = g.mapIndexed { i, s -> if (i == 7) s.copy(mA = -900_000, uah = 0L) else s.copy(uah = 0L) }   // one reading in micro-amps by mistake, no counter
        val wl = RateCalc.window(loud, T0, loud.last().t)
        check("a reading above what a phone can draw is ignored", wl.src == SRC_CURRENT && wl.onMah < 150.0, "${wl.onMah}")
    }
    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}

private fun near2(name: String, got: Double, want: Double, tol: Double = 1e-6) = check(name, abs(got - want) <= tol, "got $got want $want")
