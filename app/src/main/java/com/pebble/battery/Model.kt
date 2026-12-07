package com.pebble.battery

import android.content.Context
import android.content.SharedPreferences

/** The repository the Updates page checks. One line to change for a fork. */
const val DEFAULT_REPO = "SwitchToWork/PebbleBattery"

/**
 * Everything the user can change. The first group is the zip's look settings (Theme.kt reads s.theme, s.accent, s.customAccent, s.glow, s.smooth, s.sysFont).
 * Settings live in SharedPreferences ("settings") so the app, the monitor service and the widgets all read the same values.
 */
data class Settings(
    // look
    val theme: AppTheme = AppTheme.Material, val accent: Accent = Accent.Sage, val customAccent: Long = 0xFF4C6B2F,
    val glow: Boolean = true, val smooth: Boolean = true, val sysFont: Boolean = false, val setupDone: Boolean = false,
    // monitoring
    val intervalSec: Int = 60,             // 15, 30, 60, 120 or 300
    val designMah: Int = 0,                // 0 = not entered yet
    val calib: Calib = Calib(),
    val tempF: Boolean = false,
    // alarms and notifications
    val alarms: AlarmCfg = AlarmCfg(),
    val overnightNote: Boolean = true,     // "You lost 6% overnight" when the screen comes back on after 3 h or more
    val summaryNote: Boolean = true,       // charge summary notification at unplug
    val statusIcon: Int = 1,               // number in the status bar: 0 off, 1 level, 2 temperature, 3 alternate level and temperature
    // always-on display and charging screen (both use AodActivity)
    val aodOn: Boolean = false,            // open the always-on screen automatically while charging with the screen off
    val aodStyle: Int = 0,                 // 0 clock and battery, 1 big ring, 2 big number
    val aodDim: Boolean = true, val aodShift: Boolean = true, val aodNotifs: Boolean = true, val aodMedia: Boolean = true,
    // floating overlay
    val overlayOn: Boolean = false,
    val overlayWhat: Int = 0,              // 0 level and temperature, 1 level only, 2 power (W)
    val overlayY: Int = 120,               // dp from the top
    // updates (see Updater.kt)
    val updAuto: Boolean = true,           // check about once a day in the background and post a notification when a newer release exists
    val updPre: Boolean = false,           // include pre-releases
    val updRepo: String = DEFAULT_REPO,
)

object Prefs {
    fun raw(c: Context): SharedPreferences = c.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun read(c: Context): Settings {
        val p = raw(c); val d = Settings(); val da = d.alarms
        fun <T : Enum<T>> en(k: String, def: T, parse: (String) -> T) = runCatching { parse(p.getString(k, def.name)!!) }.getOrDefault(def)
        val alarms = AlarmCfg(
            p.getBoolean("a_fullOn", da.fullOn), p.getInt("a_full", da.fullLevel), p.getBoolean("a_levelOn", da.levelOn), p.getInt("a_level", da.level),
            p.getBoolean("a_lowOn", da.lowOn), p.getInt("a_low", da.low), p.getInt("a_crit", da.critical), p.getBoolean("a_heatOn", da.heatOn), p.getInt("a_heat", da.heatC),
            p.getBoolean("a_coldOn", da.coldOn), p.getInt("a_cold", da.coldC), p.getBoolean("a_drainOn", da.drainOn), p.getFloat("a_drain", da.drainPctH.toFloat()).toDouble(),
            p.getBoolean("a_quietOn", da.quietOn), p.getInt("a_qFrom", da.qFrom), p.getInt("a_qTo", da.qTo), p.getInt("a_vol", da.volume), p.getBoolean("a_vib", da.vibrate),
        )
        return Settings(
            en("theme", d.theme) { AppTheme.valueOf(it) }, en("accent", d.accent) { Accent.valueOf(it) }, p.getLong("custom", d.customAccent),
            p.getBoolean("glow", d.glow), p.getBoolean("smooth", d.smooth), p.getBoolean("sysFont", d.sysFont), p.getBoolean("setup", d.setupDone),
            p.getInt("interval", d.intervalSec), p.getInt("design", d.designMah),
            Calib(p.getInt("c_unit", 0), p.getInt("c_sign", 0), p.getBoolean("c_two", false)), p.getBoolean("tempF", d.tempF),
            alarms, p.getBoolean("overnight", d.overnightNote), p.getBoolean("summary", d.summaryNote), p.getInt("statusIcon", d.statusIcon),
            p.getBoolean("aodOn", d.aodOn), p.getInt("aodStyle", d.aodStyle), p.getBoolean("aodDim", d.aodDim), p.getBoolean("aodShift", d.aodShift), p.getBoolean("aodNotifs", d.aodNotifs), p.getBoolean("aodMedia", d.aodMedia),
            p.getBoolean("ovOn", d.overlayOn), p.getInt("ovWhat", d.overlayWhat), p.getInt("ovY", d.overlayY),
            p.getBoolean("updAuto", d.updAuto), p.getBoolean("updPre", d.updPre), p.getString("updRepo", d.updRepo)!!.ifBlank { DEFAULT_REPO },
        )
    }

    fun write(c: Context, s: Settings) {
        val a = s.alarms
        raw(c).edit()
            .putString("theme", s.theme.name).putString("accent", s.accent.name).putLong("custom", s.customAccent)
            .putBoolean("glow", s.glow).putBoolean("smooth", s.smooth).putBoolean("sysFont", s.sysFont).putBoolean("setup", s.setupDone)
            .putInt("interval", s.intervalSec).putInt("design", s.designMah)
            .putInt("c_unit", s.calib.unitMode).putInt("c_sign", s.calib.signMode).putBoolean("c_two", s.calib.twoCell).putBoolean("tempF", s.tempF)
            .putBoolean("a_fullOn", a.fullOn).putInt("a_full", a.fullLevel).putBoolean("a_levelOn", a.levelOn).putInt("a_level", a.level)
            .putBoolean("a_lowOn", a.lowOn).putInt("a_low", a.low).putInt("a_crit", a.critical).putBoolean("a_heatOn", a.heatOn).putInt("a_heat", a.heatC)
            .putBoolean("a_coldOn", a.coldOn).putInt("a_cold", a.coldC).putBoolean("a_drainOn", a.drainOn).putFloat("a_drain", a.drainPctH.toFloat())
            .putBoolean("a_quietOn", a.quietOn).putInt("a_qFrom", a.qFrom).putInt("a_qTo", a.qTo).putInt("a_vol", a.volume).putBoolean("a_vib", a.vibrate)
            .putBoolean("overnight", s.overnightNote).putBoolean("summary", s.summaryNote).putInt("statusIcon", s.statusIcon)
            .putBoolean("aodOn", s.aodOn).putInt("aodStyle", s.aodStyle).putBoolean("aodDim", s.aodDim).putBoolean("aodShift", s.aodShift).putBoolean("aodNotifs", s.aodNotifs).putBoolean("aodMedia", s.aodMedia)
            .putBoolean("ovOn", s.overlayOn).putInt("ovWhat", s.overlayWhat).putInt("ovY", s.overlayY)
            .putBoolean("updAuto", s.updAuto).putBoolean("updPre", s.updPre).putString("updRepo", s.updRepo)
            .apply()
    }
}
