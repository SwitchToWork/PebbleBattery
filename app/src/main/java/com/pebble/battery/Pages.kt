package com.pebble.battery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

private fun alarms(f: (AlarmCfg) -> AlarmCfg) = Hub.update { it.copy(alarms = f(it.alarms)) }

// =========================================================================================== Temperature
private fun tempWord(tenthC: Int): String { val c = tenthC / 10.0; return when { c < 10 -> "Cold"; c <= 35 -> "Normal"; c <= 40 -> "Warm"; c <= 45 -> "Hot"; else -> "Very hot" } }

@Composable
fun TempPage(onBack: () -> Unit) {
    val st = Hub.settings; val c = Hub.cur
    var range by remember { mutableIntStateOf(1) }
    val span = longArrayOf(6 * HOUR, 24 * HOUR, 7 * DAY)[range]
    val window = remember(Hub.samples, range) { val cut = System.currentTimeMillis() - span; Hub.samples.filter { it.t >= cut } }
    val stats = remember(window) { UsageMath.temp(window) }
    fun shown(c: Double) = if (st.tempF) cToF(c) else c
    fun shownText(c: Double) = String.format(Locale.US, "%.1f", shown(c)) + if (st.tempF) "°F" else "°C"
    PageScaffold("Temperature", onBack) {
        SoftCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Right now")
                Text(c?.let { fmtTemp(it.tenthC, st.tempF) } ?: "–", fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                if (c != null) Row { Tag(tempWord(c.tenthC) + if (c.charging) " · charging" else "", if (c.tempC > 40) 2 else 0) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Lowest", stats?.let { shownText(it.min) } ?: "–", Modifier.weight(1f))
            StatBox("Average", stats?.let { shownText(it.avg) } ?: "–", Modifier.weight(1f))
            StatBox("Highest", stats?.let { shownText(it.max) } ?: "–", Modifier.weight(1f))
        }
        Section(listOf("Last 6 hours", "Last 24 hours", "Last 7 days")[range]) {
            Segmented(listOf("6 h", "24 h", "7 d"), range) { range = it }
            val step = max(1, window.size / 240)
            val pts = remember(window) { window.filterIndexed { i, _ -> i % step == 0 || i == window.size - 1 }.map { it.t to shown(it.tempC).toFloat() } }
            if (pts.size < 2) EmptyNote("The chart fills in as readings come in.")
            else {
                val lo = pts.minOf { it.second }; val hi = pts.maxOf { it.second }
                val yMin = floor((lo - 2f) / 5f) * 5f; val yMax = max(yMin + 10f, ceil((hi + 2f) / 5f) * 5f)
                LineChart(pts, height = 170.dp, yMin = yMin, yMax = yMax, yLabel = { it.toInt().toString() + "°" }, xLabel = { if (range == 2) dayText(it) else clockText(it) })
            }
            stats?.let { Fine("Peak " + shownText(it.max) + " at " + dateTimeText(it.maxAt) + ".") }
        }
        Section("Alarms") {
            PanelGroup {
                PanelToggle("High temperature", "Alert at ${tempShort(st.alarms.heatC, st.tempF)} or more. Always sounds, even in quiet hours.", st.alarms.heatOn, BIcons.Thermo) { v -> alarms { it.copy(heatOn = v) } }
                PanelToggle("Low temperature", "Alert at ${tempShort(st.alarms.coldC, st.tempF)} or less.", st.alarms.coldOn, BIcons.Thermo) { v -> alarms { it.copy(coldOn = v) } }
            }
            PanelHint("Change the temperatures on the Alarms page.")
        }
        PanelGroup {
            PanelToggle("Show in Fahrenheit", null, st.tempF, BIcons.Thermo) { v -> Hub.update { it.copy(tempF = v) } }
        }
    }
}

private fun tempShort(c: Int, f: Boolean) = if (f) String.format(Locale.US, "%.0f°F", cToF(c.toDouble())) else "$c°C"

// =========================================================================================== Alarms
@Composable
private fun AlertBlock(title: String, sub: String, icon: ImageVector, on: Boolean, onToggle: (Boolean) -> Unit, value: String, onMinus: () -> Unit, onPlus: () -> Unit, label: String = "Alert at") {
    PanelToggle(title, sub, on, icon, onToggle)
    AnimatedVisibility(on) { PanelRow(label, trailing = { Stepper(value, onMinus, onPlus) }) }
}

@Composable
fun AlarmsPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val st = Hub.settings; val a = st.alarms
    PageScaffold("Alarms", onBack, actions = { IconPill(BIcons.Plus, "New alarm") { Ui.sheet = Sheet.NewAlarm } }) {
        Section("Battery alerts") {
            PanelGroup {
                AlertBlock("Charge level", "Alert at ${a.level}% while charging. Does not stop charging.", BIcons.Plug, a.levelOn, { v -> alarms { it.copy(levelOn = v) } }, "${a.level}%", { alarms { it.copy(level = max(5, it.level - 5)) } }, { alarms { it.copy(level = min(95, it.level + 5)) } })
                AlertBlock("Fully charged", "Alert at ${a.fullLevel}%", BIcons.Battery, a.fullOn, { v -> alarms { it.copy(fullOn = v) } }, "${a.fullLevel}%", { alarms { it.copy(fullLevel = max(90, it.fullLevel - 1)) } }, { alarms { it.copy(fullLevel = min(100, it.fullLevel + 1)) } })
                AlertBlock("Low battery", "Alert at ${a.low}% and again at ${a.critical}%", BIcons.TrendDown, a.lowOn, { v -> alarms { it.copy(lowOn = v) } }, "${a.low}%", { alarms { it.copy(low = max(a.critical + 1, it.low - 5)) } }, { alarms { it.copy(low = min(50, it.low + 5)) } })
                AnimatedVisibility(a.lowOn) { PanelRow("Alert again at", trailing = { Stepper("${a.critical}%", { alarms { it.copy(critical = max(1, it.critical - 1)) } }, { alarms { it.copy(critical = min(it.low - 1, it.critical + 1)) } }) }) }
                AlertBlock("High temperature", "Alert at ${tempShort(a.heatC, st.tempF)}. Always sounds.", BIcons.Thermo, a.heatOn, { v -> alarms { it.copy(heatOn = v) } }, tempShort(a.heatC, st.tempF), { alarms { it.copy(heatC = max(35, it.heatC - 1)) } }, { alarms { it.copy(heatC = min(60, it.heatC + 1)) } })
                AlertBlock("Low temperature", "Alert at ${tempShort(a.coldC, st.tempF)} or less", BIcons.Thermo, a.coldOn, { v -> alarms { it.copy(coldOn = v) } }, tempShort(a.coldC, st.tempF), { alarms { it.copy(coldC = max(-10, it.coldC - 1)) } }, { alarms { it.copy(coldC = min(15, it.coldC + 1)) } })
                AlertBlock("Fast drain", "Alert when the screen is off and it uses over ${f1(a.drainPctH)}% an hour", BIcons.Gauge, a.drainOn, { v -> alarms { it.copy(drainOn = v) } }, f1(a.drainPctH) + "%", { alarms { it.copy(drainPctH = max(1.0, it.drainPctH - 0.5)) } }, { alarms { it.copy(drainPctH = min(15.0, it.drainPctH + 0.5)) } }, "Over")
            }
        }
        Section("Sound and quiet hours") {
            var vol by remember { mutableFloatStateOf(a.volume.toFloat()) }
            PanelGroup {
                PanelControl("Alarm volume", BIcons.Volume) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Slider(vol, { vol = it }, Modifier.weight(1f), valueRange = 0f..100f, onValueChangeFinished = { alarms { it.copy(volume = vol.toInt()) } }, colors = SliderDefaults.colors(thumbColor = PB.Blue, activeTrackColor = PB.Blue, inactiveTrackColor = PB.Seg))
                        SmallButton("Test", primary = false) { AlarmPlayer.play(ctx, vol.toInt(), a.vibrate) }
                    }
                }
                PanelToggle("Quiet hours", "${hourText(a.qFrom)} to ${hourText(a.qTo)}, alerts stay silent", a.quietOn, BIcons.Moon) { v -> alarms { it.copy(quietOn = v) } }
                AnimatedVisibility(a.quietOn) {
                    Column {
                        PanelRow("From", trailing = { Stepper(hourText(a.qFrom), { alarms { it.copy(qFrom = (it.qFrom + 23) % 24) } }, { alarms { it.copy(qFrom = (it.qFrom + 1) % 24) } }) })
                        PanelRow("To", trailing = { Stepper(hourText(a.qTo), { alarms { it.copy(qTo = (it.qTo + 23) % 24) } }, { alarms { it.copy(qTo = (it.qTo + 1) % 24) } }) })
                    }
                }
                PanelToggle("Vibrate", null, a.vibrate, BIcons.Phone) { v -> alarms { it.copy(vibrate = v) } }
            }
        }
        Section("Status bar number") {
            WideSegmented(listOf("Off", "Level", "Temp", "Both"), st.statusIcon) { i -> Hub.update { it.copy(statusIcon = i) } }
            Fine("Shows the number in the status bar, so you can check without opening the app. \"Both\" alternates between level and temperature.")
        }
        Section("Notes") {
            PanelGroup {
                PanelToggle("Charge summary", "A note when you unplug: what the charge added and how it went.", st.summaryNote, BIcons.Charging) { v -> Hub.update { it.copy(summaryNote = v) } }
                PanelToggle("Overnight report", "\"You lost 4% overnight\" when you pick the phone up after 3 hours or more.", st.overnightNote, BIcons.Moon) { v -> Hub.update { it.copy(overnightNote = v) } }
            }
        }
        Section("Recent alerts") {
            val log = remember(Hub.alarmLog) { Hub.alarmLog.sortedByDescending { it.t }.take(10) }
            if (log.isEmpty()) EmptyNote("Nothing has fired yet.")
            else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                log.forEach { e ->
                    Column {
                        Row { Text(e.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink, modifier = Modifier.weight(1f)); Text(dateTimeText(e.t), fontSize = 11.sp, color = PB.Muted) }
                        Text(e.body, fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp)
                    }
                }
            }
            PanelGroup { PanelRow("Send a test alert", BIcons.Play, "See and hear what a low battery alert looks like", subLines = 2, onClick = { Hub.testAlarm(AlarmKind.Low) }) }
        }
    }
}

// =========================================================================================== History
private fun dayLabel(t: Long, now: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val today = c.timeInMillis
    return when { t >= today -> "Today"; t >= today - DAY -> "Yesterday"; else -> dayText(t) }
}

@Composable
fun HistoryPage(onBack: () -> Unit) {
    val ctx = LocalContext.current; val st = Hub.settings
    val scope = rememberCoroutineScope()
    val save = rememberSaveFile("text/csv") { uri -> saveAsync(scope, ctx, uri) { Hub.csvSessions().toByteArray() } }
    var tab by remember { mutableIntStateOf(Ui.historyTab) }
    val kind = if (tab == 0) KIND_CHARGE else KIND_DISCHARGE
    val list = remember(Hub.sessions, Hub.open, kind) { (Hub.sessions + listOfNotNull(Hub.open)).filter { it.kind == kind }.sortedByDescending { it.start }.take(120) }
    val now = System.currentTimeMillis()
    PageScaffold("History", onBack, actions = { IconPill(BIcons.Download, "Export CSV") { save("pebble-sessions.csv") } }) {
        Segmented(listOf("Charging", "Discharging"), tab) { tab = it; Ui.historyTab = it }
        if (list.isEmpty()) EmptyNote(if (tab == 0) "Charges show up here once the app has watched one." else "Discharges show up here after the phone has run on battery for a while.")
        var lastDay = ""
        list.forEach { s ->
            val d = dayLabel(s.start, now)
            if (d != lastDay) { lastDay = d; SectionLabel(d) }
            SessionRow(s, st.tempF)
        }
        if (list.size >= 120) Fine("Showing the latest 120. Export the CSV for everything.")
    }
}

@Composable
private fun SessionRow(s: Session, tempF: Boolean) {
    SoftCard(Modifier.fillMaxWidth().bouncy { Ui.sheet = Sheet.Detail(s) }, radius = 24.dp) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(PB.Soft), contentAlignment = Alignment.Center) { Icon(if (s.isCharge) BIcons.Plug else BIcons.Battery, null, Modifier.size(22.dp), PB.Blue) }
            Column(Modifier.weight(1f)) {
                Text("${s.startLevel}% → " + (if (s.open) "now" else "${s.endLevel}%") + if (s.isCharge) "" else ", on battery", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink, style = Pnum)
                val parts = ArrayList<String>()
                if (s.isCharge) parts.add(plugShort(s.plug))
                parts.add(fmtDur(s.ms))
                if (s.mAh != 0) parts.add((if (s.isCharge) "+" else "-") + thousands(abs(s.mAh)) + " mAh")
                if (s.isCharge && s.maxT10 > 0) parts.add(fmtTemp(s.maxT10, tempF))
                Text(parts.joinToString(" · "), fontSize = 12.sp, color = PB.Muted, maxLines = 1, style = Pnum)
            }
            if (s.isCharge && s.score > 0) Column(horizontalAlignment = Alignment.End) {
                Text(s.score.toString(), fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = if (s.score >= 60) PB.Blue else PB.Warn, style = Pnum)
                Text("score", fontSize = 11.sp, color = PB.Muted)
            }
        }
    }
}

// =========================================================================================== Reports
@Composable
fun ReportsPage(onBack: () -> Unit) {
    val ctx = LocalContext.current; val st = Hub.settings
    val scope = rememberCoroutineScope()
    val r = remember(Hub.samples, Hub.sessions) { Hub.report(7) }
    val bins = remember(Hub.samples) { HourMath.bins(Hub.samples, System.currentTimeMillis() - 7 * DAY, System.currentTimeMillis(), HourMath.DAY).takeLast(7) }
    var pick by remember { mutableIntStateOf(-1) }
    val savePdf = rememberSaveFile("application/pdf") { uri -> saveAsync(scope, ctx, uri) { ByteArrayOutputStream().also { PdfReport.write(it, r, st.tempF) }.toByteArray() } }
    val saveSessions = rememberSaveFile("text/csv") { uri -> saveAsync(scope, ctx, uri) { Hub.csvSessions().toByteArray() } }
    val saveReadings = rememberSaveFile("text/csv") { uri -> saveAsync(scope, ctx, uri) { Hub.csvSamples().toByteArray() } }
    val fmt = java.text.SimpleDateFormat("d MMM", Locale.getDefault())
    PageScaffold("Reports", onBack) {
        Text(fmt.format(java.util.Date(r.from)) + " to " + fmt.format(java.util.Date(r.to)), fontSize = 13.sp, color = PB.Muted)
        Section("This week") {
            val days = 7.0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox("Screen on / day", fmtDur((r.screenOnMs / days).toLong()), Modifier.weight(1f)); StatBox("Charges", r.sessions.count { it.isCharge }.toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox("Full cycles", f1(r.cycles), Modifier.weight(1f)); StatBox("Hottest", r.temp?.let { fmtTemp((it.max * 10).toInt(), st.tempF) } ?: "–", Modifier.weight(1f))
            }
            if (r.avgDrainPctH > 0) Fine("Average drain on battery: ${f1(r.avgDrainPctH)}% an hour. Screen off ${fmtDur(r.screenOffMs)}, deep sleep ${fmtDur(r.deepMs)}.")
        }
        Section("Screen on, per day") {
            if (bins.none { it.onMs > 0 }) EmptyNote("Fills in as the week goes on.")
            else {
                val labels = bins.map { java.text.SimpleDateFormat("EEEEE", Locale.getDefault()).format(java.util.Date(it.start)) }
                BarChart(bins.map { it.onMs / HOUR.toFloat() }, labels, height = 120.dp, selected = pick.takeIf { it in bins.indices }, onPick = { pick = it })
                bins.getOrNull(pick)?.let { b ->
                    val charges = r.sessions.count { it.isCharge && it.start >= b.start && it.start < b.start + DAY }
                    DetailBox(java.text.SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(java.util.Date(b.start))) {
                        DetailRow("Screen on", fmtDur(b.onMs), true); DetailRow("Drained", f1(b.usedPct) + "%"); DetailRow("Charges", charges.toString())
                    }
                }
                Fine("Tap a bar for that day.")
            }
        }
        Section("Overnight") {
            val o = Hub.overnight
            if (o == null) EmptyNote("Leave the phone alone for 3 hours or more with the screen off, and last night's drain shows up here.")
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(f1(o.pctPerH) + "% an hour", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                    Fine("${o.startLevel - o.endLevel}% over ${fmtDur(o.to - o.from)}. Deep sleep ${(o.deepShare * 100).toInt()}% of the time. " + if (o.pctPerH <= 1.0) "That is normal." else if (o.pctPerH <= 2.5) "A little high." else "That is high: check the Usage tab and Wakelocks.")
                }
                Box(Modifier.size(52.dp).clip(CircleShape).background(PB.Soft), contentAlignment = Alignment.Center) { Icon(BIcons.Moon, null, Modifier.size(26.dp), PB.Blue) }
            }
        }
        Section("Take it with you") {
            PanelGroup {
                PanelRow("PDF report", BIcons.File, "Weekly summary and charts", subLines = 1, trailing = { Chev() }, onClick = { savePdf("pebble-report.pdf") })
                PanelRow("Sessions as CSV", BIcons.Download, "Every charge and discharge", subLines = 1, trailing = { Chev() }, onClick = { saveSessions("pebble-sessions.csv") })
                PanelRow("Readings as CSV", BIcons.Download, "Every stored reading", subLines = 1, trailing = { Chev() }, onClick = { saveReadings("pebble-readings.csv") })
                PanelRow("Encrypted backup", BIcons.Lock, "Protected with your passphrase", subLines = 1, trailing = { Chev() }, onClick = { Ui.open(Page.Backup) })
            }
        }
    }
}
