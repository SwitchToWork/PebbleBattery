package com.pebble.battery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class WakeResult(val ok: Boolean, val message: String, val list: List<WakeLock>)

/**
 * Lists the apps that kept the phone awake the longest, from `dumpsys batterystats`. Android only lets an app run that command once it has been
 * granted the DUMP permission over ADB, which is why the Wakelocks page walks through it. This part has not been confirmed on every phone and Android
 * version (the exact permission and the text layout differ), so a failure shows the reason instead of an empty list.
 */
object Wakelocks {
    const val GRANT_CMD = "adb shell pm grant com.pebble.battery android.permission.DUMP"
    const val GRANT_CMD_EXTRA = "adb shell pm grant com.pebble.battery android.permission.BATTERY_STATS"

    fun hasDump(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

    /** Blocking (about a second). Call it off the main thread. */
    fun read(ctx: Context): WakeResult {
        if (!hasDump(ctx)) return WakeResult(false, "The DUMP permission is not granted yet.", emptyList())
        return try {
            val p = ProcessBuilder("dumpsys", "batterystats").redirectErrorStream(true).start()
            val buf = ByteArrayOutputStream()
            val t = Thread { try { p.inputStream.use { ins -> val b = ByteArray(16 * 1024); var n = ins.read(b); while (n >= 0) { if (buf.size() < 12_000_000) buf.write(b, 0, n); n = ins.read(b) } } } catch (e: Exception) { } }
            t.start()
            if (!p.waitFor(25, TimeUnit.SECONDS)) { p.destroy(); return WakeResult(false, "Android took too long to answer.", emptyList()) }
            t.join(3000)
            val text = buf.toString("UTF-8")
            when {
                text.contains("Permission Denial", true) || text.contains("SecurityException", true) -> WakeResult(false, "Android refused the request. Run the second command on the Wakelocks page as well, then try again.", emptyList())
                text.isBlank() -> WakeResult(false, "Android returned nothing.", emptyList())
                else -> {
                    val parsed = WakeParse.parse(text, 15)
                    val named = parsed.map { w -> w.copy(owner = label(ctx, w.owner)) }
                    WakeResult(true, if (named.isEmpty()) "No wakelock lines were found in this phone's report." else "", named)
                }
            }
        } catch (e: Exception) { WakeResult(false, "Could not run the report: " + (e.message ?: e.javaClass.simpleName), emptyList()) }
    }

    /** "u0a123" to the app's name, when Android lets us see it; otherwise the raw label. */
    private fun label(ctx: Context, owner: String): String {
        val uid = WakeParse.uidOf(owner) ?: return owner
        if (uid == 1000) return "Android system"
        return try {
            val pm = ctx.packageManager
            val pkg = pm.getPackagesForUid(uid)?.firstOrNull() ?: return owner
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { owner }
    }
}
