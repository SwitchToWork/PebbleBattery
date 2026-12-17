package com.pebble.battery

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Decides which reading to store because the charge counter moved. While the screen is on a reading is taken every second but only about one in ten seconds is stored, so a
 * counter that moves more often than that (a smooth one, or one in 1 mAh steps) would be stored a few seconds after it actually moved, and every rate that is cut at a counter
 * update would then start and end a few seconds late. So the read at which the counter last moved is remembered, and that one is stored when the 10 s are up, not the read
 * that happens to arrive then. A counter that moves less often than every 10 s is stored at the read that saw it move, as before. Feed every read in time order.
 */
class MoveTracker(private val minGapMs: Long = 10_000L) {
    private var lastRead: Sample? = null
    private var pending: Sample? = null
    private var releasedAt = Long.MIN_VALUE / 2

    /** [s] is the new read and [prevStored] the newest stored reading. Returns the reading to store because the counter moved, or null. It is never newer than [s]. */
    fun onRead(s: Sample, prevStored: Sample?): Sample? {
        val r = lastRead; lastRead = s
        if (!s.screen) {
            // the screen just went off: the last move would be lost, and it is the one that tells how much the screen drew
            val p = pending; pending = null
            return if (p != null && prevStored != null && p.t > prevStored.t) p else null
        }
        if (prevStored == null || prevStored.uah <= 0 || s.uah <= 0) { pending = null; return null }
        if (r != null && r.uah > 0 && s.uah != r.uah && Math.abs(s.uah - prevStored.uah) >= 1000L) pending = s
        val p = pending ?: return null
        if (p.t <= prevStored.t) { pending = null; return null }        // a stored reading has been taken since: it already holds this value
        if (s.t - releasedAt < minGapMs) return null
        pending = null; releasedAt = s.t
        return p
    }
}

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

/**
 * Phones with two cells (many of the ones that charge at 65 W or more) often report one cell's worth to Android: the charge counter and the current come out about half, so mAh, mA,
 * watts and health all read about half of the truth (a 67 W charger shows 33 W, a 5 000 mAh battery shows 50% health). The Two-cell switch fixes it but nobody knows to look for it.
 *
 * Nothing in the counter and the current alone says it (both are halved together), but the size the counter implies against the size the phone declares does: the same
 * half at every level. A worn battery gives a ratio that varies and is rarely this low, so this only suggests the switch and never turns it on by itself.
 */
object CellCheck {
    /** True when the counter-implied size is steadily about half of [designMah] (the switch is off, or it would be about the whole). Needs 20 readings at 30 to 95%. */
    fun suspectsTwoCell(samples: List<Sample>, designMah: Int): Boolean {
        if (designMah < 1000) return false
        val ratios = ArrayList<Double>()
        for (i in samples.indices.reversed()) {
            val s = samples[i]
            if (s.uah <= 0 || s.level < 30 || s.level > 95) continue
            ratios.add(s.uah / 1000.0 * 100.0 / s.level / designMah)
            if (ratios.size >= 400) break
        }
        if (ratios.size < 20) return false
        val sorted = ratios.sorted()
        val median = sorted[sorted.size / 2]
        val steady = ratios.count { it in 0.38..0.62 }.toDouble() / ratios.size
        return median in 0.42..0.58 && steady >= 0.9
    }
}
