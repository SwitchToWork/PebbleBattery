package com.pebble.battery

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings as AndroidSettings

/** Foreground time per app, from Android's usage statistics. Needs "Usage access", which the user grants in system settings. */
object UsageReader {
    fun hasAccess(ctx: Context): Boolean = try {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { false }

    fun openSettings(ctx: Context) {
        try { ctx.startActivity(Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
    }

    fun foreground(ctx: Context, from: Long, to: Long): List<AppUse> {
        if (!hasAccess(ctx)) return emptyList()
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val pm = ctx.packageManager
        val skip = HashSet<String>().apply {
            add(ctx.packageName); add("com.android.systemui")
            try { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).forEach { add(it.activityInfo.packageName) } } catch (e: Exception) { }
        }
        val opened = HashMap<String, Long>(); val totals = HashMap<String, Long>()
        try {
            val ev = usm.queryEvents(from, to); val e = UsageEvents.Event()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                val pkg = e.packageName ?: continue
                when (e.eventType) {
                    1 -> opened[pkg] = e.timeStamp                                       // ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
                    2 -> opened.remove(pkg)?.let { totals[pkg] = (totals[pkg] ?: 0L) + (e.timeStamp - it) }   // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
                    16 -> { for ((p, t) in opened) totals[p] = (totals[p] ?: 0L) + (e.timeStamp - t); opened.clear() }   // SCREEN_NON_INTERACTIVE
                }
            }
            for ((p, t) in opened) totals[p] = (totals[p] ?: 0L) + (to - t).coerceAtLeast(0)
        } catch (e: Exception) { return emptyList() }
        return totals.filter { it.key !in skip && it.value >= 5_000 }.map { (p, ms) ->
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() } catch (e: PackageManager.NameNotFoundException) { p }
            AppUse(p, label, ms)
        }.sortedByDescending { it.fgMs }
    }
}
