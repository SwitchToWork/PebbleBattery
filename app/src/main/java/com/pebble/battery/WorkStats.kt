package com.pebble.battery

import java.util.concurrent.atomic.AtomicLong

/**
 * Counts what the app itself does while it runs, for the Diagnostics page, so that a claim such as "it does not post a notification that reads the same"
 * can be checked on the phone instead of taken on trust. The counts start at zero each time the app's process starts.
 */
object WorkStats {
    @Volatile var since = System.currentTimeMillis()
    val readings = AtomicLong()           // battery readings taken (the one-second ones included)
    val stored = AtomicLong()             // readings written to the history
    val broadcastsSkipped = AtomicLong()  // battery broadcasts ignored because the screen was off and nothing had changed
    val notePosted = AtomicLong()         // ongoing-notification updates sent to Android
    val noteSkipped = AtomicLong()        // ones left out because they would have read the same
    val widgetSent = AtomicLong()         // widget pictures sent to the launcher
    val widgetSkipped = AtomicLong()      // ones left out because the picture was identical
}
