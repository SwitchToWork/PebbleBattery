package com.pebble.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlin.math.roundToInt

/** Turns what Android reports about the battery into one [Sample]. */
object Sampler {
    /** The phone's own cycle count, or -1 when it does not report one (Android 14 and newer, and only when the maker fills it in). */
    @Volatile var cycleCount = -1

    /** The latest readings exactly as the phone gave them (before any unit fix), for the Diagnostics page. [NOREAD] marks a value that could not be read. */
    class Raw(
        val t: Long, val currentNow: Long, val currentAvg: Long, val extraMv: Int, val sysMv: Long, val extraTemp: Int, val sysTemp: Long,
        val uahRaw: Long, val uahUsed: Long, val level: Int, val status: Int, val plug: Int, val mA: Int, val mV: Int, val tenthC: Int,
    )
    const val NOREAD = Long.MIN_VALUE
    @Volatile var raw: Raw? = null
    /** Set while the Diagnostics page is open: it also reads the phone's averaged current, which is not needed otherwise. */
    @Volatile var wantAvg = false

    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    @Volatile private var sysFails = 0
    private fun sysLong(path: String): Long? = try { java.io.File(path).readText().trim().toLongOrNull() } catch (e: Exception) { null }

    /** Reads the current state from the sticky battery broadcast. */
    fun read(ctx: Context, cal: CurrentCal, calib: Calib, designMah: Int = 0): Sample? {
        val i = ctx.applicationContext.registerReceiver(null, batteryFilter) ?: return null
        return fromIntent(ctx, i, cal, calib, designMah)
    }

    fun fromIntent(ctx: Context, i: Intent, cal: CurrentCal, calib: Calib, designMah: Int = 0): Sample? {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return null
        val pct = (level * 100f / scale).roundToInt().coerceIn(0, 100)
        val plugRaw = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val plug = when {
            plugRaw and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> PLUG_WIRELESS
            plugRaw and BatteryManager.BATTERY_PLUGGED_AC != 0 -> PLUG_AC
            plugRaw and BatteryManager.BATTERY_PLUGGED_USB != 0 -> PLUG_USB
            plugRaw and 8 != 0 -> PLUG_DOCK               // BATTERY_PLUGGED_DOCK (API 33), written as a number so older compilers do not care
            else -> PLUG_NONE
        }
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, STATUS_UNKNOWN)
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val rawNow = try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) } catch (e: Exception) { Long.MIN_VALUE }
        val mA = if (rawNow == Long.MIN_VALUE || rawNow == 0L) 0 else { cal.observe(rawNow, status, plug); cal.toMa(rawNow, calib) }
        var uah = try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) } catch (e: Exception) { 0L }
        if (uah == Long.MIN_VALUE || uah < 0) uah = 0L
        val uahRaw = uah
        uah = normUah(uah, pct, designMah)                  // some phones give milli-amp-hours
        if (calib.twoCell) uah *= 2
        var mV = normMv(i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0))   // some phones give micro-volts or whole volts
        var tenthC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val extraMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0); val extraTemp = tenthC
        var sysMvRaw = NOREAD; var sysTRaw = NOREAD
        // The broadcast only changes about once a minute for voltage and temperature. Where the phone lets an app read the battery's own files they are live,
        // so they are used when they agree with the broadcast. After five failed tries in a row (blocked by the phone) it stops trying.
        if (sysFails < 5) {
            val svr = sysLong("/sys/class/power_supply/battery/voltage_now"); val scr = sysLong("/sys/class/power_supply/battery/temp")
            sysMvRaw = svr ?: NOREAD; sysTRaw = scr ?: NOREAD
            val sv = svr?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.let { normMv(it.toInt()) } ?: 0
            val sc = scr?.toInt()
            val vOk = sv in 2_000..20_000 && (mV == 0 || Math.abs(sv - mV) <= mV * 0.15)
            val cOk = sc != null && sc in -200..800 && (tenthC == 0 || Math.abs(sc - tenthC) <= 100)
            if (vOk) mV = sv
            if (cOk) tenthC = sc!!
            sysFails = if (vOk || cOk) 0 else sysFails + 1
        }
        if (Build.VERSION.SDK_INT >= 34) { val c = i.getIntExtra("android.os.extra.CYCLE_COUNT", -1); if (c >= 0) cycleCount = c }
        val pm = ctx.getSystemService(PowerManager::class.java)
        val avg = if (wantAvg) try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE) } catch (e: Exception) { NOREAD } else NOREAD
        raw = Raw(System.currentTimeMillis(), rawNow, avg, extraMv, sysMvRaw, extraTemp, sysTRaw, uahRaw, uah, pct, status, plug, mA, mV, tenthC)
        return Sample(System.currentTimeMillis(), pct, mA, mV, tenthC, plug, uah, pm?.isInteractive ?: true,
            SystemClock.uptimeMillis(), SystemClock.elapsedRealtime(), status)
    }
}
