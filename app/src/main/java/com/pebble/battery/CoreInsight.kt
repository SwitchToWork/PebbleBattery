package com.pebble.battery

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val HOUR = 3_600_000L

/**
 * Plain maths behind the Battery info, Battery level, Session and Electric current pages and the extra Home cards (all in the Insight*.kt files).
 * Pure Kotlin, tested on the JVM (tests/InsightTest.kt).
 */
object Insight {
    // ------------------------------------------------------------------ time left
    /** Minutes left in each way of using the phone. A null means the rate is not known yet. */
    data class Left(val total: Int?, val active: Int?, val idle: Int?)

    fun left(level: Int, d: Drain?): Left {
        fun at(rate: Double): Int? = if (rate >= 0.05) (level / rate * 60).roundToInt().takeIf { it in 1..99 * 60 } else null
        if (d == null) return Left(null, null, null)
        return Left(d.minLeft, at(d.onPctPerH), at(d.offPctPerH))
    }

    /** When the battery would reach 0 at [ratePctH], or null when the rate is too small to say. */
    fun emptyAt(now: Long, level: Int, ratePctH: Double): Long? = if (ratePctH >= 0.05 && level > 0) now + (level / ratePctH * HOUR).toLong() else null

    // ------------------------------------------------------------------ the timeline rows
    enum class Row { On, Off, Deep, Awake, Charging }
    class Seg(val from: Long, val to: Long)

    private fun add(list: ArrayList<Seg>, from: Long, to: Long) {
        if (to <= from) return
        val last = list.lastOrNull()
        if (last != null && from <= last.to + 1) { list[list.size - 1] = Seg(last.from, max(last.to, to)) } else list.add(Seg(from, to))
    }

    /**
     * When the screen was on, off, the phone in deep sleep or held awake (the screen off part, split by whether the CPU slept for at least half of it),
     * and when it was charging, between [from] and [to]. Intervals take the state of the reading that starts them; at most 30 minutes of one counts as screen-on.
     */
    fun timeline(samples: List<Sample>, from: Long, to: Long): Map<Row, List<Seg>> {
        val rows = Row.entries.associateWith { ArrayList<Seg>() }
        for (i in 1 until samples.size) {
            val a = samples[i - 1]; val b = samples[i]
            if (b.t <= a.t || b.t <= from || a.t >= to) continue
            val dt = b.t - a.t
            val s0 = max(a.t, from); val s1 = min(b.t, to)
            if (a.plug != PLUG_NONE) add(rows.getValue(Row.Charging), s0, s1)
            val onEnd = if (a.screen) a.t + min(dt, 30 * MIN) else a.t
            if (a.screen) add(rows.getValue(Row.On), s0, min(onEnd, to))
            val o0 = max(onEnd, from); val o1 = s1
            if (o1 > o0) {
                add(rows.getValue(Row.Off), o0, o1)
                val dReal = b.real - a.real; val dUp = b.up - a.up
                val offSpan = b.t - onEnd
                val clockOk = dReal in 0..(dt * 2 + 5 * MIN) && dUp >= 0
                val deep = if (clockOk && offSpan > 0) (dReal - dUp).coerceIn(0, offSpan) else 0L
                add(rows.getValue(if (offSpan > 0 && deep * 2 >= offSpan) Row.Deep else Row.Awake), o0, o1)
            }
        }
        return rows
    }

    // ------------------------------------------------------------------ the level in a window
    class LevelStats(val lowest: Int, val average: Double, val highest: Int, val latest: Int, val latestAt: Long, val count: Int, val spanMs: Long)

    /** Lowest, highest, time-weighted average and latest level of the readings between [from] and [to]. */
    fun levelStats(samples: List<Sample>, from: Long, to: Long): LevelStats? {
        val w = samples.filter { it.t in from..to }
        if (w.isEmpty()) return null
        var sum = 0.0; var total = 0L
        for (i in 0 until w.size - 1) { val dt = w[i + 1].t - w[i].t; sum += w[i].level.toDouble() * dt; total += dt }
        val avg = if (total > 0) sum / total else w.map { it.level }.average()
        return LevelStats(w.minOf { it.level }, avg, w.maxOf { it.level }, w.last().level, w.last().t, w.size, w.last().t - w.first().t)
    }

    // ------------------------------------------------------------------ zoom and pan of a time axis
    data class View(val from: Long, val to: Long) { val span get() = to - from }

    private fun clamp(from: Long, span: Long, bounds: View): View {
        val sp = min(span, bounds.span)
        val f = from.coerceIn(bounds.from, max(bounds.from, bounds.to - sp))
        return View(f, f + sp)
    }

    /** The last [spanMs] of [bounds]. */
    fun lastView(bounds: View, spanMs: Long): View = clamp(bounds.to - spanMs, spanMs, bounds)

    /** Zooms by [factor] (above 1 zooms in) around [focus], a position from 0 (left edge) to 1 (right edge) that stays where it is on screen. */
    fun zoom(v: View, factor: Double, focus: Double, bounds: View, minSpan: Long = 10 * MIN): View {
        if (factor <= 0.0 || bounds.span <= 0) return v
        val f = focus.coerceIn(0.0, 1.0)
        val newSpan = (v.span / factor).toLong().coerceIn(min(minSpan, bounds.span), bounds.span)
        val anchor = v.from + (v.span * f).toLong()
        return clamp(anchor - (newSpan * f).toLong(), newSpan, bounds)
    }

    /** Moves the view by [dFrac] of its own width (positive moves later in time), never past [bounds]. */
    fun pan(v: View, dFrac: Double, bounds: View): View = clamp(v.from + (v.span * dFrac).toLong(), v.span, bounds)

    // ------------------------------------------------------------------ bars
    /** One bar of the level chart: [level] is 0 to 100, or -1 for no data. [projected] bars lie after now and follow the drain rate. */
    class LevelBar(val level: Float, val projected: Boolean)

    /**
     * [n] bars across [from] to [to]. A bar shows the last reading at or before its end. Bars after [now] fall from the latest level at [ratePctH], and stop at 0.
     */
    fun bars(samples: List<Sample>, from: Long, to: Long, n: Int, now: Long, ratePctH: Double): List<LevelBar> {
        if (n <= 0 || to <= from) return emptyList()
        val w = samples.filter { it.t <= now }
        val nowLevel = w.lastOrNull()?.level ?: return List(n) { LevelBar(-1f, false) }
        val out = ArrayList<LevelBar>(n)
        var j = 0; var carry = -1f
        for (i in 0 until n) {
            val t0 = from + (to - from) * i / n; val t1 = from + (to - from) * (i + 1) / n
            if (t0 >= now) {
                val mid = (t0 + t1) / 2
                val lv = if (ratePctH >= 0.05) max(0.0, nowLevel - ratePctH * (mid - now) / HOUR).toFloat() else nowLevel.toFloat()
                out.add(LevelBar(lv, true))
            } else {
                while (j < w.size && w[j].t <= t1) { if (w[j].t >= from || carry < 0f) carry = w[j].level.toFloat(); j++ }
                out.add(LevelBar(if (w.firstOrNull()?.let { it.t > t1 } == true) -1f else carry, false))
            }
        }
        return out
    }

    // ------------------------------------------------------------------ thinning a busy series for a chart
    /**
     * Brings a time-ordered series down to at most [n] points by averaging neighbours, so a reading taken every second does not draw a solid smear.
     * The first and last points are kept exactly (the axis and the "now" marker stay true); the points between are the mean time and mean value of equal runs.
     */
    fun bucket(points: List<Pair<Long, Float>>, n: Int): List<Pair<Long, Float>> {
        if (n < 3 || points.size <= n) return points
        val mid = points.subList(1, points.size - 1)
        val k = n - 2
        val base = points.first().first
        val out = ArrayList<Pair<Long, Float>>(n)
        out.add(points.first())
        for (b in 0 until k) {
            val lo = (mid.size.toLong() * b / k).toInt(); val hi = (mid.size.toLong() * (b + 1) / k).toInt()
            if (hi <= lo) continue
            var ts = 0.0; var vs = 0.0
            for (i in lo until hi) { ts += (mid[i].first - base).toDouble(); vs += mid[i].second }
            val cnt = hi - lo
            out.add((base + (ts / cnt).toLong()) to (vs / cnt).toFloat())
        }
        out.add(points.last())
        return out
    }

    // ------------------------------------------------------------------ electric current
    class CurStats(val avg: Int, val min: Int, val max: Int, val n: Int)

    fun currentStats(mA: List<Float>): CurStats? =
        if (mA.isEmpty()) null else CurStats(mA.average().roundToInt(), mA.min().roundToInt(), mA.max().roundToInt(), mA.size)

    // ------------------------------------------------------------------ one session page
    /** Time, points, charge, rate and average current of one part (screen on, screen off, or all of it). [rate] and [ma] are null/0 while there is too little to say. */
    class Part(val ms: Long, val pct: Double, val mah: Double, val rate: Double?, val ma: Int)

    class SessionView(val total: Part, val on: Part, val off: Part, val deepMs: Long, val awakeMs: Long)

    /** A running or finished discharge (or charge) as the Session page shows it. [sp] gives the deep-sleep and awake time of the same window. */
    fun session(r: Rates, sp: Split, cap: Int): SessionView {
        fun part(on: Boolean) = Part(r.ms(on), r.pct(on, cap), r.mah(on), r.rate(on, cap), r.ma(on, cap))
        val on = part(true); val off = part(false)
        val ms = r.spanMs; val pct = on.pct + off.pct; val mah = on.mah + off.mah
        val h = ms / HOUR.toDouble()
        val total = Part(ms, pct, mah, if (ms >= 2 * MIN && pct > 0) pct / h else null, if (ms >= 2 * MIN && mah > 0) (mah / h).roundToInt() else 0)
        return SessionView(total, on, off, sp.deepMs, sp.awakeMs)
    }

    /** Share (0 to 1) of [part] in [whole], 0 when [whole] is empty. */
    fun share(part: Long, whole: Long): Double = if (whole <= 0) 0.0 else (part.toDouble() / whole).coerceIn(0.0, 1.0)
}
