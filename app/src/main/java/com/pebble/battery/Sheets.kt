package com.pebble.battery

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max

// =========================================================================================== Menu
@Composable
fun MenuSheet(onDismiss: () -> Unit) {
    val update = Updater.hasUpdate
    val items = listOf(
        Triple(BIcons.Thermo, "Temperature", Page.Temp), Triple(BIcons.Bell, "Alarms", Page.Alarms), Triple(BIcons.History, "History", Page.History), Triple(BIcons.Calendar, "Reports", Page.Reports),
        Triple(PmIcons.Grid, "Widgets", Page.Widgets), Triple(BIcons.Moon, "Always-on", Page.Aod), Triple(BIcons.Eye, "Overlay", Page.Overlay), Triple(BIcons.Bluetooth, "Bluetooth", Page.Devices),
        Triple(BIcons.LockOpen, "Wakelocks", Page.Wakelocks), Triple(BIcons.Lock, "Backup", Page.Backup), Triple(PmIcons.Gear, "Settings", Page.Settings), Triple(PmIcons.Info, "Updates", Page.Updates),
    )
    val views = listOf(
        Triple(BIcons.Battery, "Battery info", Page.BatteryInfo), Triple(XIcons.Trend, "Level", Page.Level), Triple(BIcons.Clock, "Session", Page.Session), Triple(BIcons.Bolt, "Current", Page.Current),
        Triple(BIcons.Gauge, "Diagnostics", Page.Diagnostics),
    )
    PebbleSheet(onDismiss) {
        PanelTitle("Menu", "Everything else")
        items.chunked(4).forEach { row ->
            Tiles {
                row.forEach { (icon, label, page) -> Tile(icon, label, Modifier.weight(1f), on = update && page == Page.Updates) { Ui.open(page) } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(16.dp))
        }
        SectionLabel("Battery views")
        Spacer(Modifier.height(10.dp))
        views.chunked(4).forEach { row ->
            Tiles {
                row.forEach { (icon, label, page) -> Tile(icon, label, Modifier.weight(1f)) { Ui.open(page) } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// =========================================================================================== New alarm
private enum class NewKind(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val charging: Boolean) {
    Level("Charge level", BIcons.Plug, true), Full("Full", BIcons.Battery, true), Low("Low", BIcons.TrendDown, false),
    Heat("Heat", BIcons.Thermo, false), Cold("Cold", BIcons.Thermo, false), Drain("Fast drain", BIcons.Gauge, false),
}

private fun startValue(k: NewKind, a: AlarmCfg): Double = when (k) {
    NewKind.Level -> a.level.toDouble(); NewKind.Full -> a.fullLevel.toDouble(); NewKind.Low -> a.low.toDouble()
    NewKind.Heat -> a.heatC.toDouble(); NewKind.Cold -> a.coldC.toDouble(); NewKind.Drain -> a.drainPctH
}

private fun range(k: NewKind): ClosedFloatingPointRange<Double> = when (k) {
    NewKind.Level -> 5.0..99.0; NewKind.Full -> 90.0..100.0; NewKind.Low -> 5.0..50.0
    NewKind.Heat -> 35.0..60.0; NewKind.Cold -> -10.0..15.0; NewKind.Drain -> 1.0..15.0
}

private fun valueText(k: NewKind, v: Double, tempF: Boolean): String = when (k) {
    NewKind.Level, NewKind.Full, NewKind.Low -> "${v.toInt()}%"
    NewKind.Heat, NewKind.Cold -> if (tempF) String.format(java.util.Locale.US, "%.0f°F", cToF(v)) else "${v.toInt()}°C"
    NewKind.Drain -> f1(v) + "% an hour"
}

private fun hint(k: NewKind): String = when (k) {
    NewKind.Level -> "Alert at this level while charging. It never stops charging."
    NewKind.Full -> "Alert when charging reaches this level."
    NewKind.Low -> "Alert when the battery falls to this level."
    NewKind.Heat -> "Alert when the battery gets this hot. Always sounds, even in quiet hours."
    NewKind.Cold -> "Alert when the battery gets this cold."
    NewKind.Drain -> "Alert when the screen is off and the battery uses more than this."
}

/** The centre button of the bottom bar: pick what to be told about, set the number, save. */
@Composable
fun NewAlarmSheet(onDismiss: () -> Unit) {
    val st = Hub.settings
    var kind by remember { mutableStateOf(NewKind.Level) }
    var v by remember(kind) { mutableDoubleStateOf(startValue(kind, st.alarms)) }
    val step = if (kind == NewKind.Drain) 0.5 else 1.0
    PebbleSheet(onDismiss) {
        PanelTitle("New alarm", "Pick what to be told about")
        NewKind.entries.chunked(3).forEach { row ->
            Tiles { row.forEach { k -> Tile(k.icon, k.label, Modifier.weight(1f), on = k == kind) { kind = k } } }
            Spacer(Modifier.height(12.dp))
        }
        PanelGroup {
            PanelControl("Alert at", kind.icon, hint(kind)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Stepper(valueText(kind, v, st.tempF), onMinus = { v = max(range(kind).start, v - step) }, onPlus = { v = minOf(range(kind).endInclusive, v + step) })
                }
            }
            PanelToggle("Sound", "Uses the alarm volume, shared by all alarms", st.alarms.volume > 0, BIcons.Volume) { on -> Hub.update { it.copy(alarms = it.alarms.copy(volume = if (on) 70 else 0)) } }
        }
        Spacer(Modifier.height(16.dp))
        BigButton("Save", Modifier.fillMaxWidth()) {
            Hub.update { s ->
                val a = s.alarms
                s.copy(alarms = when (kind) {
                    NewKind.Level -> a.copy(levelOn = true, level = v.toInt())
                    NewKind.Full -> a.copy(fullOn = true, fullLevel = v.toInt())
                    NewKind.Low -> a.copy(lowOn = true, low = v.toInt(), critical = minOf(a.critical, v.toInt() - 1).coerceAtLeast(1))
                    NewKind.Heat -> a.copy(heatOn = true, heatC = v.toInt())
                    NewKind.Cold -> a.copy(coldOn = true, coldC = v.toInt())
                    NewKind.Drain -> a.copy(drainOn = true, drainPctH = v)
                })
            }
            onDismiss()
        }
    }
}

// =========================================================================================== Design capacity
@Composable
fun DesignSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(Hub.settings.designMah.takeIf { it > 0 }?.toString() ?: "") }
    PebbleSheet(onDismiss) {
        PanelTitle("Design capacity", "The size your battery was made with")
        NumberField(text, { text = it }, "mAh")
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3000, 4000, 4500, 5000, 6000).forEach { n -> SmallButton(thousands(n), Modifier.weight(1f), primary = text == n.toString()) { text = n.toString() } }
        }
        SystemInfo.declaredMah(ctx)?.let { d -> PanelHint("Your phone says its battery is " + thousands(d) + " mAh."); SmallButton("Use " + thousands(d) + " mAh", Modifier.fillMaxWidth(), primary = text == d.toString()) { text = d.toString() } }
        PanelHint("Look for \"battery capacity\" in your phone's specs, for example 5 000 mAh. If a phone has two cells, enter the total and turn on Two-cell phone on the Health tab.")
        Spacer(Modifier.height(16.dp))
        val n = text.toIntOrNull() ?: 0
        BigButton("Save", Modifier.fillMaxWidth(), enabled = n in 1000..30_000) { Hub.setDesign(n); toast(ctx, "Saved"); onDismiss() }
    }
}

// =========================================================================================== Session summary
@Composable
fun SessionSheet(s: Session, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val st = Hub.settings
    val pts = remember(s, Hub.samples) {
        val w = Hub.samples.filter { it.t in s.start..max(s.end, s.start + 1) }
        val step = max(1, w.size / 160)
        w.filterIndexed { i, _ -> i % step == 0 || i == w.size - 1 }.map { it.t to it.level.toFloat() }
    }
    val title = if (s.isCharge) "Charge summary" else "Discharge summary"
    val sub = dayText(s.start) + " · " + clockText(s.start) + " to " + clockText(s.end) + if (s.open) " (running)" else ""
    val levels = if (s.isCharge) "${s.startLevel} → ${s.endLevel}%" else "${s.startLevel} → ${s.endLevel}%"
    PebbleSheet(onDismiss) {
        PanelTitle(title, sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox(if (s.isCharge) "Charged" else "Drained", levels, Modifier.weight(1f))
            StatBox(if (s.isCharge) "Added" else "Used", if (s.mAh != 0) thousands(abs(s.mAh)) + " mAh" else "–", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (s.isCharge) { StatBox("Average power", fmtW(s.avgW), Modifier.weight(1f)); StatBox("Hottest", fmtTemp(s.maxT10, st.tempF), Modifier.weight(1f)) }
            else { StatBox("Screen on", fmtDur(s.onMs), Modifier.weight(1f)); StatBox("Deep sleep", fmtDur(s.deepMs), Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(10.dp))
        if (pts.size >= 2) LineChart(pts, height = 120.dp, yLabel = { "${it.toInt()}%" }, xLabel = { clockText(it) })
        if (s.isCharge) Text(plugName(s.plug) + " · " + fmtDur(s.ms) + (if (s.score > 0) " · score ${s.score} (${scoreWord(s.score)})" else "") + (if (s.capEst > 0) " · capacity ≈ ${thousands(s.capEst)} mAh" else ""), fontSize = 12.sp, color = PB.Muted, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
        else Text(fmtDur(s.ms) + " on battery", fontSize = 12.sp, color = PB.Muted, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(16.dp))
        val save = rememberSaveFile("text/csv") { uri -> toast(ctx, if (Files.write(ctx, uri, Csv.sessions(listOf(s)).toByteArray())) "Saved" else "Could not save") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Share", Modifier.weight(1f)) { Files.shareText(ctx, title, shareText(s, st.tempF)) }
            BigButton("Export CSV", Modifier.weight(1f), primary = false) { save("pebble-session-" + s.start + ".csv") }
        }
    }
}

fun shareText(s: Session, tempF: Boolean): String = buildString {
    append(if (s.isCharge) "Charge" else "Discharge").append(": ").append(s.startLevel).append("% to ").append(s.endLevel).append("%\n")
    append(dateTimeText(s.start)).append(" to ").append(clockText(s.end)).append(" (").append(fmtDur(s.ms)).append(")\n")
    if (s.mAh != 0) append(thousands(abs(s.mAh))).append(" mAh\n")
    if (s.isCharge) { append("Average ").append(fmtW(s.avgW)).append(", hottest ").append(fmtTemp(s.maxT10, tempF)); if (s.score > 0) append(", score ").append(s.score); append('\n') }
    append("Pebble Battery")
}
