package com.pebble.battery

import java.util.TimeZone

/** The battery used in one clock hour (or one day) of a window, and how long the screen was on. [start] is the bin's start in ms. */
data class HourBin(val start: Long, val usedPct: Double, val onMs: Long)

object HourMath {
    const val HOUR = 3_600_000L
    const val DAY = 86_400_000L

    /** Start of the bin of size [binMs] (an hour or a day) that holds [t], in local time. */
    fun floor(t: Long, binMs: Long, offsetMs: Long): Long = Math.floorDiv(t + offsetMs, binMs) * binMs - offsetMs

    /**
     * Splits [from]..[to] into bins and says how many percentage points were used while unplugged in each, and the screen-on time.
     * Pairs of readings more than 20 minutes apart are skipped: a gap means the phone was not being watched.
     * [offsetMs] is the time zone offset, so bins line up with the clock on the wall.
     */
    fun bins(samples: List<Sample>, from: Long, to: Long, binMs: Long = HOUR, offsetMs: Long = TimeZone.getDefault().getOffset(to).toLong()): List<HourBin> {
        if (to <= from || binMs <= 0) return emptyList()
        val w = samples.filter { it.t in from..to }.sortedBy { it.t }
        val first = floor(from, binMs, offsetMs)
        val n = (((to - first) + binMs - 1) / binMs).toInt().coerceIn(0, 400)
        val used = DoubleArray(n); val on = LongArray(n)
        fun idx(t: Long) = ((t - first) / binMs).toInt().coerceIn(0, n - 1)
        for (i in 1 until w.size) {
            val a = w[i - 1]; val b = w[i]
            if (b.t - a.t > 20 * 60_000L || a.plug != PLUG_NONE || b.plug != PLUG_NONE) continue
            if (a.level > b.level) used[idx(b.t)] += (a.level - b.level).toDouble()
        }
        // screen-on time: each interval that starts with the screen on counts for up to 30 minutes, cut at the bin edge
        for (i in 1 until w.size) {
            val a = w[i - 1]; val b = w[i]
            if (!a.screen || b.t <= a.t) continue
            var t = a.t; val end = minOf(b.t, a.t + 30 * 60_000L)
            while (t < end) { val k = idx(t); val edge = first + (k + 1) * binMs; val seg = minOf(end, edge) - t; if (seg <= 0) break; on[k] += seg; t += seg }
        }
        return List(n) { HourBin(first + it * binMs, used[it], on[it]) }
    }
}
