package com.pebble.battery

/*
 * Core battery model. Everything in the Core*.kt files is plain Kotlin (no Android, no Compose), so it is tested on a normal JVM (tests/run.sh).
 */

const val PLUG_NONE = 0
const val PLUG_AC = 1
const val PLUG_USB = 2
const val PLUG_WIRELESS = 4
const val PLUG_DOCK = 8

// Same numbers as BatteryManager.BATTERY_STATUS_*
const val STATUS_UNKNOWN = 1
const val STATUS_CHARGING = 2
const val STATUS_DISCHARGING = 3
const val STATUS_NOT_CHARGING = 4
const val STATUS_FULL = 5

const val KIND_CHARGE = 0
const val KIND_DISCHARGE = 1

/**
 * One reading of the battery.
 * [mA] is signed after calibration: positive while charging, negative while discharging.
 * [uah] is the battery's charge counter in micro-amp-hours (0 when the phone has none).
 * [up] and [real] are SystemClock.uptimeMillis and elapsedRealtime: their difference is time spent in deep sleep.
 */
data class Sample(
    val t: Long, val level: Int, val mA: Int, val mV: Int, val tenthC: Int, val plug: Int, val uah: Long,
    val screen: Boolean, val up: Long, val real: Long, val status: Int = STATUS_UNKNOWN,
) {
    val plugged get() = plug != PLUG_NONE
    val charging get() = status == STATUS_CHARGING
    val tempC get() = tenthC / 10.0
    val watts get() = Math.abs(mA.toLong() * mV) / 1_000_000.0
}

/** A finished (or, with [open] true, running) charge or discharge. */
data class Session(
    val kind: Int, val start: Long, val end: Long, val startLevel: Int, val endLevel: Int,
    val mAh: Int, val avgMa: Int, val avgW: Double, val maxT10: Int, val avgT10: Int, val plug: Int,
    val onMs: Long, val awakeMs: Long, val deepMs: Long, val score: Int, val capEst: Int,
    val full: Boolean = false, val open: Boolean = false,
) {
    val ms get() = end - start
    val delta get() = endLevel - startLevel
    val isCharge get() = kind == KIND_CHARGE
}

/** What the user can change about how readings are interpreted. */
data class Calib(val unitMode: Int = 0, val signMode: Int = 0, val twoCell: Boolean = false)   // unit: 0 auto 1 mA 2 uA; sign: 0 auto 1 as reported 2 inverted

/** User-set alarms. Hours are 0-23. */
data class AlarmCfg(
    val fullOn: Boolean = true, val fullLevel: Int = 100,
    val levelOn: Boolean = true, val level: Int = 80,
    val lowOn: Boolean = true, val low: Int = 20, val critical: Int = 10,
    val heatOn: Boolean = true, val heatC: Int = 42,
    val coldOn: Boolean = false, val coldC: Int = 5,
    val drainOn: Boolean = false, val drainPctH: Double = 3.0,
    val quietOn: Boolean = true, val qFrom: Int = 22, val qTo: Int = 7,
    val volume: Int = 70, val vibrate: Boolean = true,
)

/** Time split of a window of samples. [onMah] and [offMah] come from the charge counter while discharging (0 when the phone has no counter). */
data class Split(
    val onMs: Long = 0, val offMs: Long = 0, val awakeMs: Long = 0, val deepMs: Long = 0,
    val onMah: Double = 0.0, val offMah: Double = 0.0, val startLevel: Int = 0, val endLevel: Int = 0, val spanMs: Long = 0,
    val onPct: Double = 0.0, val offPct: Double = 0.0,    // battery points lost while the screen was on / off (unplugged time only)
)

enum class Confidence(val label: String) { None("Not enough data"), Low("Low confidence"), Medium("Medium confidence"), High("High confidence") }

/** Estimated capacity against design capacity. [percent] is 0 when design capacity is unknown. */
data class Health(val capMah: Int = 0, val percent: Int = 0, val confidence: Confidence = Confidence.None, val sessions: Int = 0, val spanPoints: Int = 0)

data class Ttf(val offMin: Int, val onMin: Int?)

/**
 * Drain rates in battery percent per hour. [onMa] and [offMa] are the same rates as an average current. [onSrc] and [offSrc] say which window each rate comes from:
 * 0 none, 1 the running discharge, 2 the last 24 hours, 3 the old level-step estimate.
 */
data class Drain(
    val pctPerH: Double, val onPctPerH: Double, val offPctPerH: Double, val minLeft: Int?,
    val onMa: Int = 0, val offMa: Int = 0, val onSrc: Int = 0, val offSrc: Int = 0,
)

data class Overnight(val from: Long, val to: Long, val startLevel: Int, val endLevel: Int, val deepShare: Double) {
    val hours get() = (to - from) / 3_600_000.0
    val pctPerH get() = if (hours > 0) (startLevel - endLevel) / hours else 0.0
}

data class TempStats(val min: Double, val avg: Double, val max: Double, val maxAt: Long)

data class AppUse(val pkg: String, val label: String, val fgMs: Long)
data class AppShare(val pkg: String, val label: String, val mAh: Int, val pct: Int, val fgMs: Long = 0)

data class WakeLock(val owner: String, val tag: String, val ms: Long, val count: Int)

/** A Bluetooth device and its battery. [level] is -1 when the device does not report one. */
data class BtDevice(val name: String, val address: String, val level: Int, val connected: Boolean, val type: String)

/** Everything a weekly report, the Reports page and the PDF need. Built by ReportMath.build (CoreReport.kt). */
data class ReportData(
    val from: Long, val to: Long,
    val avgDrainPctH: Double,
    val screenOnMs: Long, val screenOffMs: Long, val awakeMs: Long, val deepMs: Long,
    val chargedPct: Int,                 // total percentage points added by charging in the window
    val cycles: Double,                  // chargedPct / 100
    val sessions: List<Session>,         // sessions that overlap the window, ascending
    val temp: TempStats?, val health: Health, val apps: List<AppShare>,
    val levels: List<Sample>,            // at most 200 points, for the chart
    val bestCharge: Session?,            // highest charge score in the window
)

/** A fired alarm, kept for the Alarms page. */
data class AlarmLogEntry(val t: Long, val title: String, val body: String)
