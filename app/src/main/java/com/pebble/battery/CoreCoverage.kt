package com.pebble.battery

import kotlin.math.max
import kotlin.math.min

/**
 * How much of a stretch of time the app was actually watching the battery. The monitor stores a reading at least every five minutes while it runs, so a silence of
 * ten minutes or more means it was not running: the system stopped it, or the phone was off.
 */
object Coverage {
    private const val MIN = 60_000L

    class Gap(val start: Long, val end: Long) { val ms get() = end - start }

    class Result(val from: Long, val to: Long, val gaps: List<Gap>) {
        val gapMs get() = gaps.sumOf { it.ms }
        val watchedMs get() = max(0L, to - from - gapMs)
        /** Share of the time that was watched, 0 to 100. */
        val pct get() = if (to <= from) 100 else (watchedMs * 100.0 / (to - from)).toInt().coerceIn(0, 100)
    }

    /**
     * The silences between [from] and [to]. Time before the first stored reading is not counted (the app was not installed yet), and a silence at the end counts
     * when it is at least [minGap] long, so a monitor that is dead right now shows up too.
     */
    fun of(samples: List<Sample>, from: Long, to: Long, minGap: Long = 10 * MIN): Result {
        val inside = samples.filter { it.t in from..to }.sortedBy { it.t }
        if (inside.isEmpty()) {
            val known = samples.any { it.t < from }
            return Result(from, to, if (known && to - from >= minGap) listOf(Gap(from, to)) else emptyList())
        }
        val start = if (samples.any { it.t < from }) from else inside.first().t
        val gaps = ArrayList<Gap>()
        var prev = start
        for (s in inside) { if (s.t - prev >= minGap) gaps.add(Gap(prev, s.t)); prev = max(prev, s.t) }
        if (to - prev >= minGap) gaps.add(Gap(prev, to))
        return Result(start, to, gaps)
    }

    /** The silences that were long enough to matter, longest first, at most [limit]. */
    fun biggest(r: Result, limit: Int = 5): List<Gap> = r.gaps.sortedByDescending { it.ms }.take(limit).sortedBy { it.start }
}

/**
 * What to tell the person who has a phone that stops the monitor. Android lets an app run in the background for as long as the person wants, but several makers add
 * their own switch on top (auto-start, "battery saver" per app) that is on by default and stops apps without notice. The text names the steps for the maker.
 */
object KeepAlive {
    class Guide(val maker: String, val steps: List<String>)

    private const val GENERIC = "Allow background use for the app (the button below), and in the phone's own battery settings choose \"No restrictions\" or \"Don't optimise\" for it."

    fun isMiui(manufacturer: String): Boolean = manufacturer.lowercase().let { it.contains("xiaomi") || it.contains("redmi") || it.contains("poco") }

    fun guide(manufacturer: String, app: String): Guide {
        val m = manufacturer.lowercase()
        return when {
            isMiui(m) -> Guide("Xiaomi, Redmi, POCO", listOf(
                "Turn on Autostart for $app (the button below).",
                "In the app's battery settings choose \"No restrictions\" (Battery saver).",
                "Open the recent apps view, touch and hold $app's card and choose the lock. Locked apps are not cleaned up.",
                "Turn off \"Battery optimisation\" for $app if the phone lists it.",
            ))
            m.contains("samsung") -> Guide("Samsung", listOf(
                "Settings, Battery, Background usage limits: take $app out of \"Sleeping apps\" and \"Deep sleeping apps\".",
                "Add $app to \"Never sleeping apps\".",
                "In the app's battery settings choose \"Unrestricted\".",
            ))
            m.contains("oneplus") || m.contains("oppo") || m.contains("realme") -> Guide("OnePlus, OPPO, realme", listOf(
                "App info, Battery usage: allow background activity and auto-launch for $app.",
                "In the app's battery settings choose \"Don't optimise\".",
                "Lock $app in the recent apps view.",
            ))
            m.contains("vivo") || m.contains("iqoo") -> Guide("vivo, iQOO", listOf(
                "Settings, Battery, Background power consumption: allow $app.",
                "Allow auto-start for $app.",
                "Lock $app in the recent apps view.",
            ))
            m.contains("huawei") || m.contains("honor") -> Guide("Huawei, Honor", listOf(
                "Settings, Battery, App launch: choose Manage manually for $app and turn on auto-launch, secondary launch and run in background.",
            ))
            else -> Guide("Your phone", listOf(GENERIC))
        }
    }

    /** The one line the Home card shows. */
    fun summary(r: Coverage.Result): String {
        val g = Coverage.biggest(r, 1).firstOrNull() ?: return ""
        return "The app was not watching for " + fmtDur(r.gapMs) + " in the last day (the longest stretch was " + fmtDur(g.ms) + "), so those hours are missing from the history."
    }
}
