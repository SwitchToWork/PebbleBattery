package com.pebble.battery

import kotlin.math.abs

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private const val T0 = 1_700_000_000_000L
private fun smp(t: Long, mA: Int) = Sample(t, 80, mA, 4000, 300, PLUG_NONE, 0, false, t, t, STATUS_DISCHARGING)

fun main() {
    // ---------------------------------------------------------------- the log
    run {
        val log = CurrentLog()
        val done = ArrayList<Pair<Long, Float>>()
        for (i in 0 until 30) log.add(T0 + i * 1000L, if (i % 2 == 0) -400f else -600f)?.let { done.add(it) }
        check("one point per five seconds", done.size == 5, "${done.size}")
        check("a point is the mean of its slice", done.all { abs(it.second + 500f) < 101f }, done.toString())
        check("points are in time order", done.zipWithNext().all { it.first.first < it.second.first })
        val snap = log.snapshot()
        check("the snapshot ends with the latest reading's slice", snap.size == 6 && snap.last().first == T0 + 29_000L, "${snap.size}")
        check("empty log has an empty snapshot", CurrentLog().snapshot().isEmpty())
    }
    run {
        val log = CurrentLog()
        check("a junk reading is ignored", log.add(T0, 900_000f) == null && log.snapshot().isEmpty())
        check("NaN is ignored", log.add(T0, Float.NaN) == null && log.snapshot().isEmpty())
        // the clock going back does not make a loop
        for (i in 0 until 12) log.add(T0 + 100_000L + i * 1000L, -300f)
        log.add(T0 + 10_000L, -300f); log.add(T0 + 16_000L, -300f)
        val s = log.snapshot()
        check("the clock going back leaves the points in order", s.zipWithNext().all { it.first.first < it.second.first }, s.toString())
    }
    run {
        val log = CurrentLog(5_000L, 60_000L)
        for (i in 0 until 300) log.add(T0 + i * 1000L, -300f)
        val s = log.snapshot()
        check("only the keep time is kept", s.first().first >= s.last().first - 66_000L && s.size in 10..15, "${s.size}")
    }
    run {
        val a = CurrentLog(); for (i in 0 until 100) a.add(T0 + i * 1000L, -100f - i)
        val saved = a.snapshot()
        val lines = saved.map { CurrentLog.encode(it) }
        val back = lines.mapNotNull { CurrentLog.decode(it) }
        check("every line reads back", back.size == saved.size)
        check("values survive the file", back.zip(saved).all { (x, y) -> x.first == y.first && abs(x.second - y.second) <= 0.5f })
        check("bad lines are skipped", CurrentLog.decode("") == null && CurrentLog.decode("abc") == null && CurrentLog.decode("5,x") == null && CurrentLog.decode(",5") == null && CurrentLog.decode("0,5") == null && CurrentLog.decode("5,99999") == null)
        val b = CurrentLog(); b.load(back.reversed() + back)
        check("load sorts and drops repeats", b.snapshot().size == back.size && b.snapshot().zipWithNext().all { it.first.first < it.second.first })
        b.add(T0 + 200_000L, -250f)
        check("it carries on after a load", b.snapshot().last().first == T0 + 200_000L)
        val c = CurrentLog(5_000L, 30_000L); c.load(back)
        check("load keeps only the keep time", c.snapshot().first().first >= back.last().first - 30_000L)
    }

    // ---------------------------------------------------------------- merge
    run {
        val log = (60..100).map { (T0 + it * 5_000L) to -300f }
        val samples = (0..120).map { smp(T0 + it * 5_000L, -500) }
        val m = CurrentSeries.merge(log, samples, T0)
        check("stored readings fill the time before the log starts", m.first().first == T0 && m.count { it.second == -500f } == 60, "${m.count { it.second == -500f }}")
        check("then the log takes over", m.last().second == -300f && m.zipWithNext().all { it.first.first < it.second.first })
        check("from cuts the start", CurrentSeries.merge(log, samples, T0 + 400_000L).first().first >= T0 + 400_000L)
        check("no log, only readings", CurrentSeries.merge(emptyList(), samples, T0).size == 121)
        check("nothing at all", CurrentSeries.merge(emptyList(), emptyList(), T0).isEmpty())
        check("a junk stored reading is left out", CurrentSeries.merge(emptyList(), listOf(smp(T0, 50_000), smp(T0 + 1000, -100)), T0).size == 1)
    }

    // ---------------------------------------------------------------- axis
    run {
        val (lo, hi) = CurrentSeries.axis(-1067f, -95f)
        check("a discharge chart goes down from zero, not up to +1000", hi == 0f && lo <= -1067f && lo >= -1500f, "$lo $hi")
        val (cl, ch) = CurrentSeries.axis(100f, 1800f)
        check("a charge chart goes up from zero", cl == 0f && ch >= 1800f && ch <= 2400f, "$cl $ch")
        for ((a, b) in listOf(-1067f to -95f, 100f to 1800f, -30f to -5f, -5000f to -200f, 0f to 0f, -3f to 4f, 2500f to 9000f, -20_000f to -10f)) {
            val (y0, y1) = CurrentSeries.axis(a, b)
            check("axis $a..$b contains the data and zero", y0 <= minOf(a, 0f) && y1 >= maxOf(b, 0f) && y1 > y0, "$y0 $y1")
            val mid = (y0 + y1) / 2f
            check("axis $a..$b has a round middle label", abs(mid / 5f - Math.round(mid / 5f)) < 0.001f, "$y0 $y1 mid $mid")
        }
        val (s0, s1) = CurrentSeries.axis(-30f, -5f)
        check("a tiny current gets a tiny scale", s1 == 0f && s0 >= -100f, "$s0 $s1")
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
