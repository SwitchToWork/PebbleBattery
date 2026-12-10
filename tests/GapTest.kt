package com.pebble.battery

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private const val MIN = 60_000L
private const val HOUR = 3_600_000L
private const val T0 = 1_700_000_000_000L

private fun dis(m: Long, level: Int, screen: Boolean = false, uah: Long = 0L, up: Long = m * MIN, real: Long = m * MIN) =
    Sample(T0 + m * MIN, level, -300, 3900, 300, PLUG_NONE, uah, screen, T0 + up, T0 + real, STATUS_DISCHARGING)
private fun chg(m: Long, level: Int) = Sample(T0 + m * MIN, level, 1800, 4100, 320, PLUG_AC, 0, false, T0 + m * MIN, T0 + m * MIN, STATUS_CHARGING)

fun main() {
    // ---------------------------------------------------------------- an overnight silence
    run {
        val tr = SessionTracker()
        for (i in 0..30) tr.feed(dis(i.toLong(), 95 - i / 10, screen = i < 10, uah = 4_000_000L - i * 5_000L))
        val before = tr.running(T0 + 30 * MIN)!!
        // the monitor is dead from minute 30 to minute 400 (6 h 10 m); the phone sleeps almost all of it (uptime hardly moves, real time does)
        val wake = dis(400, 88, screen = true, uah = 3_700_000L, up = 42 * MIN, real = 400 * MIN)
        check("a silence does not end a discharge", tr.feed(wake) == null)
        val now = tr.running(T0 + 400 * MIN)!!
        check("the session still starts where it did", now.start == before.start && now.startLevel == 95, "${now.start} ${now.startLevel}")
        check("and goes on to the new level", now.endLevel == 88 && now.delta == -7)
        check("the charge counter covers the whole silence", now.mAh == 300, "${now.mAh}")
        check("the silence is not counted as screen on (the last reading before it had the screen off)", now.onMs == before.onMs, "${now.onMs} vs ${before.onMs}")
        check("it is counted as deep sleep by the phone's own clocks", now.deepMs - before.deepMs >= 330 * MIN, "${now.deepMs - before.deepMs}")
    }
    run {
        val tr = SessionTracker()
        for (i in 0..9) tr.feed(dis(i.toLong(), 90, screen = true))
        tr.feed(dis(300, 85, screen = false))
        val r = tr.running(T0 + 300 * MIN)!!
        check("a silence after a screen-on reading assumes only two minutes of screen", r.onMs <= 9 * MIN + ScreenGap.ASSUMED, "${r.onMs}")
    }
    // ---------------------------------------------------------------- when a silence does end the session
    run {
        val tr = SessionTracker(); for (i in 0..9) tr.feed(dis(i.toLong(), 90))
        check("level higher afterwards: it was charged meanwhile", tr.feed(dis(300, 99)) != null && tr.running(T0 + 300 * MIN)!!.startLevel == 99)
    }
    run {
        val tr = SessionTracker(); for (i in 0..9) tr.feed(dis(i.toLong(), 90, uah = 3_500_000L))
        check("charge counter higher afterwards: it was charged meanwhile", tr.feed(dis(300, 90, uah = 3_700_000L)) != null)
    }
    run {
        val tr = SessionTracker(); for (i in 0..9) tr.feed(dis(i.toLong(), 90))
        check("plugged in afterwards: a new session", tr.feed(chg(300, 91)) != null && tr.running(T0 + 300 * MIN)!!.isCharge)
    }
    run {
        val tr = SessionTracker(); for (i in 0..9) tr.feed(dis(i.toLong(), 90))
        check("four days of silence is not bridged", tr.feed(dis(4 * 24 * 60L, 60)) != null)
    }
    run {
        val tr = SessionTracker(); for (i in 0..30) tr.feed(chg(i.toLong(), 20 + i))
        check("a charge is never carried over a silence", tr.feed(chg(300, 80)) != null)
    }
    run {
        val tr = SessionTracker(); for (i in 0..9) tr.feed(dis(i.toLong(), 90, uah = 3_900_000L - i * 3000L))
        tr.feed(dis(300, 86, uah = 3_700_000L))
        val back = SessionTracker.restore(tr.encode())
        check("a bridged session survives being saved and restored", back.running(T0 + 300 * MIN)?.startLevel == 90 && back.running(T0 + 300 * MIN)?.endLevel == 86)
    }
    // ---------------------------------------------------------------- the screen share in a silence
    run {
        check("a normal stretch with the screen on counts in full", ScreenGap.onShare(true, 4 * MIN) == 4 * MIN && ScreenGap.onShare(true, 7 * MIN) == 7 * MIN)
        check("a long one counts two minutes", ScreenGap.onShare(true, 3 * HOUR) == ScreenGap.ASSUMED)
        check("screen off or nothing: none", ScreenGap.onShare(false, 3 * HOUR) == 0L && ScreenGap.onShare(true, 0) == 0L && ScreenGap.onShare(true, -5) == 0L)
        val sp = UsageMath.split(listOf(dis(0, 80, screen = true), dis(180, 76, screen = false, up = 20 * MIN, real = 180 * MIN)), T0, T0 + 180 * MIN)
        check("split follows the same rule", sp.onMs == ScreenGap.ASSUMED && sp.offMs == 180 * MIN - ScreenGap.ASSUMED, "${sp.onMs} ${sp.offMs}")
    }

    // ---------------------------------------------------------------- coverage
    run {
        // watched 0-120 min, silent 120-480, watched 480-600
        val list = (0..120 step 5).map { dis(it.toLong(), 90) } + (480..600 step 5).map { dis(it.toLong(), 80) }
        val r = Coverage.of(list, T0, T0 + 600 * MIN)
        check("one gap found", r.gaps.size == 1 && r.gaps[0].start == T0 + 120 * MIN && r.gaps[0].end == T0 + 480 * MIN, "${r.gaps.size}")
        check("the watched share", r.watchedMs == 240 * MIN && r.pct == 40, "${r.watchedMs} ${r.pct}")
        check("gap time", r.gapMs == 360 * MIN)
        check("no gaps in steady readings", Coverage.of((0..120 step 5).map { dis(it.toLong(), 90) }, T0, T0 + 120 * MIN).gaps.isEmpty())
        check("a short pause is not a gap", Coverage.of(listOf(dis(0, 90), dis(9, 90), dis(18, 90)), T0, T0 + 18 * MIN).gaps.isEmpty())
        val tail = Coverage.of(listOf(dis(0, 90), dis(5, 90)), T0, T0 + 120 * MIN)
        check("a monitor that is dead right now shows up", tail.gaps.size == 1 && tail.gaps[0].start == T0 + 5 * MIN && tail.gaps[0].end == T0 + 120 * MIN)
        val young = Coverage.of((600..660 step 5).map { dis(it.toLong(), 90) }, T0, T0 + 660 * MIN)
        check("time before the first reading is not a gap (not installed yet)", young.gaps.isEmpty() && young.from == T0 + 600 * MIN && young.pct == 100, "${young.gaps.size} ${young.from - T0}")
        val older = Coverage.of(listOf(dis(-500, 90)), T0, T0 + 100 * MIN)
        check("no readings at all in the window, but earlier ones: all silent", older.gaps.size == 1 && older.pct == 0)
        check("nothing recorded ever: nothing to report", Coverage.of(emptyList(), T0, T0 + 100 * MIN).gaps.isEmpty())
        val many = (0 until 10).flatMap { k -> listOf(dis(k * 100L, 90), dis(k * 100L + 1, 90)) }
        val big = Coverage.biggest(Coverage.of(many, T0, T0 + 1000 * MIN), 3)
        check("the biggest few, in time order", big.size == 3 && big.zipWithNext().all { it.first.start < it.second.start })
    }

    // ---------------------------------------------------------------- the advice
    run {
        check("Xiaomi is found", KeepAlive.isMiui("Xiaomi") && KeepAlive.isMiui("Redmi") && KeepAlive.isMiui("POCO") && !KeepAlive.isMiui("samsung"))
        val g = KeepAlive.guide("Xiaomi", "Pebble Battery")
        check("Xiaomi steps name Autostart and the lock", g.steps.any { it.contains("Autostart") } && g.steps.any { it.contains("lock") })
        check("every maker gets some steps", listOf("samsung", "OnePlus", "vivo", "HUAWEI", "Google", "").all { KeepAlive.guide(it, "App").steps.isNotEmpty() })
        val r = Coverage.of((0..120 step 5).map { dis(it.toLong(), 90) } + (480..600 step 5).map { dis(it.toLong(), 80) }, T0, T0 + 600 * MIN)
        check("the Home line says how long", KeepAlive.summary(r).contains("6h") && KeepAlive.summary(Coverage.of(emptyList(), T0, T0 + 1)) == "")
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
