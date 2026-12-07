package com.pebble.battery

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val H = 3_600_000L
private const val D = 24 * H

/** One text line per record, comma separated. Lines that do not parse come back as null and are skipped by the loader. */
object Codec {
    fun sampleLine(s: Sample): String =
        "${s.t},${s.level},${s.mA},${s.mV},${s.tenthC},${s.plug},${s.uah},${if (s.screen) 1 else 0},${s.up},${s.real},${s.status}"

    fun sample(line: String): Sample? = try {
        val p = line.trim().split(',')
        if (p.size < 10) null else Sample(
            p[0].toLong(), p[1].toInt(), p[2].toInt().let { if (Math.abs(it) >= 30_000) 0 else it }, if (p[3].toInt() == 0) 0 else normMv(p[3].toInt()), p[4].toInt(), p[5].toInt(), p[6].toLong(),   // older builds saved micro-volts as they came, and a current of exactly the 30 000 mA limit (the wrong unit, clamped)
            p[7] == "1", p[8].toLong(), p[9].toLong(), if (p.size > 10) p[10].toInt() else STATUS_UNKNOWN,
        )
    } catch (e: Exception) { null }

    fun sessionLine(s: Session): String = String.format(
        Locale.ROOT, "%d,%d,%d,%d,%d,%d,%d,%.3f,%d,%d,%d,%d,%d,%d,%d,%d,%d",
        s.kind, s.start, s.end, s.startLevel, s.endLevel, s.mAh, s.avgMa, s.avgW, s.maxT10, s.avgT10, s.plug,
        s.onMs, s.awakeMs, s.deepMs, s.score, s.capEst, if (s.full) 1 else 0,
    )

    /** No phone charges at 500 W. An average that big was saved by a build that read micro-volts as milli-volts, so it is 1000 times too big. */
    private fun fixWatts(w: Double): Double { var v = w; var n = 0; while (v > 500.0 && n < 3) { v /= 1000.0; n++ }; return v }

    fun session(line: String): Session? = try {
        val p = line.trim().split(',')
        if (p.size < 17) null else Session(
            p[0].toInt(), p[1].toLong(), p[2].toLong(), p[3].toInt(), p[4].toInt(), p[5].toInt(), p[6].toInt(), fixWatts(p[7].toDouble()),
            p[8].toInt(), p[9].toInt(), p[10].toInt(), p[11].toLong(), p[12].toLong(), p[13].toLong(), p[14].toInt(), p[15].toInt(), p[16] == "1",
        )
    } catch (e: Exception) { null }
}

/** Keeps the file small: every reading for 48 hours, one per 5 minutes up to 60 days, one per hour up to 2 years. */
object Compactor {
    fun compact(all: List<Sample>, now: Long): List<Sample> {
        val out = ArrayList<Sample>()
        var lastKey = Long.MIN_VALUE
        for (s in all.sortedBy { it.t }) {
            val age = now - s.t
            val key = when {
                age <= 48 * H -> s.t                       // raw: every sample has its own key
                age <= 60 * D -> -(s.t / 300_000L) - 1     // 5 minute buckets (negative keys never collide with raw keys)
                age <= 730 * D -> -(s.t / H) - 1_000_000_000_000L
                else -> continue
            }
            if (key == lastKey && out.isNotEmpty() && age > 48 * H) out[out.size - 1] = s       // same bucket: keep the later one
            else out.add(s)
            lastKey = key
        }
        return out
    }
}

object Csv {
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private fun at(t: Long, z: ZoneId) = fmt.format(Instant.ofEpochMilli(t).atZone(z))

    fun samples(l: List<Sample>, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder("time,level_pct,current_mA,voltage_mV,temp_C,plug,charge_uAh,screen_on,status\n")
        for (s in l) sb.append(at(s.t, zone)).append(',').append(s.level).append(',').append(s.mA).append(',').append(s.mV).append(',')
            .append(String.format(Locale.ROOT, "%.1f", s.tempC)).append(',').append(plugShort(s.plug)).append(',').append(s.uah).append(',')
            .append(if (s.screen) 1 else 0).append(',').append(s.status).append('\n')
        return sb.toString()
    }

    fun sessions(l: List<Session>, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder("kind,start,end,minutes,start_pct,end_pct,mAh,avg_mA,avg_W,max_temp_C,plug,screen_on_min,awake_min,deep_sleep_min,score,capacity_estimate_mAh,reached_full\n")
        for (s in l) sb.append(if (s.isCharge) "charge" else "discharge").append(',').append(at(s.start, zone)).append(',').append(at(s.end, zone)).append(',')
            .append(s.ms / 60_000).append(',').append(s.startLevel).append(',').append(s.endLevel).append(',').append(s.mAh).append(',').append(s.avgMa).append(',')
            .append(String.format(Locale.ROOT, "%.2f", s.avgW)).append(',').append(String.format(Locale.ROOT, "%.1f", s.maxT10 / 10.0)).append(',').append(plugShort(s.plug)).append(',')
            .append(s.onMs / 60_000).append(',').append(s.awakeMs / 60_000).append(',').append(s.deepMs / 60_000).append(',').append(s.score).append(',').append(s.capEst).append(',')
            .append(if (s.full) "yes" else "no").append('\n')
        return sb.toString()
    }
}
