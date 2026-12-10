package com.pebble.battery

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The history behind the Electric current chart. Every reading goes in; it keeps one point per [bucketMs] (the mean of the readings in that slice, so a reading that
 * jumps for a second does not draw a spike), for the last [keepMs]. The points are written to a file as they are finished and read back at start, so the chart does
 * not start empty when the app is reopened or the system stopped it.
 */
class CurrentLog(private val bucketMs: Long = 5_000L, private val keepMs: Long = 6 * 3_600_000L) {
    private val pts = ArrayList<Pair<Long, Float>>()
    private var bucket = Long.MIN_VALUE
    private var sum = 0.0
    private var n = 0
    private var lastT = 0L

    /** Takes a reading. Returns the point that was just finished (the previous slice), or null while the slice is still filling. */
    fun add(t: Long, mA: Float): Pair<Long, Float>? {
        if (mA.isNaN() || abs(mA) > MAX_MA) return null              // a broken reading must not stretch the chart
        val b = Math.floorDiv(t, bucketMs)
        val done = if (n > 0 && b != bucket) finish() else null
        if (n == 0) bucket = b
        sum += mA; n++; lastT = t
        return done
    }

    private fun finish(): Pair<Long, Float>? {
        val p = lastT to (sum / n).toFloat()
        sum = 0.0; n = 0
        val last = pts.lastOrNull()
        if (last != null && p.first <= last.first) return null           // the clock went back: drop it rather than draw a loop
        pts.add(p)
        val cut = p.first - keepMs
        var drop = 0
        while (drop < pts.size && pts[drop].first < cut) drop++
        if (drop > 0) pts.subList(0, drop).clear()
        return p
    }

    /** Puts back points read from the file (any order, repeats allowed). Anything older than the keep time before the newest point is left out. */
    fun load(list: List<Pair<Long, Float>>) {
        pts.clear(); sum = 0.0; n = 0
        val sorted = list.sortedBy { it.first }
        val newest = sorted.lastOrNull()?.first ?: return
        var prev = Long.MIN_VALUE
        for (p in sorted) if (p.first >= newest - keepMs && p.first > prev) { pts.add(p); prev = p.first }
    }

    /** The finished points plus the slice that is still filling (its mean so far), so the right end of the chart is the latest reading. */
    fun snapshot(): List<Pair<Long, Float>> {
        val out = ArrayList<Pair<Long, Float>>(pts.size + 1)
        out.addAll(pts)
        if (n > 0 && (pts.isEmpty() || lastT > pts.last().first)) out.add(lastT to (sum / n).toFloat())
        return out
    }

    companion object {
        const val MAX_MA = 10_000f
        fun encode(p: Pair<Long, Float>): String = "${p.first},${p.second.roundToInt()}"
        fun decode(line: String): Pair<Long, Float>? {
            val i = line.indexOf(',')
            if (i <= 0) return null
            val t = line.substring(0, i).trim().toLongOrNull() ?: return null
            val v = line.substring(i + 1).trim().toFloatOrNull() ?: return null
            return if (t > 0 && !v.isNaN() && abs(v) <= MAX_MA) t to v else null
        }
    }
}

object CurrentSeries {
    /**
     * What a chart that starts at [from] shows: the log's points where it has them, and the stored readings for the time before the log starts (for example the log
     * is new, or the range is longer than it keeps).
     */
    fun merge(log: List<Pair<Long, Float>>, samples: List<Sample>, from: Long): List<Pair<Long, Float>> {
        val l = log.filter { it.first >= from }
        val firstLog = l.firstOrNull()?.first ?: Long.MAX_VALUE
        val older = samples.filter { it.t >= from && it.t < firstLog && abs(it.mA) <= CurrentLog.MAX_MA }.map { it.t to it.mA.toFloat() }
        return older + l
    }

    /**
     * The vertical range of the current chart: it always contains zero and the data, has an even number of equal steps (the chart labels the bottom, the middle and
     * the top), and is no taller than it has to be, so a phone that only discharges gets a scale that goes down from 0, not one that wastes half the chart on current
     * it never had.
     */
    fun axis(lo: Float, hi: Float): Pair<Float, Float> {
        val top = max(hi, 0f); val bottom = min(lo, 0f)
        val span = max(top - bottom, 50f)
        var best: Triple<Float, Float, Float>? = null            // total height, step, bottom
        for (step in STEPS) {
            val b = floor(bottom / step) * step
            var count = ceil((top - b) / step).toInt().coerceAtLeast(2)
            if (count % 2 == 1) count++
            if (count > 6) continue
            val height = count * step
            if (best == null || height < best.first - 0.001f || (abs(height - best.first) < 0.001f && step > best.second)) best = Triple(height, step, b)
        }
        val (height, _, b) = best ?: Triple(ceil(span / 1000f) * 1000f, 1000f, floor(bottom / 1000f) * 1000f)
        return b to b + height
    }

    private val STEPS = floatArrayOf(10f, 20f, 25f, 50f, 100f, 200f, 250f, 500f, 1000f, 2000f, 2500f, 5000f, 10_000f)
}
