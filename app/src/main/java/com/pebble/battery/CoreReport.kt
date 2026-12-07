package com.pebble.battery

import kotlin.math.max

private const val MIN = 60_000L

object ReportMath {
    /** Everything the report page, the weekly summary and the PDF show, for the window [from, to]. */
    fun build(samples: List<Sample>, sessions: List<Session>, apps: List<AppShare>, health: Health, from: Long, to: Long, maxPoints: Int = 200): ReportData {
        val w = samples.filter { it.t in from..to }.sortedBy { it.t }
        val split = UsageMath.split(w, from, to)
        var drop = 0.0; var hours = 0.0; var charged = 0
        for (i in 1 until w.size) {
            val a = w[i - 1]; val b = w[i]; val dt = b.t - a.t
            if (dt <= 0 || dt > 30 * MIN) continue
            if (a.plug == PLUG_NONE && b.plug == PLUG_NONE) { hours += dt / 3_600_000.0; if (a.level > b.level) drop += a.level - b.level }
            else if (b.level > a.level) charged += b.level - a.level
        }
        val inWin = sessions.filter { it.end >= from && it.start <= to }.sortedBy { it.start }
        val step = max(1, (w.size + maxPoints - 1) / maxPoints)
        val pts = if (w.size <= maxPoints) w else w.filterIndexed { i, _ -> i % step == 0 || i == w.size - 1 }
        return ReportData(
            from, to, if (hours > 0.25) drop / hours else 0.0, split.onMs, split.offMs, split.awakeMs, split.deepMs,
            charged, charged / 100.0, inWin, UsageMath.temp(w), health, apps, pts,
            inWin.filter { it.isCharge && it.score > 0 }.maxByOrNull { it.score },
        )
    }
}
