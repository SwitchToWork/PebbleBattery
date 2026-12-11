package com.pebble.battery

import android.content.Context
import kotlin.math.roundToInt

/** Facts about the phone that Android keeps but does not put in its public API. Each is read by reflection and is null when the phone does not give it. */
object SystemInfo {
    @Volatile private var declared: Int? = null
    @Volatile private var declaredRead = false

    /**
     * The battery size the phone's maker declares to Android (the power profile's "battery.capacity", in mAh). It is the size the battery was made with, the same
     * figure the specs list, so most phones need no typing. A hidden call: some phones or Android versions refuse it, and then this is null.
     */
    fun declaredMah(ctx: Context): Int? {
        if (declaredRead) return declared
        val v = try {
            val cls = Class.forName("com.android.internal.os.PowerProfile")
            val profile = cls.getConstructor(Context::class.java).newInstance(ctx.applicationContext)
            (cls.getMethod("getBatteryCapacity").invoke(profile) as? Number)?.toDouble()?.roundToInt()?.takeIf { it in 1500..20_000 }
        } catch (e: Throwable) { null }
        declared = v; declaredRead = true
        return v
    }
}
