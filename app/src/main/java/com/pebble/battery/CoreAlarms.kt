package com.pebble.battery

import java.util.Locale

enum class AlarmKind { Full, Level, Low, Critical, Hot, Cold, FastDrain }

/** [value] is the level in percent, the temperature in °C, or the drain in %/h, depending on the kind. [silent] is true during quiet hours. */
data class AlarmEvent(val kind: AlarmKind, val value: Double, val silent: Boolean)

/** True when [hour] (0-23) falls inside the quiet window, which may wrap over midnight (22 to 7). */
fun inQuiet(cfg: AlarmCfg, hour: Int): Boolean = cfg.quietOn && when {
    cfg.qFrom == cfg.qTo -> false
    cfg.qFrom < cfg.qTo -> hour in cfg.qFrom until cfg.qTo
    else -> hour >= cfg.qFrom || hour < cfg.qTo
}

/**
 * Decides when an alarm fires. Every alarm fires once, then waits until the condition clears (with a small margin) before it can fire again.
 * Charge alarms (Full, Level) arm themselves when they see the battery below the target while plugged in, so plugging in an already-full phone stays quiet.
 * Heat is never silenced by quiet hours, since it is a safety warning.
 */
class AlarmEngine {
    private val armed = BooleanArray(AlarmKind.entries.size).also { for (k in listOf(AlarmKind.Low, AlarmKind.Critical, AlarmKind.Hot, AlarmKind.Cold, AlarmKind.FastDrain)) it[k.ordinal] = true }
    private val cool = BooleanArray(AlarmKind.entries.size)      // fired already: the battery must drop 3 points below the target before the alarm can arm again
    private fun a(k: AlarmKind) = armed[k.ordinal]
    private fun set(k: AlarmKind, v: Boolean) { armed[k.ordinal] = v }

    fun reset() { for (k in AlarmKind.entries) { set(k, k in listOf(AlarmKind.Low, AlarmKind.Critical, AlarmKind.Hot, AlarmKind.Cold, AlarmKind.FastDrain)); cool[k.ordinal] = false } }

    fun check(s: Sample, cfg: AlarmCfg, drainPctH: Double?, hour: Int): List<AlarmEvent> {
        val out = ArrayList<AlarmEvent>()
        val quiet = inQuiet(cfg, hour)
        fun fire(k: AlarmKind, v: Double, canSilence: Boolean = true) { set(k, false); out.add(AlarmEvent(k, v, quiet && canSilence)) }

        // charge targets
        for ((k, on, thr) in listOf(Triple(AlarmKind.Full, cfg.fullOn, cfg.fullLevel), Triple(AlarmKind.Level, cfg.levelOn, cfg.level))) {
            if (!on || !s.plugged) { set(k, false); cool[k.ordinal] = false; continue }
            if (s.level < thr) { if (!cool[k.ordinal] || s.level <= thr - 3) { set(k, true); cool[k.ordinal] = false } }
            else if (a(k)) { fire(k, s.level.toDouble()); cool[k.ordinal] = true }
        }
        // low and critical battery, only while unplugged
        if (!cfg.lowOn || s.plugged) { set(AlarmKind.Low, true); set(AlarmKind.Critical, true) } else {
            if (s.level >= cfg.critical + 3) set(AlarmKind.Critical, true)
            if (s.level >= cfg.low + 3) set(AlarmKind.Low, true)
            if (s.level <= cfg.critical && a(AlarmKind.Critical)) { fire(AlarmKind.Critical, s.level.toDouble()); set(AlarmKind.Low, false) }
            else if (s.level <= cfg.low && s.level > cfg.critical && a(AlarmKind.Low)) fire(AlarmKind.Low, s.level.toDouble())
        }
        // temperature
        val c = s.tempC
        if (!cfg.heatOn) set(AlarmKind.Hot, true) else { if (c <= cfg.heatC - 2) set(AlarmKind.Hot, true); if (c >= cfg.heatC && a(AlarmKind.Hot)) fire(AlarmKind.Hot, c, canSilence = false) }
        if (!cfg.coldOn) set(AlarmKind.Cold, true) else { if (c >= cfg.coldC + 2) set(AlarmKind.Cold, true); if (c <= cfg.coldC && a(AlarmKind.Cold)) fire(AlarmKind.Cold, c) }
        // fast drain
        if (!cfg.drainOn || s.plugged || drainPctH == null) set(AlarmKind.FastDrain, true) else {
            if (drainPctH < cfg.drainPctH * 0.7) set(AlarmKind.FastDrain, true)
            if (drainPctH >= cfg.drainPctH && a(AlarmKind.FastDrain)) fire(AlarmKind.FastDrain, drainPctH)
        }
        return out
    }

    fun encode(): String = (armed.toList() + cool.toList()).joinToString("") { if (it) "1" else "0" }

    companion object {
        fun restore(s: String?): AlarmEngine {
            val e = AlarmEngine()
            val n = AlarmKind.entries.size
            if (s != null && (s.length == n || s.length == 2 * n) && s.all { it == '0' || it == '1' }) for (i in 0 until n) { e.armed[i] = s[i] == '1'; if (s.length == 2 * n) e.cool[i] = s[n + i] == '1' }
            return e
        }
    }
}

fun alarmText(e: AlarmEvent, tempF: Boolean): Pair<String, String> {
    val lv = e.value.toInt()
    fun t(c: Double) = if (tempF) String.format(Locale.US, "%.0f°F", cToF(c)) else String.format(Locale.US, "%.0f°C", c)
    return when (e.kind) {
        AlarmKind.Full -> "Battery full" to "Charged to $lv%. You can unplug now."
        AlarmKind.Level -> "Reached $lv%" to "Your charge level alarm. Charging continues until you unplug."
        AlarmKind.Low -> "Battery low" to "$lv% left. Time to find a charger."
        AlarmKind.Critical -> "Battery critical" to "$lv% left. The phone may switch off soon."
        AlarmKind.Hot -> "Battery is hot" to "${t(e.value)}. Take it off the charger and out of the sun if you can."
        AlarmKind.Cold -> "Battery is cold" to "${t(e.value)}. Cold batteries run out faster."
        AlarmKind.FastDrain -> "Draining fast" to "${String.format(Locale.US, "%.1f", e.value)}% per hour while idle. Check what is keeping the phone awake."
    }
}
