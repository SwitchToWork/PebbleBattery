package com.pebble.battery

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings

/** The few permissions the app asks for, each one optional, and the screens that grant them. */
object Perms {
    fun notifications(ctx: Context): Boolean = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun batteryExempt(ctx: Context): Boolean = try { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) } catch (e: Exception) { false }

    private fun start(ctx: Context, i: Intent): Boolean = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }

    fun requestBatteryExempt(ctx: Context) {
        if (!start(ctx, Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))) start(ctx, Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    /** Xiaomi, Redmi and POCO phones keep a list of apps that may start by themselves, and stop the ones that are not on it. Falls back to the app's settings page. */
    fun openAutostart(ctx: Context): Boolean {
        val tries = listOf(
            Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
        )
        for (i in tries) if (start(ctx, i)) return true
        openAppSettings(ctx); return false
    }

    /** The same makers' per-app "battery saver" choice. Falls back to the app's settings page. */
    fun openMiuiBatterySaver(ctx: Context, label: String): Boolean {
        val i = Intent().setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity").putExtra("package_name", ctx.packageName).putExtra("package_label", label)
        if (start(ctx, i)) return true
        openAppSettings(ctx); return false
    }

    fun openAppSettings(ctx: Context) { start(ctx, Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))) }

    fun openNotificationSettings(ctx: Context) {
        if (!start(ctx, Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))) openAppSettings(ctx)
    }
}
