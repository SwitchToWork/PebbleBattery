package com.pebble.battery

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val HOLD = 5 * MIN            // a mode change shorter than this does not split a session
private const val MAX_GAP = 20 * MIN        // no readings for this long (service was dead): close the session instead of guessing
private const val IDLE = 2
private const val MAX_BRIDGE = 3 * 24 * 60 * MIN     // a silence longer than this ends the discharge even if nothing says the phone was charged

/**
 * How much of the time between two readings to call screen-on when the first reading had the screen on. While the screen is on the monitor reads every second and
 * the app stores one at least every five minutes, and a change of the screen is always stored, so a longer stretch after a screen-on reading can only be a time the
 * monitor was not running (the system stopped it). What the screen did then is not known; two minutes are assumed (the phone had just been used), the rest is off.
 */
object ScreenGap {
    const val LIVE_MAX = 7 * MIN
    const val ASSUMED = 2 * MIN
    fun onShare(screenOn: Boolean, span: Long): Long = if (!screenOn || span <= 0) 0L else if (span <= LIVE_MAX) span else ASSUMED
}

/**
 * Turns a stream of readings into charge and discharge sessions.
 * CHARGE = status is CHARGING, DISCHARGE = not plugged, IDLE = plugged but not charging (full, or paused by the phone).
 * A charge ends when the battery reports full or the cable is pulled; a discharge ends when the phone is plugged in.
 */
class SessionTracker {
    var bestW: Double = 0.0

    private class Acc(var kind: Int, var start: Sample) {
        var last: Sample = start
        var plug = start.plug
        var uah0 = if (start.uah > 0) start.uah else 0L
        var uah1 = uah0
        var n = 1; var sumMa = abs(start.mA.toLong()); var sumW = start.watts
        var maxT10 = start.tenthC; var sumT10 = start.tenthC.toLong()
        var onMs = 0L; var awakeMs = 0L; var deepMs = 0L
        var n80 = 0; var s80 = 0.0; var q80 = 0.0
        var full = false
        init { cc(start) }
        fun cc(s: Sample) { if (kind == KIND_CHARGE && s.level <= 80 && s.mA > 0) { n80++; s80 += s.mA; q80 += s.mA.toDouble() * s.mA } }
        fun add(s: Sample) {
            val dt = s.t - last.t
            if (dt > 0) {
                val onPart = ScreenGap.onShare(last.screen, dt)
                val offPart = dt - onPart
                onMs += onPart
                val dReal = s.real - last.real; val dUp = s.up - last.up
                val clockOk = dReal in 0..(dt * 2 + 5 * MIN) && dUp >= 0
                val deep = if (clockOk) (dReal - dUp).coerceIn(0, offPart) else 0L
                deepMs += deep; awakeMs += offPart - deep
            }
            n++; sumMa += abs(s.mA.toLong()); sumW += s.watts
            if (s.tenthC > maxT10) maxT10 = s.tenthC
            sumT10 += s.tenthC
            if (plug == PLUG_NONE && s.plug != PLUG_NONE) plug = s.plug
            if (s.uah > 0) { if (uah0 == 0L) uah0 = s.uah; uah1 = s.uah }
            cc(s); last = s
        }
    }

    private var acc: Acc? = null
    private var pendingSince = 0L
    private var pendingFirst: Sample? = null

    /** What the phone is doing at this reading: [KIND_CHARGE], [KIND_DISCHARGE], or 2 for plugged in but not charging. */
    fun modeNow(s: Sample): Int = modeOf(s)

    /** The first reading of a plug or unplug that is not confirmed yet (it takes five minutes to confirm one), or null when nothing is waiting. */
    fun pendingStart(): Sample? = pendingFirst

    private fun modeOf(s: Sample) = when { s.status == STATUS_CHARGING -> KIND_CHARGE; s.plug == PLUG_NONE -> KIND_DISCHARGE; else -> IDLE }

    private fun build(a: Acc, end: Long, open: Boolean): Session {
        val charge = a.kind == KIND_CHARGE
        val drop = if (a.uah0 > 0 && a.uah1 > 0) (if (charge) a.uah1 - a.uah0 else a.uah0 - a.uah1) / 1000.0 else 0.0
        val mAh = max(0.0, drop).roundToInt()
        val delta = abs(a.last.level - a.start.level)
        val capEst = if (a.n >= 20 && delta >= 1 && mAh > 0) (mAh * 100.0 / delta).roundToInt() else 0
        val avgW = a.sumW / a.n
        val mean = if (a.n80 > 0) a.s80 / a.n80 else 0.0
        val sd = if (a.n80 >= 3) Math.sqrt(max(0.0, a.q80 / a.n80 - mean * mean)) else 0.0
        val score = if (charge) ChargeScore.compute(avgW, max(bestW, avgW), a.maxT10, if (a.n80 >= 3) mean else 0.0, sd) else 0
        return Session(a.kind, a.start.t, end, a.start.level, a.last.level, mAh, (a.sumMa / a.n).toInt(), avgW, a.maxT10, (a.sumT10 / a.n).toInt(), a.plug,
            a.onMs, a.awakeMs, a.deepMs, score, capEst, a.full, open)
    }

    private fun finish(a: Acc): Session? {
        val s = build(a, a.last.t, false)
        val tiny = s.delta == 0 && (s.ms < 3 * MIN || (s.isCharge && s.startLevel >= 99))
        return if (tiny) null else s
    }

    /** Feed every reading in time order. Returns the session that just ended, if any. */
    fun feed(s: Sample): Session? {
        val a = acc
        val mode = modeOf(s)
        if (a == null) { open(s, mode); return null }
        if (s.t - a.last.t > MAX_GAP) {
            // The monitor was not running for a while (the system stopped it overnight, say). A discharge that is still a discharge afterwards carries on: starting a new one
            // would throw away everything since the unplug and make "since unplug", the rates and the notification start again from the moment the app woke up.
            if (bridges(a, s, mode)) { clearPending(); a.add(s); return null }
            acc = null; clearPending(); val done = finish(a); open(s, mode); return done
        }
        if (mode == a.kind) {
            clearPending(); a.add(s)
            if (a.kind == KIND_CHARGE && s.status == STATUS_FULL) { a.full = true; acc = null; return finish(a) }
            return null
        }
        // a charge that reaches full is reported as FULL while still plugged: that is the natural end of a charge
        if (a.kind == KIND_CHARGE && s.status == STATUS_FULL) { a.add(s); a.full = true; acc = null; clearPending(); return finish(a) }
        if (pendingFirst == null) { pendingFirst = s; pendingSince = s.t }
        if (s.t - pendingSince >= HOLD) {
            val first = pendingFirst!!
            acc = null; clearPending()
            val done = finish(a)
            if (mode != IDLE) { val n = Acc(mode, first); if (s.t > first.t) n.add(s); acc = n }
            return done
        }
        return null
    }

    /**
     * True when a discharge can carry on over a silence: still unplugged, and nothing says it was charged meanwhile (the level did not go up and neither did the charge
     * counter). A charge is never carried over a silence: the cable may have been pulled in it.
     */
    private fun bridges(a: Acc, s: Sample, mode: Int): Boolean {
        if (a.kind != KIND_DISCHARGE || mode != KIND_DISCHARGE) return false
        if (s.t - a.last.t > MAX_BRIDGE || s.level > a.last.level) return false
        if (s.uah > 0 && a.last.uah > 0 && s.uah - a.last.uah > 30_000L) return false
        return true
    }

    private fun open(s: Sample, mode: Int) { clearPending(); acc = if (mode == IDLE) null else Acc(mode, s) }
    private fun clearPending() { pendingFirst = null; pendingSince = 0 }

    /** The running session as a snapshot (open = true), or null when nothing is running. */
    fun running(now: Long): Session? = acc?.let { build(it, max(now, it.last.t), true) }

    // ---- persistence: one line so the state survives the process being killed
    fun encode(): String {
        val a = acc ?: return "0"
        val f = listOf(1, a.kind, Codec.sampleLine(a.start), Codec.sampleLine(a.last), a.plug, a.uah0, a.uah1, a.n, a.sumMa, a.sumW, a.maxT10, a.sumT10, a.onMs, a.awakeMs, a.deepMs, a.n80, a.s80, a.q80,
            if (a.full) 1 else 0, pendingSince, pendingFirst?.let { Codec.sampleLine(it) } ?: "-")
        return f.joinToString("|")
    }

    companion object {
        fun restore(line: String?): SessionTracker {
            val t = SessionTracker()
            try {
                val p = line?.split('|') ?: return t
                if (p.size < 21 || p[0] != "1") return t
                val start = Codec.sample(p[2]) ?: return t
                val a = Acc(p[1].toInt(), start)
                a.last = Codec.sample(p[3]) ?: return t
                a.plug = p[4].toInt(); a.uah0 = p[5].toLong(); a.uah1 = p[6].toLong(); a.n = p[7].toInt(); a.sumMa = p[8].toLong(); a.sumW = p[9].toDouble()
                while (a.n > 0 && a.sumW / a.n > 500.0) a.sumW /= 1000.0     // saved by a build that read micro-volts as milli-volts
                a.maxT10 = p[10].toInt(); a.sumT10 = p[11].toLong(); a.onMs = p[12].toLong(); a.awakeMs = p[13].toLong(); a.deepMs = p[14].toLong()
                a.n80 = p[15].toInt(); a.s80 = p[16].toDouble(); a.q80 = p[17].toDouble(); a.full = p[18] == "1"
                t.pendingSince = p[19].toLong(); t.pendingFirst = if (p[20] == "-") null else Codec.sample(p[20])
                t.acc = a
            } catch (e: Exception) { return SessionTracker() }
            return t
        }
    }
}

/**
 * What the phone is doing right now, as a session snapshot. The tracker waits five minutes before it believes a plug or an unplug (a flicker must not split a
 * session), so for those five minutes its running session is still the old one, and anything that says "since you plugged in" or "since you unplugged" would show
 * the old session's numbers: the notification kept the discharge figures after the charger went in. Those places use this instead, which starts at the first
 * reading of the new state and goes back to the running session if the change turns out to be a flicker.
 */
object LiveSession {
    /** [samples] must end with the reading the phone is showing now. Null when plugged in but not charging (nothing is being charged or used). */
    fun of(tracker: SessionTracker, samples: List<Sample>, cur: Sample?, now: Long): Session? {
        val run = tracker.running(now)
        if (cur == null) return run
        val mode = tracker.modeNow(cur)
        if (run != null && run.kind == mode) return run
        if (mode == IDLE) return null
        val from = tracker.pendingStart()?.t ?: cur.t
        val scratch = SessionTracker()
        scratch.bestW = tracker.bestW
        for (x in samples) if (x.t >= from) scratch.feed(x)
        return scratch.running(now)
    }
}
