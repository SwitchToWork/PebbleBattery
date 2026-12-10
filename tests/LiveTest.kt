package com.pebble.battery

import kotlin.math.abs

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private const val MIN = 60_000L
private const val T0 = 1_700_000_000_000L

private fun dis(m: Int, level: Int, screen: Boolean = false) = Sample(T0 + m * MIN, level, -300, 3900, 300, PLUG_NONE, level * 50_000L, screen, T0 + m * MIN, T0 + m * MIN, STATUS_DISCHARGING)
private fun chg(m: Int, level: Int) = Sample(T0 + m * MIN, level, 1800, 4100, 320, PLUG_AC, level * 50_000L, false, T0 + m * MIN, T0 + m * MIN, STATUS_CHARGING)
private fun idle(m: Int, level: Int) = Sample(T0 + m * MIN, level, 0, 4300, 320, PLUG_AC, level * 50_000L, false, T0 + m * MIN, T0 + m * MIN, STATUS_NOT_CHARGING)

/** Feeds [list] to a tracker the way the app does, then asks what the phone is doing at the last reading. */
private fun live(list: List<Sample>): Triple<Session?, Session?, SessionTracker> {
    val t = SessionTracker(); for (x in list) t.feed(x)
    val now = list.last().t
    return Triple(t.running(now), LiveSession.of(t, list, list.last(), now), t)
}

fun main() {
    val walk = (0..40).map { dis(it, 80 - it / 5, screen = it % 10 < 3) }                 // 40 minutes on battery, 80% to 72%

    // ---------------------------------------------------------------- plugged in two minutes ago: the tracker still says "discharge", the live session must not
    run {
        val l = walk + listOf(chg(41, 72), chg(42, 72))
        val (run, now, _) = live(l)
        check("plugged in 1 min ago: the tracker is still waiting to believe it", run != null && !run.isCharge)
        check("plugged in 1 min ago: the live session is the charge", now != null && now.isCharge && now.open, "$now")
        check("the live charge starts at the plug-in, not at the old discharge", now != null && now.start == T0 + 41 * MIN && now.startLevel == 72, "${now?.start} ${now?.startLevel}")
        val split = UsageMath.split(l, now!!.start, l.last().t)
        check("the time 'since' is one minute, not forty", split.onMs + split.offMs == MIN, "${split.onMs} ${split.offMs}")
    }
    // ---------------------------------------------------------------- unplugged two minutes ago while a charge was running
    run {
        val charge = (0..20).map { chg(it, 30 + it) }
        val l = charge + listOf(dis(21, 50), dis(22, 50, screen = true))
        val (run, now, _) = live(l)
        check("unplugged 1 min ago: the tracker still has the charge", run != null && run.isCharge)
        check("unplugged 1 min ago: the live session is a discharge from the unplug", now != null && !now.isCharge && now.start == T0 + 21 * MIN && now.startLevel == 50, "$now")
        val w1 = RateCalc.window(l, now!!.start, l.last().t)
        check("the window behind the notification only has the minutes since the unplug", w1.spanMs == MIN, "${w1.spanMs}")
    }
    // ---------------------------------------------------------------- five minutes later the tracker agrees
    run {
        val l = walk + (41..48).map { chg(it, 72 + (it - 41) / 2) }
        val (run, now, _) = live(l)
        check("after the hold time the tracker has switched", run != null && run.isCharge)
        check("and the live session is exactly that one", now == run, "$run vs $now")
    }
    // ---------------------------------------------------------------- a flicker: out and back within a minute
    run {
        val l = walk + (41..50).map { chg(it, 72) } + listOf(dis(51, 72)) + (52..53).map { chg(it, 72) }
        val (run, now, _) = live(l)
        check("after a one-minute unplug the running charge is back", run != null && run.isCharge && now == run, "$run vs $now")
        check("it is still the charge that began at minute 41", now != null && now.start == T0 + 41 * MIN, "${now?.start}")
    }
    // ---------------------------------------------------------------- plugged in but not charging, and no reading yet
    run {
        val l = walk + listOf(idle(41, 72), idle(42, 72))
        val (_, now, _) = live(l)
        check("plugged in but not charging: nothing is running", now == null, "$now")
        val t = SessionTracker()
        check("no reading yet: nothing", LiveSession.of(t, emptyList(), null, T0) == null)
    }
    // ---------------------------------------------------------------- the reading the screen shows is newer than anything the tracker was fed (1 Hz readings are not stored)
    run {
        val fed = walk
        val t = SessionTracker(); for (x in fed) t.feed(x)
        val shown = fed + chg(41, 72)
        val now = LiveSession.of(t, shown, shown.last(), shown.last().t + 1000)
        check("a plug-in the tracker has not seen yet already resets the live session", now != null && now.isCharge && now.start == T0 + 41 * MIN, "$now")
    }
    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
