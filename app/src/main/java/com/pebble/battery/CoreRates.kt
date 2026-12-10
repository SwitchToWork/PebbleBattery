package com.pebble.battery

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val HOUR = 3_600_000L

const val SRC_NONE = 0       // no charge figure for the window
const val SRC_COUNTER = 1    // the battery's charge counter
const val SRC_CURRENT = 2    // the current readings added up over time

/** No phone battery gives or takes more than this, so a reading or a counter jump above it is a glitch (a wrong unit, or the gauge re-learning) and is ignored. */
const val MAX_PLAUSIBLE_MA = 10_000.0
/** What a phone draws in deep sleep, in mA: only used when the current readings are added up (no usable charge counter), see [RateCalc.window]. */
const val SLEEP_MA = 8.0

/**
 * What the battery gave in a window of unplugged time, split by screen on and off: time, battery points (from the level steps) and charge in mAh.
 * Every rate the app shows (the app's cards, the notification, the widgets) comes from here, so two places can never disagree because they looked at
 * different data. Build one with [RateCalc.window].
 */
data class Rates(
    val onMs: Long = 0, val offMs: Long = 0,
    val onPct: Double = 0.0, val offPct: Double = 0.0,
    val onMah: Double = 0.0, val offMah: Double = 0.0,
    val src: Int = SRC_NONE,
) {
    val spanMs get() = onMs + offMs
    fun ms(on: Boolean) = if (on) onMs else offMs
    fun mah(on: Boolean) = if (on) onMah else offMah

    /** Battery points used while the screen was on or off. Charge divided by the battery's size when both are known (it has no 1% steps), the level steps otherwise. */
    fun pct(on: Boolean, capMah: Int): Double {
        val e = mah(on)
        return if (src != SRC_NONE && capMah > 0 && e > 0) e * 100.0 / capMah else if (on) onPct else offPct
    }

    /** Percent per hour, or null while there is too little to say: 2 minutes of screen-on or 10 minutes of screen-off with a charge figure, 10 minutes and at least one step otherwise. */
    fun rate(on: Boolean, capMah: Int): Double? {
        val ms = ms(on)
        if (ms <= 0) return null
        val h = ms / HOUR.toDouble()
        val e = mah(on)
        val steps = if (on) onPct else offPct
        return when {
            src != SRC_NONE && capMah > 0 && e > 0 && ms >= (if (on) 2 * MIN else 10 * MIN) -> e * 100.0 / capMah / h
            steps > 0 && ms >= 10 * MIN -> steps / h
            else -> null
        }
    }

    /** The same rate as an average current in mA, 0 when unknown. */
    fun ma(on: Boolean, capMah: Int): Int {
        val ms = ms(on); if (ms < 2 * MIN) return 0
        val h = ms / HOUR.toDouble(); val e = mah(on)
        return when {
            src != SRC_NONE && e > 0 -> (e / h).roundToInt()
            capMah > 0 && (if (on) onPct else offPct) > 0 -> (pct(on, capMah) / 100.0 * capMah / h).roundToInt()
            else -> 0
        }
    }

    /** Percent per hour over the whole window (screen on and off together), null for less than 20 minutes. */
    fun average(capMah: Int): Double? {
        if (spanMs < 20 * MIN) return null
        val p = pct(true, capMah) + pct(false, capMah)
        return if (p > 0) p / (spanMs / HOUR.toDouble()) else null
    }
}

object RateCalc {
    private class Seg(val onFrac: Double, val ms: Long, val lost: Double, val dMah: Double, val ma: Double, val awake: Double)

    /**
     * Walks the readings between [from] and [to] and adds up unplugged time only (plugged time with [charging] true, and then points and mAh are what went in, not what came out). An interval belongs to the screen state of its first reading
     * (a stretch longer than seven minutes is a time the monitor was not running; only two minutes of it count as screen-on, see [ScreenGap]), the same rule [UsageMath.split] uses.
     *
     * Charge comes from the battery's charge counter when it moves in small steps. Some phones update it in big steps (a drop of 40 mAh at once would land in whichever
     * interval it happened to fall in), so then the current readings are added up instead: the current in mA times the hours. With neither, only the level steps are known.
     *
     * Adding up current has a trap with the screen off: a reading can only be taken while the processor is awake, and awake is when the phone draws the most, so a reading
     * taken after an hour of deep sleep says nothing about that hour. The readings' own clocks tell how much of the gap the processor really was awake (uptime against
     * elapsed time), so that part gets the reading and the rest gets [SLEEP_MA]. Readings and counter jumps above [MAX_PLAUSIBLE_MA] are glitches and are left out.
     */
    fun window(samples: List<Sample>, from: Long, to: Long, charging: Boolean = false): Rates {
        val segs = ArrayList<Seg>()
        var withCounter = 0; var moved = 0; var counterTotal = 0.0; var anyCurrent = false
        for (i in 1 until samples.size) {
            val a = samples[i - 1]; val b = samples[i]
            if (a.t < from || b.t > to || b.t <= a.t) continue
            if (charging) { if (a.plug == PLUG_NONE || b.plug == PLUG_NONE) continue } else if (a.plug != PLUG_NONE || b.plug != PLUG_NONE) continue
            val dt = b.t - a.t
            val dReal = b.real - a.real; val dUp = b.up - a.up
            val span = if (dReal in 0..(dt * 2 + 5 * MIN) && dUp >= 0) dReal else dt
            if (span <= 0) continue
            val onPart = ScreenGap.onShare(a.screen, span)
            val lost = (if (charging) max(0, b.level - a.level) else max(0, a.level - b.level)).toDouble()      // points added while charging, used otherwise
            var dMah = Double.NaN
            if (a.uah > 0 && b.uah > 0) {
                val d = (if (charging) b.uah - a.uah else a.uah - b.uah) / 1000.0
                if (span < 30_000L || Math.abs(d) / (span / HOUR.toDouble()) <= MAX_PLAUSIBLE_MA) {      // (a very short interval can hold one whole step of a coarse counter)
                    withCounter++
                    if (d != 0.0) moved++
                    dMah = max(0.0, d); counterTotal += dMah
                }
            }
            val ms = listOf(a.mA, b.mA).filter { if (charging) it > 0 else it < 0 }.map { Math.abs(it.toDouble()) }.filter { it <= MAX_PLAUSIBLE_MA }
            val ma = if (ms.isEmpty()) Double.NaN else ms.average()
            if (!ma.isNaN()) anyCurrent = true
            val awake = if (dReal in 1..(dt * 2 + 5 * MIN) && dUp >= 0) (dUp.toDouble() / dReal).coerceIn(0.0, 1.0) else 1.0
            segs.add(Seg(onPart.toDouble() / span, span, lost, dMah, ma, awake))
        }
        // pick the charge source for the whole window
        val counterFine = withCounter >= 3 && counterTotal > 0 && moved.toDouble() / withCounter >= 0.4
        val src = when {
            counterFine -> SRC_COUNTER
            anyCurrent -> SRC_CURRENT
            withCounter > 0 && counterTotal > 0 -> SRC_COUNTER
            else -> SRC_NONE
        }
        var onMs = 0.0; var offMs = 0.0; var onPct = 0.0; var offPct = 0.0; var onMah = 0.0; var offMah = 0.0
        for (s in segs) {
            val f = s.onFrac
            onMs += s.ms * f; offMs += s.ms * (1 - f)
            onPct += s.lost * f; offPct += s.lost * (1 - f)
            val e = when (src) {
                SRC_COUNTER -> if (s.dMah.isNaN()) 0.0 else s.dMah
                SRC_CURRENT -> if (s.ma.isNaN()) 0.0 else (if (f > 0.0 || charging) s.ma else s.ma * s.awake + (1 - s.awake) * min(SLEEP_MA, s.ma)) * s.ms / HOUR.toDouble()
                else -> 0.0
            }
            onMah += e * f; offMah += e * (1 - f)
        }
        return Rates(onMs.roundToInt().toLong(), offMs.roundToInt().toLong(), onPct, offPct, onMah, offMah, src)
    }

    /**
     * The drain figures the app shows. Screen-on and screen-off rates come from the running discharge ([w1]) when it has enough, otherwise from the last day ([w2]),
     * otherwise from the older level-step estimate [base]. The average and the time left use the last day, so one heavy hour does not decide how long the battery lasts.
     */
    fun refine(base: Drain?, w1: Rates?, w2: Rates, level: Int, capMah: Int): Drain? {
        fun pick(on: Boolean): Triple<Double?, Int, Int> {      // rate, mA, where from
            w1?.rate(on, capMah)?.let { return Triple(it, w1.ma(on, capMah), 1) }
            w2.rate(on, capMah)?.let { return Triple(it, w2.ma(on, capMah), 2) }
            (if (on) base?.onPctPerH else base?.offPctPerH)?.takeIf { it >= 0.05 }?.let { return Triple(it, 0, 3) }
            return Triple(null, 0, 0)
        }
        val (on, onMa, onSrc) = pick(true)
        val (off, offMa, offSrc) = pick(false)
        val avg = w2.average(capMah) ?: w1?.average(capMah) ?: base?.pctPerH ?: on ?: off ?: return null
        val r = max(avg, 0.05)
        val left = (level / r * 60).roundToInt()
        return Drain(r, on ?: 0.0, off ?: 0.0, if (left in 1..99 * 60) left else null, onMa, offMa, onSrc, offSrc)
    }

    /** Where Active and Idle came from, in words: "this discharge", "last 24 h", or both when they differ. Empty when there are no rates. */
    fun basis(d: Drain): String {
        fun name(x: Int) = if (x == 1) "this discharge" else "last 24 h"
        val a = d.onSrc; val b = d.offSrc
        return when {
            a == 0 && b == 0 -> ""
            a == 0 -> name(b)
            b == 0 -> name(a)
            name(a) == name(b) -> name(a)
            else -> "active: ${name(a)}, idle: ${name(b)}"
        }
    }
}
