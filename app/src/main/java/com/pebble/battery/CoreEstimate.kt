package com.pebble.battery

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MIN = 60_000L
private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

// ------------------------------------------------------------------ reading the current sensor
/**
 * Phones disagree about CURRENT_NOW: most report micro-amps, some milli-amps, and a few report charging as negative.
 * This learns both from what it sees (a charging phone should show a few hundred to a few thousand mA and a positive sign),
 * unless the user has picked a unit or sign in Settings.
 */
class CurrentCal {
    private var uaVotes = 0; private var maVotes = 0; private var normal = 0; private var inverted = 0

    fun observe(raw: Long, status: Int, plug: Int) {
        val a = abs(raw)
        if (a >= 20_000) uaVotes = min(uaVotes + 1, 5000)
        else if (plug != PLUG_NONE && status == STATUS_CHARGING && a in 100..19_999) maVotes = min(maVotes + 1, 5000)
        else if (a in 30..2_000) maVotes = min(maVotes + 1, 5000)   // a phone that reports micro-amps never shows 2 mA or less while running, so this is milli-amps. Counts on battery too: before, a milli-amp phone that was never charged was read as micro-amps and showed 0 mA
        if (plug != PLUG_NONE && status == STATUS_CHARGING && a > 50) { if (raw > 0) normal = min(normal + 1, 5000) else inverted = min(inverted + 1, 5000) }
        else if (plug == PLUG_NONE && status == STATUS_DISCHARGING && a > 50) { if (raw < 0) normal = min(normal + 1, 5000) else inverted = min(inverted + 1, 5000) }
    }
    fun isMicro(c: Calib) = when (c.unitMode) { 1 -> false; 2 -> true; else -> uaVotes >= maVotes }
    fun isInverted(c: Calib) = when (c.signMode) { 1 -> false; 2 -> true; else -> inverted > normal + 3 }

    /** Raw CURRENT_NOW to signed milli-amps, positive while charging. */
    fun toMa(raw: Long, c: Calib): Int {
        val a = abs(raw)
        // A reading of 20 000 or more cannot be milli-amps (20 A), so it is micro-amps whatever was learned or chosen.
        // A chosen unit that gives an impossible number is ignored for that reading: "mA" with 556 000 would have shown a clamped -30 000 mA, and
        // "µA" with 387 would mean 0.4 mA, which no running phone draws.
        val micro = when (c.unitMode) { 1 -> a >= 50_000; 2 -> a >= 1_000; else -> a >= 20_000 || isMicro(c) }
        var v = if (micro) raw / 1000.0 else raw.toDouble()
        if (isInverted(c)) v = -v
        if (c.twoCell) v *= 2
        return v.roundToInt().coerceIn(-30_000, 30_000)
    }
    /** In words, for the Diagnostics page: how the phone's current reading is being read. */
    fun unitText(c: Calib): String = when (c.unitMode) { 1 -> "milli-amps (chosen in Settings)"; 2 -> "micro-amps (chosen in Settings)"; else -> if (isMicro(c)) "micro-amps (learned)" else "milli-amps (learned)" }
    fun signText(c: Calib): String = when (c.signMode) { 1 -> "as reported (chosen in Settings)"; 2 -> "flipped (chosen in Settings)"; else -> if (isInverted(c)) "flipped (learned)" else "as reported (learned)" }
    fun votesText(): String = "micro-amp $uaVotes, milli-amp $maVotes; sign normal $normal, flipped $inverted"
    fun state() = "$uaVotes,$maVotes,$normal,$inverted"
    fun restore(s: String) { val p = s.split(',').mapNotNull { it.toIntOrNull() }; if (p.size == 4) { uaVotes = p[0]; maVotes = p[1]; normal = p[2]; inverted = p[3] } }
}

// ------------------------------------------------------------------ units the phone may get wrong
/**
 * EXTRA_VOLTAGE is meant to be milli-volts (3 850). Some phones report micro-volts (3 850 000) and a few whole volts (4).
 * Returns milli-volts, or 0 when the number makes no sense. A micro-volt reading used as milli-volts made every power figure 1000 times too big.
 */
fun normMv(raw: Int): Int {
    var v = raw.toLong()
    if (v <= 0) return 0
    if (v < 100) v *= 1000
    while (v > 20_000) v = (v + 500) / 1000
    return if (v in 2_000..20_000) v.toInt() else 0
}

/**
 * CHARGE_COUNTER is meant to be micro-amp-hours. A few phones give milli-amp-hours (a thousand times too small) or a thousand times too much.
 * With the design capacity known, the reading is compared with what [level] percent of it should be and corrected by 1000 when it is clearly off by that factor.
 */
fun normUah(raw: Long, level: Int, designMah: Int): Long {
    if (raw <= 0 || designMah <= 0 || level < 10) return raw
    val expected = level / 100.0 * designMah * 1000.0
    val r = raw / expected
    return when {
        r in 0.0002..0.01 -> raw * 1000
        r in 100.0..5000.0 -> raw / 1000
        else -> raw
    }
}

// ------------------------------------------------------------------ labels
fun speedLabel(watts: Double, plug: Int): String = when {
    plug == PLUG_NONE -> "Not charging"
    plug == PLUG_WIRELESS -> if (watts < 4) "Slow wireless" else if (watts < 10) "Wireless" else "Fast wireless"
    watts < 2.5 -> "Slow charging"
    watts < 7.0 -> "Charging"
    watts < 18.0 -> "Fast charging"
    else -> "Super fast charging"
}
fun plugName(plug: Int): String = when (plug) { PLUG_AC -> "Wall charger"; PLUG_USB -> "USB"; PLUG_WIRELESS -> "Wireless"; PLUG_DOCK -> "Dock"; else -> "Not plugged in" }
fun plugShort(plug: Int): String = when (plug) { PLUG_AC -> "Wall"; PLUG_USB -> "USB"; PLUG_WIRELESS -> "Wireless"; PLUG_DOCK -> "Dock"; else -> "-" }
fun scoreWord(score: Int): String = when { score >= 80 -> "Excellent"; score >= 60 -> "Good"; score >= 40 -> "Fair"; else -> "Poor" }

// ------------------------------------------------------------------ charge score
object ChargeScore {
    /**
     * 0-100 from three things: how fast (45%), how cool (35%) and how steady (20%) the charge was.
     * Speed is measured against your own fastest charger, but never against less than 15 W, so a slow charger cannot score full marks.
     * Heat: 35 C or cooler is perfect, 45 C or hotter is zero. Steadiness: the spread of the current while charging up to 80%.
     */
    fun compute(avgW: Double, bestW: Double, maxT10: Int, ccMean: Double, ccStd: Double): Int {
        val speed = (avgW / max(bestW, 15.0)).coerceIn(0.0, 1.0)
        val heat = ((45.0 - maxT10 / 10.0) / 10.0).coerceIn(0.0, 1.0)
        val cv = if (ccMean > 1) ccStd / ccMean else 0.0
        val steady = (1.0 - cv * 2).coerceIn(0.0, 1.0)
        return (100 * (0.45 * speed + 0.35 * heat + 0.20 * steady)).roundToInt().coerceIn(0, 100)
    }
}

// ------------------------------------------------------------------ time split and mAh by screen state
object UsageMath {
    /** Splits the samples between [from] and [to] into screen on, screen off, awake (CPU running, screen off) and deep sleep. */
    fun split(samples: List<Sample>, from: Long, to: Long): Split {
        var on = 0L; var off = 0L; var awake = 0L; var deep = 0L; var onMah = 0.0; var offMah = 0.0; var onPct = 0.0; var offPct = 0.0
        var first: Sample? = null; var last: Sample? = null
        for (i in 1 until samples.size) {
            val a = samples[i - 1]; val b = samples[i]
            if (a.t < from || b.t > to || b.t <= a.t) continue
            if (first == null) first = a; last = b
            val dt = b.t - a.t
            val dReal = b.real - a.real; val dUp = b.up - a.up
            val clockOk = dReal in 0..(dt * 2 + 5 * MIN) && dUp >= 0
            val span = if (clockOk) dReal else dt
            val onPart = ScreenGap.onShare(a.screen, span)
            val offPart = span - onPart
            on += onPart; off += offPart
            if (clockOk) { val d = (dReal - dUp).coerceIn(0, offPart); deep += d; awake += offPart - d } else awake += offPart
            if (a.plug == PLUG_NONE && b.plug == PLUG_NONE && span > 0) {
                val lost = max(0, a.level - b.level).toDouble(); val f = onPart.toDouble() / span
                onPct += lost * f; offPct += lost * (1 - f)
            }
            if (a.plug == PLUG_NONE && b.plug == PLUG_NONE && a.uah > 0 && b.uah > 0) {
                val drop = (a.uah - b.uah) / 1000.0
                if (drop > 0 && span > 0) { val f = onPart.toDouble() / span; onMah += drop * f; offMah += drop * (1 - f) }
            }
        }
        return Split(on, off, awake, deep, onMah, offMah, first?.level ?: 0, last?.level ?: 0, (last?.t ?: 0) - (first?.t ?: 0), onPct, offPct)
    }

    /** Average extra current (mA) the screen costs, from discharging samples. Defaults to 350 when there is too little data. */
    fun screenLoadMa(samples: List<Sample>): Int {
        val on = samples.filter { it.plug == PLUG_NONE && it.screen && it.mA < 0 }.map { -it.mA }
        val off = samples.filter { it.plug == PLUG_NONE && !it.screen && it.mA < 0 }.map { -it.mA }
        if (on.size < 10 || off.size < 10) return 350
        return (on.average() - off.average()).roundToInt().coerceIn(50, 3000)
    }

    fun temp(samples: List<Sample>): TempStats? {
        if (samples.isEmpty()) return null
        var mn = Int.MAX_VALUE; var mx = Int.MIN_VALUE; var sum = 0L; var at = 0L
        for (s in samples) { if (s.tenthC < mn) mn = s.tenthC; if (s.tenthC > mx) { mx = s.tenthC; at = s.t }; sum += s.tenthC }
        return TempStats(mn / 10.0, sum / 10.0 / samples.size, mx / 10.0, at)
    }
}

// ------------------------------------------------------------------ health
object HealthEst {
    /**
     * Capacity is estimated per session (charge counter change divided by the level change) and combined here as a weighted median.
     * Charges count fully, discharges half (the counter drifts a little more while the phone is busy). Anything outside 40% to 130% of design is ignored.
     */
    fun estimate(sessions: List<Session>, design: Int, now: Long): Health {
        val use = sessions.filter { it.capEst > 0 && now - it.end < 120 * DAY && (design <= 0 || it.capEst in (design * 0.4).toInt()..(design * 1.3).toInt()) }
        if (use.isEmpty()) return Health()
        val w = use.map { abs(it.delta) * (if (it.isCharge) 1.0 else 0.5) }
        val order = use.indices.sortedBy { use[it].capEst }
        val total = w.sum(); var acc = 0.0; var cap = use[order.last()].capEst
        for (i in order) { acc += w[i]; if (acc >= total / 2) { cap = use[i].capEst; break } }
        val points = use.sumOf { abs(it.delta) }
        val conf = when { points >= 200 && use.size >= 4 -> Confidence.High; points >= 80 && use.size >= 2 -> Confidence.Medium; else -> Confidence.Low }
        val pct = if (design > 0) min(100, (cap * 100.0 / design).roundToInt()) else 0
        return Health(cap, pct, conf, use.size, points)
    }

    /** Equivalent full cycles from the charge that went in since the app started recording. */
    fun cycles(sessions: List<Session>, design: Int): Double =
        if (design <= 0) 0.0 else sessions.filter { it.isCharge }.sumOf { it.mAh.toDouble() } / design

    fun wearPerCycle(design: Int, cap: Int, cycles: Int): Double = if (cycles > 0 && cap in 1..design) (design - cap).toDouble() / cycles else 0.0

    /** Month (as yyyymm) to health percent, using that month's sessions. */
    fun byMonth(sessions: List<Session>, design: Int, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Int, Int>> {
        if (design <= 0) return emptyList()
        val groups = sessions.filter { it.capEst > 0 && it.capEst in (design * 0.4).toInt()..(design * 1.3).toInt() }
            .groupBy { Instant.ofEpochMilli(it.end).atZone(zone).let { z -> z.year * 100 + z.monthValue } }
        return groups.toSortedMap().map { (k, v) -> k to min(100, (estimate(v, design, v.maxOf { it.end }).capMah * 100.0 / design).roundToInt()) }
    }
}

// ------------------------------------------------------------------ time to full
/** minutes it took to go from level l to l+1 while charging, learned from your own charges. [seen] says how many readings back each entry. */
class Curve(val minPerPct: DoubleArray = DoubleArray(100), val seen: IntArray = IntArray(100))

object CurveLearn {
    fun learn(samples: List<Sample>, plug: Int? = null): Curve {
        val obs = Array(100) { ArrayList<Double>() }
        var first = HashMap<Int, Long>(); var startLevel = -1; var prev: Sample? = null
        fun flush() {
            for (l in 0..98) { val a = first[l]; val b = first[l + 1]; if (a != null && b != null && l > startLevel) { val m = (b - a) / MIN.toDouble(); if (m in 0.2..60.0) obs[l].add(m) } }
            first = HashMap(); startLevel = -1
        }
        for (s in samples) {
            val ok = s.status == STATUS_CHARGING && s.plugged && (plug == null || s.plug == plug)
            val p = prev
            if (!ok || (p != null && s.t - p.t > 5 * MIN)) { flush() }
            if (ok) { if (startLevel < 0) startLevel = s.level; if (!first.containsKey(s.level)) first[s.level] = s.t }
            prev = s
        }
        flush()
        val c = Curve()
        for (l in 0..99) { val o = obs[l].sorted(); c.seen[l] = o.size; if (o.isNotEmpty()) c.minPerPct[l] = o[o.size / 2] }
        return c
    }
}

object Ttfmath {
    /** Slow-down factor above 80% (the battery accepts less current as it fills): 1x at 80%, 4x at 100%. */
    private fun taper(l: Int) = 1.0 + 3.0 * max(0, l - 80) / 20.0

    fun timeToFull(level: Int, capMah: Int, nowMa: Int, curve: Curve?, loadMa: Int): Ttf? {
        if (level >= 100 || nowMa < 50 || capMah <= 0) return null
        val baseMa = nowMa * taper(level)   // the current now is already slowed by the taper at this level, so scale back up to the full-speed current
        var m = 0.0
        for (l in level until 100) {
            m += if (curve != null && curve.seen[l] >= 3) curve.minPerPct[l]
            else capMah / 100.0 / (baseMa / taper(l)) * 60.0
        }
        val off = m.roundToInt().coerceAtLeast(1)
        val net = nowMa - loadMa
        val on = if (net < 50) null else (m * nowMa / net).roundToInt().coerceAtLeast(off)
        return Ttf(off, on)
    }
}

// ------------------------------------------------------------------ drain
object DrainEst {
    /** Percent per hour while the screen is on and off over the last 24 h, blended by how long the screen was on, and what that means for time left. */
    fun estimate(samples: List<Sample>, now: Long, level: Int): Drain? {
        val recent = samples.filter { it.plug == PLUG_NONE && now - it.t <= 3 * HOUR }
        var slope = Double.NaN
        if (recent.size >= 2 && recent.last().t - recent.first().t >= 15 * MIN) {
            val t0 = recent.first().t; val xs = recent.map { (it.t - t0) / HOUR.toDouble() }; val ys = recent.map { it.level.toDouble() }
            val mx = xs.average(); val my = ys.average(); var num = 0.0; var den = 0.0
            for (i in xs.indices) { num += (xs[i] - mx) * (ys[i] - my); den += (xs[i] - mx) * (xs[i] - mx) }
            if (den > 1e-9) slope = -num / den
        }
        var onH = 0.0; var offH = 0.0; var onDrop = 0.0; var offDrop = 0.0
        val day = samples.filter { now - it.t <= DAY }
        class Step(val h: Double, val drop: Double, val on: Boolean)
        val steps = ArrayList<Step>()
        for (i in 1 until day.size) {
            val a = day[i - 1]; val b = day[i]
            if (a.plug != PLUG_NONE || b.plug != PLUG_NONE || b.t <= a.t) continue
            steps.add(Step((b.t - a.t) / HOUR.toDouble(), max(0, a.level - b.level).toDouble(), a.screen))
        }
        // The level only moves in whole points but time keeps running, so points over time up to "now" would slide down between two steps. Count from after the first
        // step to the last one, so both sides cover the same stretch (see Rates).
        val first = steps.indexOfFirst { it.drop > 0 }; val last = steps.indexOfLast { it.drop > 0 }
        if (first >= 0 && last > first) for (k in first + 1..last) {
            val st = steps[k]
            if (st.on) { onH += min(st.h, 0.5); onDrop += st.drop } else { offH += st.h; offDrop += st.drop }
        }
        val on = if (onH > 0.1) onDrop / onH else Double.NaN; val off = if (offH > 0.1) offDrop / offH else Double.NaN
        val f = if (onH + offH > 0) onH / (onH + offH) else 0.0
        val mixed = if (!on.isNaN() && !off.isNaN()) f * on + (1 - f) * off else slope
        val rate = if (!mixed.isNaN()) mixed else if (!slope.isNaN()) slope else return null
        if (rate.isNaN()) return null
        val r = max(rate, 0.05)
        val left = (level / r * 60).roundToInt()
        return Drain(r, if (on.isNaN()) 0.0 else on, if (off.isNaN()) 0.0 else off, if (left in 1..99 * 60) left else null)
    }

    /** The longest stretch with the screen off and the phone unplugged, if it lasted at least [minHours]. */
    fun overnight(samples: List<Sample>, now: Long, minHours: Double = 3.0): Overnight? {
        var best: Overnight? = null
        var i = 0
        val s = samples.filter { now - it.t <= 36 * HOUR }
        while (i < s.size) {
            if (s[i].plug != PLUG_NONE || s[i].screen) { i++; continue }
            var j = i
            while (j + 1 < s.size && s[j + 1].plug == PLUG_NONE && !s[j + 1].screen) j++
            val hours = (s[j].t - s[i].t) / HOUR.toDouble()
            if (hours >= minHours && (best == null || hours > best.hours)) {
                var real = 0L; var deep = 0L
                for (k in i + 1..j) { val dr = s[k].real - s[k - 1].real; val du = s[k].up - s[k - 1].up; if (dr > 0 && du >= 0 && dr >= du) { real += dr; deep += dr - du } }
                best = Overnight(s[i].t, s[j].t, s[i].level, s[j].level, if (real > 0) deep.toDouble() / real else 0.0)
            }
            i = j + 1
        }
        return best
    }
}

// ------------------------------------------------------------------ apps
object AppMath {
    /** Android does not tell apps how much battery other apps used, so this is an ESTIMATE: the screen-on mAh is shared by time on screen, the rest goes to the system. */
    fun allocate(apps: List<AppUse>, onMah: Double, offMah: Double, top: Int = 7): List<AppShare> {
        val total = apps.sumOf { it.fgMs }
        val denom = onMah + offMah
        val out = ArrayList<AppShare>()
        if (total > 0) {
            val sorted = apps.sortedByDescending { it.fgMs }
            fun share(u: AppUse) = if (onMah > 0) onMah * u.fgMs / total else 0.0
            sorted.take(top).forEach { u ->
                val m = share(u)
                out += AppShare(u.pkg, u.label, m.roundToInt(), if (denom > 0) (m * 100 / denom).roundToInt() else (u.fgMs * 100.0 / total).roundToInt(), u.fgMs)
            }
            val rest = sorted.drop(top)
            if (rest.isNotEmpty()) {
                val m = rest.sumOf { share(it) }; val ms = rest.sumOf { it.fgMs }
                out += AppShare("other", "Other (${rest.size} apps)", m.roundToInt(), if (denom > 0) (m * 100 / denom).roundToInt() else (ms * 100.0 / total).roundToInt(), ms)
            }
        }
        if (offMah > 0) out += AppShare("system", "Android System and idle", offMah.roundToInt(), if (denom > 0) (offMah * 100 / denom).roundToInt() else 0)
        return out.sortedByDescending { if (denom > 0) it.mAh.toLong() else it.fgMs }
    }
}
