package com.pebble.battery

// Not a test: times the per-second "derived figures" step the Hub runs while the screen is on, on the JVM. Run with tests/bench.sh.
fun synth(days: Int, intervalMs: Long, end: Long): ArrayList<Sample> {
    val out = ArrayList<Sample>(); var t = end - days * 86_400_000L; var up = 1_000_000L; var uah = 4_000_000L; var lvl = 100
    var k = 0
    while (t < end) {
        val hour = (t / 3_600_000L % 24).toInt(); val screen = hour in 8..22 && (k / 40) % 2 == 0
        val mA = if (screen) -400 else -45
        uah += mA * intervalMs / 3600L; if (uah < 400_000L) uah = 4_000_000L
        lvl = (uah / 40_000L).toInt().coerceIn(1, 100)
        out.add(Sample(t, lvl, mA, 3900, 320, PLUG_NONE, uah, screen, up, t, STATUS_DISCHARGING)); t += intervalMs; up += intervalMs / (if (screen) 1 else 3); k++
    }
    return out
}

fun main() {
    val now = System.currentTimeMillis()
    for ((days, ivl) in listOf(1 to 60_000L, 1 to 10_000L, 3 to 10_000L)) {
        val all = synth(days, ivl, now)
        fun step(): Int {
            val w = ArrayList(all.subList(0, all.size)).let { it + all.last().copy(t = now) }
            val a = UsageMath.split(w, now - 86_400_000L, now); val b = UsageMath.split(w, now - 86_400_000L, now); val c = UsageMath.split(w, now - 3 * 3_600_000L, now)
            val w24 = RateCalc.window(w, now - 86_400_000L, now); val w1 = RateCalc.window(w, now - 3 * 3_600_000L, now)
            val d = RateCalc.refine(DrainEst.estimate(w, now, 50), w1, w24, 50, 4000)
            return a.onMs.toInt() + b.offMs.toInt() + c.deepMs.toInt() + (d?.minLeft ?: 0)
        }
        var sink = 0
        repeat(300) { sink += step() }
        val n = 300; val t0 = System.nanoTime(); repeat(n) { sink += step() }; val ms = (System.nanoTime() - t0) / 1e6 / n
        println("samples=${all.size} (${days}d @ ${ivl / 1000}s): ${"%.2f".format(ms)} ms per derive step on this JVM (sink $sink)")
    }
}
