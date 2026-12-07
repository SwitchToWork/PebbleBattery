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

    /** Reads the current state from the sticky battery broadcast. */
    fun read(ctx: Context, cal: CurrentCal, calib: Calib, designMah: Int = 0): Sample? {
        val i = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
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
        val raw = try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) } catch (e: Exception) { Long.MIN_VALUE }
        val mA = if (raw == Long.MIN_VALUE || raw == 0L) 0 else { cal.observe(raw, status, plug); cal.toMa(raw, calib) }
        var uah = try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) } catch (e: Exception) { 0L }
        if (uah == Long.MIN_VALUE || uah < 0) uah = 0L
        uah = normUah(uah, pct, designMah)                  // some phones give milli-amp-hours
        if (calib.twoCell) uah *= 2
        val mV = normMv(i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0))   // some phones give micro-volts or whole volts
        if (Build.VERSION.SDK_INT >= 34) { val c = i.getIntExtra("android.os.extra.CYCLE_COUNT", -1); if (c >= 0) cycleCount = c }
        val pm = ctx.getSystemService(PowerManager::class.java)
        return Sample(System.currentTimeMillis(), pct, mA, mV, i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0), plug, uah, pm?.isInteractive ?: true,
            SystemClock.uptimeMillis(), SystemClock.elapsedRealtime(), status)
    }
}
