package com.pebble.battery

import kotlin.math.abs

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }
private fun near(name: String, got: Double, want: Double, tol: Double) = check(name, abs(got - want) <= tol, "got $got want $want ±$tol")

private const val MIN = 60_000L
private const val T0 = 1_700_000_000_000L

private fun s(t: Long, level: Int, screen: Boolean, plug: Int = PLUG_NONE, mA: Int = -300, up: Long = t, real: Long = t) =
    Sample(t, level, mA, 3900, 300, plug, level * 50_000L, screen, up, real, if (plug != PLUG_NONE) STATUS_CHARGING else STATUS_DISCHARGING)

fun main() {
    // ---------------------------------------------------------------- time left
    run {
        val d = Drain(3.0, 6.0, 1.0, 1320)
        val l = Insight.left(60, d)
        check("left: total is the estimate, active and idle are level over rate", l.total == 1320 && l.active == 600 && l.idle == 3600, "$l")
        check("left: unknown rate is null, never a huge number", Insight.left(60, Drain(3.0, 0.0, 0.01, 1200)).let { it.active == null && it.idle == null })
        check("left: no drain, nothing", Insight.left(60, null) == Insight.Left(null, null, null))
        check("left: more than 99 hours is not claimed", Insight.left(100, Drain(1.0, 0.05, 0.05, null)).active == null)
        check("emptyAt", Insight.emptyAt(1000L, 50, 10.0) == 1000L + 5 * 3_600_000L && Insight.emptyAt(0, 50, 0.0) == null && Insight.emptyAt(0, 0, 5.0) == null)
    }
    // ---------------------------------------------------------------- timeline
    run {
        // 0-10 min screen on, 10-30 min off with deep sleep, 30-40 off but awake, 40-50 charging (and asleep)
        val l = ArrayList<Sample>()
        var up = 0L
        for (i in 0..50) {
            val t = T0 + i * MIN
            val screen = i < 10
            val plug = if (i >= 40) PLUG_AC else PLUG_NONE
            l.add(s(t, 80, screen, plug, up = T0 + up, real = T0 + i * MIN))
            up += if (screen || i in 30..39) MIN else MIN / 10          // mostly asleep from minute 10 to 30
        }
        val tl = Insight.timeline(l, T0, T0 + 50 * MIN)
        fun total(r: Insight.Row) = tl.getValue(r).sumOf { it.to - it.from }
        check("timeline: screen on is the first ten minutes, in one piece", tl.getValue(Insight.Row.On).size == 1 && total(Insight.Row.On) == 10 * MIN, "${tl[Insight.Row.On]?.map { it.to - it.from }}")
        check("timeline: screen off is the 30 minutes after it", total(Insight.Row.Off) == 40 * MIN - 10 * MIN + 10 * MIN, "${total(Insight.Row.Off) / MIN}")
        check("timeline: deep sleep is where the CPU slept (minutes 10 to 30, and the charging stretch)", total(Insight.Row.Deep) == 30 * MIN, "${total(Insight.Row.Deep) / MIN}")
        check("timeline: held awake is where it did not (minutes 30 to 40)", total(Insight.Row.Awake) == 10 * MIN, "${total(Insight.Row.Awake) / MIN}")
        check("timeline: charging is the last ten minutes", total(Insight.Row.Charging) == 10 * MIN, "${total(Insight.Row.Charging) / MIN}")
        val clipped = Insight.timeline(l, T0 + 5 * MIN, T0 + 15 * MIN)
        check("timeline: clipped to the window", clipped.getValue(Insight.Row.On).sumOf { it.to - it.from } == 5 * MIN && clipped.getValue(Insight.Row.Charging).isEmpty())
        check("timeline: no readings, no segments", Insight.timeline(emptyList(), 0, 1000).values.all { it.isEmpty() })
        // a 50-minute gap after a screen-on reading: only 30 minutes can be screen-on
        val gap = Insight.timeline(listOf(s(T0, 80, true), s(T0 + 50 * MIN, 70, false)), T0, T0 + 50 * MIN)
        check("timeline: screen-on is capped at 30 minutes", gap.getValue(Insight.Row.On).sumOf { it.to - it.from } == 30 * MIN && gap.getValue(Insight.Row.Off).sumOf { it.to - it.from } == 20 * MIN)
    }
    // ---------------------------------------------------------------- level stats
    run {
        val l = listOf(s(T0, 100, false), s(T0 + 10 * MIN, 50, false), s(T0 + 30 * MIN, 40, false))
        val st = Insight.levelStats(l, T0, T0 + 30 * MIN)!!
        check("level stats: lowest, highest, latest, count", st.lowest == 40 && st.highest == 100 && st.latest == 40 && st.count == 3 && st.spanMs == 30 * MIN)
        near("level stats: the average is weighted by time (100 for 10 min, 50 for 20 min = 66.7)", st.average, 66.667, 0.01)
        check("level stats: window with nothing is null", Insight.levelStats(l, T0 + 40 * MIN, T0 + 50 * MIN) == null)
        near("level stats: one reading is its own average", Insight.levelStats(listOf(s(T0, 73, false)), T0, T0)!!.average, 73.0, 1e-9)
    }
    // ---------------------------------------------------------------- zoom and pan
    run {
        val b = Insight.View(0, 100 * MIN)
        val z = Insight.zoom(b, 2.0, 0.5, b)
        check("zoom in by 2 around the middle", z.from == 25 * MIN && z.to == 75 * MIN, "$z")
        val zl = Insight.zoom(b, 4.0, 0.0, b)
        check("zoom keeps the left edge when it is the focus", zl.from == 0L && zl.span == 25 * MIN, "$zl")
        check("zoom out never goes past the bounds", Insight.zoom(z, 0.1, 0.5, b) == b)
        check("zoom in stops at the smallest span", Insight.zoom(b, 1000.0, 0.5, b).span == 10 * MIN)
        val p = Insight.pan(z, 0.5, b)
        check("pan by half a screen", p.from == 50 * MIN && p.to == 100 * MIN, "$p")
        check("pan stops at the end", Insight.pan(p, 1.0, b).to == 100 * MIN && Insight.pan(z, -9.0, b).from == 0L)
        check("lastView is the last stretch", Insight.lastView(b, 30 * MIN) == Insight.View(70 * MIN, 100 * MIN) && Insight.lastView(b, 500 * MIN) == b)
        val point = Insight.zoom(Insight.View(0, 100 * MIN), 2.0, 0.25, b)
        check("zoom keeps the point under the finger in place", point.from == 12 * MIN + 30_000L && point.span == 50 * MIN, "$point")
        check("zoom with nonsense factor changes nothing", Insight.zoom(z, 0.0, 0.5, b) == z && Insight.zoom(z, -1.0, 0.5, b) == z)
        check("empty bounds do not crash", Insight.zoom(Insight.View(5, 5), 2.0, 0.5, Insight.View(5, 5)) == Insight.View(5, 5))
    }
    // ---------------------------------------------------------------- bars and projection
    run {
        val l = (0..10).map { s(T0 + it * 10 * MIN, 100 - it * 2, false) }       // 100% falling 2 points per 10 minutes, until T0 + 100 min
        val now = T0 + 100 * MIN
        val bars = Insight.bars(l, T0, now + 100 * MIN, 20, now, 12.0)           // 12 %/h projected
        check("bars: twenty of them, the first ten are measured", bars.size == 20 && bars.take(10).none { it.projected } && bars.drop(10).all { it.projected })
        check("bars: the first bar is the first reading, the last measured one is the latest", bars[0].level in 96f..100f && bars[9].level in 80f..82f, "${bars[0].level} ${bars[9].level}")
        check("bars: projection falls", bars[10].level < 80f && bars[19].level < bars[10].level && bars.all { it.level <= 100f })
        check("bars: projection stops at zero", Insight.bars(l, T0, now + 10 * 3_600_000L, 10, now, 50.0).last().level == 0f)
        check("bars: no rate means a flat projection", Insight.bars(l, T0, now + 100 * MIN, 4, now, 0.0).last().level == 80f)
        check("bars: no readings, no data", Insight.bars(emptyList(), 0, 100, 5, 50, 1.0).all { it.level < 0f })
        check("bars: bins before the first reading have no data", Insight.bars(l, T0 - 100 * MIN, now, 10, now, 0.0).first().level < 0f)
    }
    // ---------------------------------------------------------------- current
    run {
        val c = Insight.currentStats(listOf(-300f, -500f, -100f, -400f))!!
        check("current stats", c.avg == -325 && c.min == -500 && c.max == -100 && c.n == 4, "${c.avg} ${c.min} ${c.max}")
        check("current stats: nothing", Insight.currentStats(emptyList()) == null)
    }
    // ---------------------------------------------------------------- thinning a busy series
    run {
        val rnd = kotlin.random.Random(7)
        val raw = (0 until 600).map { (T0 + it * 1000L) to (-400f + rnd.nextFloat() * 300f - 150f) }       // ten minutes, a reading a second, noisy
        val b = Insight.bucket(raw, 45)
        check("bucket: at most the asked number of points", b.size <= 45 && b.size >= 40, "${b.size}")
        check("bucket: first and last are kept exactly", b.first() == raw.first() && b.last() == raw.last())
        check("bucket: time still runs forward", b.zipWithNext().all { it.first.first < it.second.first })
        fun wiggle(l: List<Pair<Long, Float>>) = l.zipWithNext().sumOf { abs((it.second.second - it.first.second).toDouble()) } / (l.size - 1)
        check("bucket: the smear is mostly gone (averaging 13 readings cuts random noise by about sqrt(13), so under 40% of the point-to-point jump)", wiggle(b) < wiggle(raw) * 0.4, "${wiggle(b)} vs ${wiggle(raw)}")
        near("bucket: the mean is kept", b.drop(1).dropLast(1).map { it.second.toDouble() }.average(), raw.drop(1).dropLast(1).map { it.second.toDouble() }.average(), 1.0)
        val flat = Insight.bucket((0 until 300).map { (T0 + it * 1000L) to 5f }, 20)
        check("bucket: a flat series stays flat", flat.all { it.second == 5f })
        check("bucket: short input is returned as it is", Insight.bucket(raw.take(10), 45) == raw.take(10) && Insight.bucket(raw, 2) == raw)
        check("bucket: empty is empty", Insight.bucket(emptyList(), 10).isEmpty())
    }
    // ---------------------------------------------------------------- the session page
    run {
        val r = Rates(onMs = 21 * MIN + 52_000L, offMs = 0, onPct = 3.0, offPct = 0.0, onMah = 143.0, offMah = 0.0, src = SRC_COUNTER)
        val sp = Split(onMs = r.onMs, offMs = 0, awakeMs = 0, deepMs = 0)
        val v = Insight.session(r, sp, 5096)
        near("session: used on screen is mAh over size", v.on.pct, 143.0 * 100 / 5096, 1e-9)
        near("session: screen-on rate matches what is shown above it", v.on.rate!!, v.on.pct / (r.onMs / 3_600_000.0), 1e-9)
        check("session: about 392 mA", v.on.ma in 391..393, "${v.on.ma}")
        check("session: total is the sum", abs(v.total.pct - v.on.pct) < 1e-9 && v.total.mah == 143.0 && v.total.ms == r.onMs)
        check("session: nothing off yet is null, not zero percent an hour", v.off.rate == null && v.off.ma == 0)
        val short = Insight.session(Rates(onMs = 30_000L, onMah = 3.0, src = SRC_COUNTER), Split(), 5096)
        check("session: half a minute gives no rate", short.on.rate == null && short.total.rate == null)
        check("share", Insight.share(25, 100) == 0.25 && Insight.share(5, 0) == 0.0 && Insight.share(200, 100) == 1.0)
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
