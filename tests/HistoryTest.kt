package com.pebble.battery

import java.util.TimeZone
import kotlin.math.abs

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private const val MIN = 60_000L
private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

/** Day 0 is a Monday in UTC (the tests run in UTC so the day edges are the same on every machine). */
private val D0 = 1_700_000_000_000L - 1_700_000_000_000L % DAY

private fun dis(start: Long, mins: Int, from: Int, to: Int, mah: Int = 0, open: Boolean = false) =
    Session(KIND_DISCHARGE, start, start + mins * MIN, from, to, mah, 300, 1.0, 330, 300, PLUG_NONE, mins * MIN, mins * MIN / 4, mins * MIN / 2, 0, 4000, false, open)
private fun chg(start: Long, mins: Int, from: Int, to: Int, mah: Int, w: Double = 15.0, full: Boolean = to >= 100, open: Boolean = false) =
    Session(KIND_CHARGE, start, start + mins * MIN, from, to, mah, 2000, w, 380, 340, PLUG_AC, mins * MIN, 0, 0, 80, 4000, full, open)
private fun smp(t: Long, level: Int, plug: Int) = Sample(t, level, 0, 4300, 300, plug, 0, false, t, t, STATUS_FULL)

fun main() {
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    // ---------------------------------------------------------------- days
    run {
        val t = D0 + 5 * HOUR + 7 * MIN
        check("dayStart is midnight", History.dayStart(t) == D0, "${History.dayStart(t)} vs $D0")
        check("dayStart of midnight itself", History.dayStart(D0) == D0)
        check("addDays forward", History.addDays(t, 3) == D0 + 3 * DAY)
        check("addDays back", History.addDays(t, -2) == D0 - 2 * DAY)
        check("7 days counts today", History.from(History.WEEK, t) == D0 - 6 * DAY)
        check("30 days counts today", History.from(History.MONTH, t) == D0 - 29 * DAY)
        check("everything starts at zero", History.from(History.EVERYTHING, t) == 0L)
    }

    // ---------------------------------------------------------------- select
    val a = dis(D0 + 8 * HOUR, 120, 80, 50, 1200)                // day 0 morning
    val b = chg(D0 + 20 * HOUR, 60, 50, 90, 1600)                // day 0 evening
    val c = dis(D0 + DAY + 7 * HOUR, 90, 90, 70, 800)            // day 1
    val d = chg(D0 + 3 * DAY + 23 * HOUR, 90, 20, 100, 3200)     // day 3, 23:00 to 00:30
    val run = dis(D0 + 4 * DAY + HOUR, 30, 100, 95, 0, open = true)
    val all = listOf(a, b, c, d)
    run {
        val s = History.select(all, listOf(run), History.ALL, 0)
        check("all of them, newest first", s.size == 5 && s[0] === run && s[1] === d && s[4] === a, s.map { it.start - D0 }.toString())
        val ch = History.select(all, listOf(run), History.CHARGES, 0)
        check("charges only", ch.size == 2 && ch.all { it.isCharge })
        val di = History.select(all, listOf(run), History.DISCHARGES, 0)
        check("discharges only, running one included", di.size == 3 && di.all { !it.isCharge } && di[0] === run)
        val none = History.select(all, emptyList(), History.ALL, 0)
        check("no running session", none.size == 4 && none.none { it.open })
        val recent = History.select(all, emptyList(), History.ALL, D0 + 2 * DAY)
        check("range cuts off older ones", recent.size == 1 && recent[0] === d)
        // a session that began before the range but was still going at its start is shown
        val edge = History.select(all, emptyList(), History.ALL, b.start + 30 * MIN)
        check("a session still running at the range start is kept", edge.any { it === b })
        check("empty input", History.select(emptyList(), emptyList(), History.ALL, 0).isEmpty())
    }

    // ---------------------------------------------------------------- byDay
    run {
        val g = History.byDay(History.select(all, listOf(run), History.ALL, 0))
        check("four days with sessions", g.size == 4, "${g.size}")
        check("newest day first", g[0].start == D0 + 4 * DAY && g[3].start == D0)
        check("two sessions on day 0", g[3].items.size == 2 && g[3].items[0] === b && g[3].items[1] === a)
        check("a night charge belongs to the day it started", g[1].start == D0 + 3 * DAY && g[1].items[0] === d)
        check("no sessions, no groups", History.byDay(emptyList()).isEmpty())
    }

    // ---------------------------------------------------------------- totals
    run {
        val t = History.totals(all)
        check("charge count", t.charges == 2 && t.discharges == 2, "${t.charges} ${t.discharges}")
        check("used percent", t.usedPct == 30 + 20, "${t.usedPct}")
        check("charged percent", t.chargedPct == 40 + 80, "${t.chargedPct}")
        check("used mAh", t.usedMah == 2000 && t.chargedMah == 4800, "${t.usedMah} ${t.chargedMah}")
        check("time on battery and plugged", t.onBatteryMs == 210 * MIN && t.pluggedMs == 150 * MIN, "${t.onBatteryMs} ${t.pluggedMs}")
        check("cycles", abs(t.cycles - 1.2) < 1e-9)
        val z = History.totals(emptyList())
        check("empty totals are zero", z.charges == 0 && z.usedPct == 0 && z.chargedMah == 0 && z.onBatteryMs == 0L)
        // a discharge that went up (a reading glitch) and a charge that went down must not subtract
        val odd = History.totals(listOf(dis(D0, 30, 50, 55, 100), chg(D0 + HOUR, 30, 60, 58, 100)))
        check("wrong-way sessions do not subtract", odd.usedPct == 0 && odd.chargedPct == 0)
    }

    // ---------------------------------------------------------------- perDay
    run {
        val bins = History.perDay(all, D0, D0 + 4 * DAY + HOUR)
        check("five bins for five days", bins.size == 5, "${bins.size}")
        check("day 0 used 30 charged 40", abs(bins[0].usedPct - 30.0) < 1e-6 && abs(bins[0].chargedPct - 40.0) < 1e-6, "${bins[0].usedPct} ${bins[0].chargedPct}")
        check("day 1 used 20", abs(bins[1].usedPct - 20.0) < 1e-6 && bins[1].chargedPct == 0.0)
        check("empty day", bins[2].usedPct == 0.0 && bins[2].chargedPct == 0.0)
        // d starts 23:00 on day 3 and runs 90 min: 60 min of it on day 3, 30 on day 4
        check("a charge over midnight is shared by time", abs(bins[3].chargedPct - 80.0 * 60 / 90) < 1e-6 && abs(bins[4].chargedPct - 80.0 * 30 / 90) < 1e-6, "${bins[3].chargedPct} ${bins[4].chargedPct}")
        check("mAh is shared the same way", abs(bins[3].chargedMah + bins[4].chargedMah - 3200.0) < 1e-6)
        check("bins are consecutive days", (1 until bins.size).all { bins[it].start - bins[it - 1].start == DAY })
        val night = dis(D0 + 23 * HOUR, 120, 60, 54, 300)
        val nb = History.perDay(listOf(night), D0, D0 + DAY)
        check("a night's drain is half and half", abs(nb[0].usedPct - 3.0) < 1e-6 && abs(nb[1].usedPct - 3.0) < 1e-6, "${nb[0].usedPct} ${nb[1].usedPct}")
        check("nothing recorded", History.perDay(emptyList(), D0, D0 + 2 * DAY).all { it.usedPct == 0.0 && it.chargedPct == 0.0 })
    }

    // ---------------------------------------------------------------- verified
    run {
        val good = chg(D0, 48, 30, 57, 1100)                           // 27 points of a 4000 mAh battery = 1080 mAh
        check("a clean charge is verified", History.verified(good, 4000))
        check("not verified while it is running", !History.verified(chg(D0, 48, 30, 57, 1100, open = true), 4000))
        check("a discharge is never verified", !History.verified(dis(D0, 60, 80, 70, 400), 4000))
        check("too short", !History.verified(chg(D0, 4, 30, 40, 400), 4000))
        check("too few points", !History.verified(chg(D0, 30, 50, 53, 120), 4000))
        check("no counter reading, no verification", !History.verified(chg(D0, 48, 30, 57, 0), 4000))
        check("mAh far from what the points say", !History.verified(chg(D0, 48, 30, 57, 2600), 4000))
        check("mAh far below what the points say", !History.verified(chg(D0, 48, 30, 57, 300), 4000))
        check("edge: a third over passes", History.verified(chg(D0, 60, 20, 70, 2600), 4000))
        check("capacity unknown: believable implied size passes", History.verified(chg(D0, 48, 30, 57, 1100).copy(capEst = 4100), 0))
        check("capacity unknown: absurd implied size fails", !History.verified(chg(D0, 48, 30, 57, 1100).copy(capEst = 90_000), 0))
    }

    // ---------------------------------------------------------------- pctPerHour
    run {
        check("a long drain gives a rate", abs(History.pctPerHour(dis(D0, 120, 80, 50))!! - 15.0) < 1e-6)
        check("a short one does not", History.pctPerHour(dis(D0, 5, 80, 78)) == null)
        check("a charge does not", History.pctPerHour(chg(D0, 60, 20, 60, 1500)) == null)
        check("a drain that did not drop does not", History.pctPerHour(dis(D0, 60, 50, 50)) == null)
    }

    // ---------------------------------------------------------------- habits
    run {
        check("fewer than 3 charges gives nothing", History.habits(listOf(b, d), emptyList()) == null)
        check("running charge does not count", History.habits(listOf(b, d, chg(D0 + 5 * DAY, 30, 40, 60, 800, open = true)), emptyList()) == null)

        // five night charges 22:00, from low to full
        val nights = (0 until 5).map { chg(D0 + it * DAY + 22 * HOUR, 120, 10 + it, 100, 3300) }
        val h = History.habits(nights, emptyList())!!
        check("count", h.charges == 5)
        check("average start level", h.avgStartLevel == 12 && h.avgEndLevel == 100, "${h.avgStartLevel} ${h.avgEndLevel}")
        check("typical hour found", h.typicalHour == 22, "${h.typicalHour}")
        check("all go to full", h.toFullPct == 100)
        check("all start low", h.lowStartPct == 100)
        check("tips: full and low", h.tips.size >= 2 && h.tips.any { it.contains("all the way to full") } && h.tips.any { it.contains("15% or less") }, h.tips.toString())

        // time at 100% on the charger: readings every 10 minutes for 6 hours, over a 2-day span
        val samples = (0..36).map { smp(D0 + it * 10 * MIN, 100, PLUG_AC) } + listOf(smp(D0 + 2 * DAY, 60, PLUG_NONE))
        val h2 = History.habits(nights, samples)!!
        check("hours at 100% per day over the span", abs(h2.hoursAt100PerDay - 3.0) < 0.2, "${h2.hoursAt100PerDay}")   // 6 h over 2 days, plus a gap capped at 20 min
        check("long hours at 100% gives a tip", h2.tips.none { it.contains("at 100% on the charger") } || h2.hoursAt100PerDay >= 2.0)
        check("a gap in readings is not counted as full", abs(History.habits(nights, listOf(smp(D0, 100, PLUG_AC), smp(D0 + 10 * HOUR, 100, PLUG_AC)))!!.hoursAt100PerDay - 20.0 / 60) < 1e-6)

        // gentle habits
        val gentle = (0 until 4).map { chg(D0 + it * DAY + 18 * HOUR, 60, 40, 85, 1800, full = false) }
        val g = History.habits(gentle, emptyList())!!
        check("gentle: no warnings", g.toFullPct == 0 && g.lowStartPct == 0 && g.tips.size == 1 && g.tips[0].contains("gentle"), g.tips.toString())

        // charges all over the clock: no typical hour
        val spread = listOf(0, 6, 12, 18).map { chg(D0 + it * HOUR, 40, 40, 60, 800) }
        check("no habit hour when charges are spread out", History.habits(spread, emptyList())!!.typicalHour == null)
        // 23:50 and 00:10 count as one habit
        val wrap = listOf(chg(D0 + 23 * HOUR + 50 * MIN, 30, 40, 60, 800), chg(D0 + DAY + 10 * MIN, 30, 40, 60, 800), chg(D0 + 2 * DAY + 23 * HOUR + 40 * MIN, 30, 40, 60, 800))
        check("charges either side of midnight are one habit", History.habits(wrap, emptyList())!!.typicalHour != null)
    }

    // ---------------------------------------------------------------- records
    run {
        val r = History.records(all + run)
        check("longest on battery ignores the running one", r.longestOnBattery === a, "${r.longestOnBattery?.start}")
        check("biggest drain", r.biggestDrain === a)
        check("fastest charge by watts", r.fastestCharge === b && true, "${r.fastestCharge?.avgW}")
        check("longest charge", r.longestCharge === d)
        check("hottest", r.hottest != null)
        val r2 = History.records(listOf(chg(D0, 40, 20, 60, 1500, w = 9.0), chg(D0 + DAY, 40, 20, 60, 1500, w = 21.0)))
        check("fastest picks the highest average power", r2.fastestCharge!!.avgW == 21.0)
        val e = History.records(emptyList())
        check("empty records", e.longestOnBattery == null && e.fastestCharge == null && e.hottest == null)
        val shortOnly = History.records(listOf(dis(D0, 5, 80, 79), chg(D0 + HOUR, 2, 50, 51, 30)))
        check("too-short sessions do not set records", shortOnly.longestOnBattery == null && shortOnly.fastestCharge == null)
    }

    // ---------------------------------------------------------------- current
    run {
        val oldDis = dis(D0, 120, 80, 50, 0, open = true)
        val newChg = chg(D0 + 118 * MIN, 2, 51, 52, 0, open = true)
        val two = History.current(oldDis, newChg)
        check("plug-in not yet believed: old one is shown finished, new one running", two.size == 2 && !two[0].open && two[1].open && two[0].end == newChg.start && two[0].endLevel == 51, two.toString())
        check("same kind: just the live one", History.current(oldDis, dis(D0, 121, 80, 49, 0, open = true)).size == 1)
        check("nothing open: just the live one", History.current(null, newChg) == listOf(newChg))
        val idle = History.current(oldDis, null)
        check("plugged and not charging: the old one shown as finished", idle.size == 1 && !idle[0].open)
        check("nothing at all", History.current(null, null).isEmpty())
        check("live that starts before the old one is not clipped negative", History.current(oldDis, chg(D0 - HOUR, 30, 40, 50, 0, open = true)).size == 1)
    }

    // ---------------------------------------------------------------- drain and charge speed
    run {
        val d = History.drain(listOf(dis(D0, 120, 80, 50), dis(D0 + DAY, 60, 90, 80), chg(D0 + 2 * DAY, 60, 20, 80, 2000)))!!
        check("average drain is points over hours", abs(d.pctPerHour - 40.0 / 3) < 1e-9, "${d.pctPerHour}")
        check("a full battery lasts 100 over that rate", abs(d.hoursPerFull - 7.5) < 1e-9, "${d.hoursPerFull}")
        check("counts the discharges", d.sessions == 2)
        check("too little data", History.drain(listOf(dis(D0, 20, 80, 70))) == null)
        check("short ones are left out", History.drain(listOf(dis(D0, 5, 80, 70), dis(D0 + HOUR, 5, 70, 60))) == null)
        check("no discharges", History.drain(listOf(chg(D0, 60, 20, 80, 2000))) == null)
        val w = History.chargeWatts(listOf(chg(D0, 60, 20, 80, 2000, w = 10.0), chg(D0 + DAY, 180, 20, 100, 3000, w = 20.0)))!!
        check("charge power is weighted by time", abs(w - 17.5) < 1e-9, "$w")
        check("no charges, no power", History.chargeWatts(listOf(dis(D0, 60, 80, 70))) == null)
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
