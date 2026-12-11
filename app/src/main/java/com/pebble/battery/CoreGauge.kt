package com.pebble.battery

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How this phone's charge counter behaves, read from the readings the app has stored. Phones differ a lot: some counters move a little every second, some update in
 * steps or only every half minute, some just follow the battery percent, and some have none. That decides how quickly a measured rate can settle, so Diagnostics shows it
 * (and it is the first thing to look at when a figure seems off).
 */
object GaugeProbe {
    enum class Kind { UNKNOWN, NONE, SMOOTH, STEPS, PERCENT }

    class Result(val kind: Kind, val everyS: Int = 0, val stepMah: Double = 0.0, val pairs: Int = 0) {
        val text: String
            get() = when (kind) {
                Kind.UNKNOWN -> "not enough readings with the screen on yet"
                Kind.NONE -> "this phone gives no charge counter, so the current readings and the level steps are used"
                Kind.SMOOTH -> "moves every few seconds, so rates settle quickly"
                Kind.STEPS -> "updates about every $everyS s in steps of ${if (stepMah >= 10) stepMah.roundToInt().toString() else String.format(java.util.Locale.US, "%.1f", stepMah)} mAh, so a rate changes only at an update"
                Kind.PERCENT -> "only moves with the battery percent (steps of about ${stepMah.roundToInt()} mAh), so the current readings are used for the live rates"
            }
    }

    /** Looks at unplugged readings taken with the screen on in the last [spanMs] (screen off is read too rarely to tell how often a counter moves). */
    fun probe(samples: List<Sample>, now: Long, spanMs: Long = 3 * 3_600_000L): Result {
        var pairs = 0; var withCounter = 0; var changed = 0; var changedWithLevel = 0
        val steps = ArrayList<Double>(); val gaps = ArrayList<Long>()
        var lastChangeT = -1L
        var i = 1
        while (i < samples.size) {
            val a = samples[i - 1]; val b = samples[i]
            i++
            if (b.t < now - spanMs || b.t <= a.t || !a.screen || !b.screen || a.plug != PLUG_NONE || b.plug != PLUG_NONE) { lastChangeT = -1L; continue }
            if (b.t - a.t > 5 * 60_000L) { lastChangeT = -1L; continue }
            pairs++
            if (a.uah <= 0 || b.uah <= 0) continue
            withCounter++
            val d = abs(a.uah - b.uah) / 1000.0
            if (d >= 0.9) {
                changed++
                if (a.level != b.level) changedWithLevel++
                steps.add(d)
                if (lastChangeT > 0) gaps.add(b.t - lastChangeT)
                lastChangeT = b.t
            }
        }
        if (pairs < 6) return Result(Kind.UNKNOWN, pairs = pairs)
        if (withCounter < pairs / 2) return Result(Kind.NONE, pairs = pairs)
        if (changed < 3) return Result(Kind.UNKNOWN, pairs = pairs)
        val step = steps.sorted()[steps.size / 2]
        val gap = if (gaps.isEmpty()) 0L else gaps.sorted()[gaps.size / 2]
        // every change came together with a level step (and steps are big): the counter is the percent in disguise
        if (changedWithLevel.toDouble() / changed >= 0.8 && step >= 15.0) return Result(Kind.PERCENT, 0, step, pairs)
        return if (gap in 1..15_000L) Result(Kind.SMOOTH, (gap / 1000).toInt(), step, pairs) else Result(Kind.STEPS, ((gap + 500) / 1000).toInt(), step, pairs)
    }
}
