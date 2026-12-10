package com.pebble.battery

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Why history can have holes and what to switch on to stop it. The app cannot turn these switches on by itself: Android and the phone maker keep them in their own
 * settings, so this lists what the phone did (the silences it found) and opens the right settings pages.
 */
@Composable
fun KeepAliveSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val exempt = remember(tick) { Perms.batteryExempt(ctx) }
    val now = Hub.cur?.t ?: System.currentTimeMillis()
    val cov = remember(Hub.samples, now / 60_000L) { Coverage.of(Hub.samples, now - 24 * 3_600_000L, now) }
    val label = ctx.getString(R.string.app_name)
    val guide = remember { KeepAlive.guide(Build.MANUFACTURER.orEmpty(), label) }
    PebbleSheet(onDismiss) {
        PanelTitle("Keep the monitor running", "So the history has no holes")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "The app can only record while Android lets it run. Some phones stop apps in the background without telling you, and then the time in between is missing: the session starts again when the app wakes up and the numbers cover only that part.",
                fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp,
            )
            DetailBox("Last 24 hours") {
                DetailRow("Watched", "${cov.pct}% (" + fmtDur(cov.watchedMs) + ")", cov.pct >= 95)
                DetailRow("Not watched", if (cov.gaps.isEmpty()) "nothing" else fmtDur(cov.gapMs) + " in " + cov.gaps.size + if (cov.gaps.size == 1) " stretch" else " stretches")
                Coverage.biggest(cov, 5).forEach { g -> DetailRow(clockText(g.start) + " to " + clockText(g.end), fmtDur(g.ms)) }
                DetailRow("Recording now", if (Hub.running) "Yes" else "No")
                DetailRow("Background use", if (exempt) "Allowed" else "Not allowed")
            }
            if (!exempt) BigButton("Allow background use", Modifier.fillMaxWidth()) { Perms.requestBatteryExempt(ctx) }
            if (KeepAlive.isMiui(Build.MANUFACTURER.orEmpty())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Autostart", Modifier.weight(1f), primary = exempt) { Perms.openAutostart(ctx) }
                    SmallButton("Battery saver", Modifier.weight(1f), primary = exempt) { Perms.openMiuiBatterySaver(ctx, label) }
                }
            }
            SmallButton("Open the app's settings", Modifier.fillMaxWidth(), primary = false) { Perms.openAppSettings(ctx) }
            Text("What to do on " + guide.maker, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
            guide.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp) }
            Fine("Menu, Diagnostics lists every silence the app found, with the time.")
        }
    }
}
