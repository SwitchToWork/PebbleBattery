package com.pebble.battery

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN = 60_000L
private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

/**
 * What the History tab shows, worked out from the recorded sessions: which ones to list, the days they fall on, totals, the per-day bars, whether a charge can be
 * called verified, charging habits and records. Pure logic, no Android: the tests run it on a plain JVM.
 */
object History {
    const val ALL = 0; const val CHARGES = 1; const val DISCHARGES = 2          // the kind filter
    const val WEEK = 0; const val MONTH = 1; const val EVERYTHING = 2           // the range filter

    /** Midnight (local time) of the day that [t] is in. */
    fun dayStart(t: Long): Long = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    /** Midnight a number of whole days after the day that [t] is in (negative goes back). Calendar days, so a day with a clock change is still one step. */
    fun addDays(t: Long, days: Int): Long = Calendar.getInstance().apply { timeInMillis = dayStart(t); add(Calendar.DAY_OF_YEAR, days) }.timeInMillis

    /** Where a range starts: 7 days or 30 days counting today, or the beginning of time. */
    fun from(range: Int, now: Long): Long = when (range) { WEEK -> addDays(now, -6); MONTH -> addDays(now, -29); else -> 0L }

    /**
     * What is happening now, as list entries. [live] is what the phone is doing at this moment (see LiveSession), [open] what the tracker still has running. In the five
     * minutes after a plug or unplug they differ: the old session is then shown as finished at the moment of the change, and the new one as running.
     */
    fun current(open: Session?, live: Session?): List<Session> = when {
        live == null -> listOfNotNull(open?.copy(open = false))
        open == null || open.kind == live.kind -> listOf(live)
        live.start > open.start -> listOf(open.copy(end = live.start, endLevel = live.startLevel, open = false), live)
        else -> listOf(live)
    }

    /** The sessions to list, newest first: the recorded ones plus the running ones, of the chosen kind, that were still going on at or after [from]. */
    fun select(sessions: List<Session>, running: List<Session>, filter: Int, from: Long): List<Session> {
        val all = sessions + running
        return all.filter { s -> (filter == ALL || (filter == CHARGES) == s.isCharge) && max(s.end, s.start) >= from }.sortedByDescending { it.start }
    }

    class DayGroup(val start: Long, val items: List<Session>)

    /** [list] (newest first) cut into days by the day each session started on. */
    fun byDay(list: List<Session>): List<DayGroup> {
        val out = ArrayList<DayGroup>(); var day = -1L; var cur = ArrayList<Session>()
        for (s in list) {
            val d = dayStart(s.start)
            if (d != day) { if (cur.isNotEmpty()) out.add(DayGroup(day, cur)); day = d; cur = ArrayList() }
            cur.add(s)
        }
        if (cur.isNotEmpty()) out.add(DayGroup(day, cur))
        return out
    }

    class Totals(val charges: Int, val discharges: Int, val usedPct: Int, val usedMah: Int, val chargedPct: Int, val chargedMah: Int, val onBatteryMs: Long, val pluggedMs: Long) {
        /** The charged percent as full batteries: 250% is 2.5 cycles' worth. */
        val cycles get() = chargedPct / 100.0
    }

    fun totals(list: List<Session>): Totals {
        var c = 0; var d = 0; var up = 0; var um = 0; var cp = 0; var cm = 0; var on = 0L; var pl = 0L
        for (s in list) {
            if (s.isCharge) { c++; cp += max(0, s.delta); cm += abs(s.mAh); pl += s.ms }
            else { d++; up += max(0, -s.delta); um += abs(s.mAh); on += s.ms }
        }
        return Totals(c, d, up, um, cp, cm, on, pl)
    }

    class DayBin(val start: Long, val usedPct: Double, val chargedPct: Double, val usedMah: Double, val chargedMah: Double)

    /**
     * One bin per calendar day from [from] to [to]. A session that runs over midnight is shared between the two days by time, so a night's drain is not
     * counted as one day's.
     */
    fun perDay(list: List<Session>, from: Long, to: Long): List<DayBin> {
        val first = dayStart(from); val days = ArrayList<Long>(); var d = first
        while (d <= to && days.size < 400) { days.add(d); d = addDays(d, 1) }
        val up = DoubleArray(days.size); val cp = DoubleArray(days.size); val um = DoubleArray(days.size); val cm = DoubleArray(days.size)
        for (s in list) {
            val end = max(s.end, s.start + 1)
            for (i in days.indices) {
                val a = days[i]; val b = if (i + 1 < days.size) days[i + 1] else addDays(a, 1)
                val overlap = min(end, b) - max(s.start, a)
                if (overlap <= 0) continue
                val f = overlap.toDouble() / (end - s.start)
                if (s.isCharge) { cp[i] += max(0, s.delta) * f; cm[i] += abs(s.mAh) * f }
                else { up[i] += max(0, -s.delta) * f; um[i] += abs(s.mAh) * f }
            }
        }
        return days.indices.map { DayBin(days[it], up[it], cp[it], um[it], cm[it]) }
    }

    /**
     * A charge is called verified when the phone's own charge counter measured it from plug-in to unplug and the figures agree with each other: at least 5 minutes and
     * 5 battery points, charge counted in mAh, and the mAh matches the points for a battery of [capMah] (a third either way, or 3% of the battery for a short one).
     * With the battery's size unknown, the size the session itself implies has to be a believable one. A charge that is still running is never verified.
     */
    fun verified(s: Session, capMah: Int): Boolean {
        if (!s.isCharge || s.open || s.ms < 5 * MIN || s.delta < 5 || s.mAh <= 0) return false
        if (capMah <= 0) return s.capEst in 1500..20_000
        val expected = s.delta / 100.0 * capMah
        return abs(s.mAh - expected) <= max(expected * 0.34, capMah * 0.03)
    }

    /** Percent per hour of a discharge, or null when it is too short to say (under 10 minutes or under 1 point). */
    fun pctPerHour(s: Session): Double? = if (s.isCharge || s.ms < 10 * MIN || s.delta >= 0) null else -s.delta / (s.ms / HOUR.toDouble())

    class Drain(val pctPerHour: Double, val hoursPerFull: Double, val sessions: Int)

    /** The average drain over the discharges in [list] that lasted 10 minutes or more, and what that makes a full battery last. Null with under half an hour of them. */
    fun drain(list: List<Session>): Drain? {
        val d = list.filter { !it.isCharge && it.ms >= 10 * MIN && it.delta < 0 }
        val ms = d.sumOf { it.ms }
        if (ms < 30 * MIN) return null
        val pct = d.sumOf { -it.delta }
        if (pct <= 0) return null
        val rate = pct / (ms / HOUR.toDouble())
        return Drain(rate, 100.0 / rate, d.size)
    }

    /** The average charging power over the charges in [list] that lasted 5 minutes or more, weighted by their length. Null when there is none. */
    fun chargeWatts(list: List<Session>): Double? {
        val c = list.filter { it.isCharge && it.ms >= 5 * MIN && it.avgW > 0 }
        val ms = c.sumOf { it.ms }
        return if (ms <= 0) null else c.sumOf { it.avgW * it.ms } / ms
    }

    class Habits(
        val charges: Int, val avgStartLevel: Int, val avgEndLevel: Int, val typicalHour: Int?, val toFullPct: Int, val lowStartPct: Int, val hoursAt100PerDay: Double, val tips: List<String>,
    )

    /**
     * How the phone is charged: where charges start and end, the hour they usually start, how many go to 100% or start low, and how long it sits at 100% on the charger.
     * Null with fewer than 3 charges. [samples] are the stored readings (they give the time at 100%).
     */
    fun habits(charges: List<Session>, samples: List<Sample>): Habits? {
        val c = charges.filter { it.isCharge && !it.open && it.ms >= 3 * MIN }
        if (c.size < 3) return null
        val start = c.map { it.startLevel }.average().roundToInt(); val end = c.map { it.endLevel }.average().roundToInt()
        val hours = IntArray(24); for (s in c) hours[Calendar.getInstance().apply { timeInMillis = s.start }.get(Calendar.HOUR_OF_DAY)]++
        // the busiest hour, counting the hours either side of it (a charge that starts at 23:50 and one at 00:10 are the same habit)
        var best = -1; var bestN = 0
        for (h in 0..23) {
            val n = hours[h] + hours[(h + 23) % 24] + hours[(h + 1) % 24]
            if (n > bestN || (n == bestN && best >= 0 && hours[h] > hours[best])) { bestN = n; best = h }     // a tie goes to the hour with most charges of its own
        }
        val typical = if (bestN * 100 >= c.size * 40) best else null
        val full = c.count { it.full || it.endLevel >= 95 } * 100 / c.size
        val low = c.count { it.startLevel <= 15 } * 100 / c.size
        var at100 = 0L
        for (i in 0 until samples.size - 1) { val a = samples[i]; if (a.plug != PLUG_NONE && a.level >= 100) at100 += min(samples[i + 1].t - a.t, 20 * MIN) }
        val span = if (samples.size >= 2) max(samples.last().t - samples.first().t, DAY) else DAY
        val perDay = at100 / HOUR.toDouble() / (span / DAY.toDouble())
        val tips = ArrayList<String>()
        if (full >= 70) tips.add("$full% of your charges go all the way to full. Unplugging at 80% to 90% is gentler on the battery.")
        if (low >= 30) tips.add("$low% of your charges start at 15% or less. Plugging in earlier keeps the battery out of the range that wears it fastest.")
        if (perDay >= 2.0) tips.add("The phone sits at 100% on the charger for about ${"%.1f".format(java.util.Locale.US, perDay)} hours a day. A charge limit, or a timer plug, cuts that.")
        if (tips.isEmpty()) tips.add("Your charging habits look gentle on the battery.")
        return Habits(c.size, start, end, typical, full, low, perDay, tips)
    }

    class Records(val longestOnBattery: Session?, val biggestDrain: Session?, val fastestCharge: Session?, val longestCharge: Session?, val hottest: Session?)

    fun records(list: List<Session>): Records {
        val done = list.filter { !it.open }
        val dis = done.filter { !it.isCharge && it.ms >= 10 * MIN }; val chg = done.filter { it.isCharge && it.ms >= 5 * MIN }
        return Records(
            dis.maxByOrNull { it.ms }, dis.filter { it.delta < 0 }.maxByOrNull { -it.delta },
            chg.filter { it.avgW > 0 }.maxByOrNull { it.avgW }, chg.maxByOrNull { it.ms }, done.filter { it.maxT10 > 0 }.maxByOrNull { it.maxT10 },
        )
    }
}
