package com.pebble.battery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

/*
 * The four tabs: Home, Charging, Health, Usage. Each one reads Hub (the one place that holds the live state) and draws it with the zip's components.
 */

@Composable
fun TabColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
)

private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

private fun startOfToday(): Long = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

private fun stateWord(c: Sample?): String = when {
    c == null -> "Waiting"
    c.status == STATUS_FULL && c.plugged -> "Full"
    c.plugged && (c.charging || c.mA > 0) -> "Charging"
    c.plugged -> "Plugged in"
    else -> "On battery"
}

/** The level over the last [spanMs], thinned to about [limit] points so the chart stays light. */
private fun levelPoints(samples: List<Sample>, spanMs: Long, limit: Int = 240): List<Pair<Long, Float>> {
    val cut = System.currentTimeMillis() - spanMs
    val w = samples.filter { it.t >= cut }
    val step = max(1, w.size / limit)
    return w.filterIndexed { i, _ -> i % step == 0 || i == w.size - 1 }.map { it.t to it.level.toFloat() }
}

/** How much of the phone's battery is left, in mAh: from the charge counter when there is one, otherwise from the level and the best-known capacity. */
private fun remainingMah(c: Sample): Int? {
    if (c.uah > 0) return (c.uah / 1000).toInt()
    val cap = Hub.health.capMah.takeIf { it > 0 } ?: Hub.settings.designMah.takeIf { it > 0 } ?: return null
    return cap * c.level / 100
}

// =========================================================================================== Home
@Composable
fun HomeTab() {
    val c = Hub.cur
    val st = Hub.settings
    var grace by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(2500); grace = true }
    TabColumn {
        ScreenHeader(java.text.SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(java.util.Date()), "Battery") {
            IconPill(PmIcons.Gear, "Menu") { Ui.sheet = Sheet.Menu }
        }
        UpdateBanner(onOpen = { Ui.open(Page.Updates) })
        if (grace && !Hub.running && st.setupDone) NoticeCard("Recording is off", "Pebble Battery is not watching the battery right now, so history and alarms are paused.", "Turn on") { Hub.startMonitor() }
        val now = Hub.cur?.t ?: System.currentTimeMillis()
        val cov = remember(Hub.samples, now / 60_000L) { Coverage.of(Hub.samples, now - DAY, now) }
        if (st.setupDone && cov.gapMs >= 30 * 60_000L) NoticeCard("The app was stopped for a while", KeepAlive.summary(cov), "Fix this") { Ui.sheet = Sheet.Background }
        if (Hub.twoCellSuspect) NoticeCard("Is this a two-cell phone?", "The battery's counter reports about half of the ${thousands(st.designMah)} mAh your phone declares. Phones with two cells often report only one, which makes mAh, mA, watts and health all read about half. If that fits your phone, switch this on and new readings are doubled (history saved before stays as it was). It can be switched off again under Health.", "Double the readings") { Hub.update { it.copy(calib = it.calib.copy(twoCell = true)) } }
        if (st.designMah == 0) NoticeCard("Tell it your battery's size", "The size in mAh is printed in your phone's specs. With it, health and time estimates are in real numbers.", "Enter it") { Ui.sheet = Sheet.Design }
        Hero(c)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Temperature", c?.let { fmtTemp(it.tenthC, st.tempF) } ?: "–", Modifier.weight(1f), onClick = { Ui.open(Page.Temp) })
            StatBox("Voltage", c?.let { f2(it.mV / 1000.0) + " V" } ?: "–", Modifier.weight(1f))
            StatBox("Remaining mAh", c?.let { remainingMah(it) }?.let { thousands(it) } ?: "–", Modifier.weight(1f))
        }
        HealthGlance()
        WindowCard()
        LevelChartCard()
        MoreHomeCards()
    }
}

@Composable
private fun Hero(c: Sample?) {
    val st = Hub.settings
    SoftCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            BigRing((c?.level ?: 0) / 100f, 136.dp, stroke = 10.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(c?.level?.toString() ?: "–", fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                        Text("%", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = PB.Muted, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Text(stateWord(c), fontSize = 12.sp, color = PB.Muted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    c == null -> Text("Waiting for the first reading…", fontSize = 14.sp, color = PB.Muted)
                    c.plugged && c.status == STATUS_FULL -> {
                        Tag("Full", 0, BIcons.Charging)
                        Text("Fully charged", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
                        Text("Unplug it when you like.", fontSize = 12.sp, color = PB.Muted)
                    }
                    c.plugged -> {
                        Tag(speedLabel(c.watts, c.plug), 0, BIcons.Bolt)
                        Text(fmtW(c.watts), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                        Text("${fmtMa(c.mA)} · ${f2(c.mV / 1000.0)} V", fontSize = 12.sp, color = PB.Muted, style = Pnum)
                        Hub.ttf?.let { t ->
                            Column {
                                Text(fmtMin(t.offMin) + " to full", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                                t.onMin?.let { Text(fmtMin(it) + " with the screen on", fontSize = 12.sp, color = PB.Muted) }
                            }
                        }
                    }
                    else -> {
                        Tag("On battery", 1, BIcons.Battery)
                        val d = Hub.drain
                        if (d != null) {
                            Text(f1(d.pctPerH) + "% an hour", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                            Text("Average over the last 24 h", fontSize = 11.sp, color = PB.Muted)
                            d.minLeft?.let { Text("About " + fmtMin(it) + " left", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink) }
                            Text("Active (screen on): " + (if (d.onPctPerH >= 0.05) f1(d.onPctPerH) + "% an hour" + (if (d.onMa > 0) " · ~${d.onMa} mA" else "") else "measuring…"), fontSize = 12.sp, color = PB.Muted, style = Pnum)
                            Text("Idle (screen off): " + (if (d.offPctPerH >= 0.05) f1(d.offPctPerH) + "% an hour" + (if (d.offMa > 0) " · ~${d.offMa} mA" else "") else "measuring…"), fontSize = 12.sp, color = PB.Muted, style = Pnum)
                            RateCalc.basis(d).takeIf { it.isNotEmpty() }?.let { Text("Active and idle: $it", fontSize = 11.sp, color = PB.Muted) }
                        } else {
                            Text("Measuring…", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
                            Text("The drain rate shows up after about 15 minutes on battery. Now ${fmtMa(c.mA)}.", fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthGlance() {
    val h = Hub.health; val st = Hub.settings
    SoftCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            SectionLabel("Battery health")
            PanelGroup {
                if (h.percent > 0) PanelRow("${h.percent}% · ${healthWord(h.percent)}", BIcons.Heart, "${thousands(h.capMah)} of ${thousands(st.designMah)} mAh · ${Hub.cycles} cycles", subLines = 1, trailing = { Chev() }, onClick = { Ui.tab = 2 })
                else PanelRow("Still learning", BIcons.Heart, if (st.designMah == 0) "Enter your battery's size to start" else "A few charges of 30% or more are needed", subLines = 2, trailing = { Chev() }, onClick = { Ui.tab = 2 })
            }
        }
    }
}

@Composable
private fun WindowCard() {
    val open = Hub.liveSession
    val unplugged = open != null && !open.isCharge
    val from = if (unplugged) open!!.start else startOfToday()
    // the same live figures the notification shows: worked out every second while the screen is on
    val sp = if (unplugged) Hub.since else Hub.today
    Section(if (unplugged) "Since you unplugged at " + clockText(from) else "Today") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Screen on", fmtDurS(sp.onMs), Modifier.weight(1f)); StatBox("Screen off", fmtDurS(sp.offMs), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Deep sleep", fmtDurS(sp.deepMs), Modifier.weight(1f)); StatBox("Awake", fmtDurS(sp.awakeMs), Modifier.weight(1f))
        }
        val lost = sp.startLevel - sp.endLevel; val mah = (sp.onMah + sp.offMah).toInt()
        if (sp.spanMs >= 10 * 60_000L && lost > 0) Fine("Drained $lost%" + (if (mah > 0) " (${thousands(mah)} mAh)" else "") + " in " + fmtDur(sp.spanMs) + (if (unplugged) " since you unplugged." else " today."))
        else Fine("Not enough time on battery yet to say how much was used.")
    }
}

@Composable
private fun LevelChartCard() {
    var range by remember { mutableIntStateOf(1) }
    val spans = longArrayOf(6 * HOUR, 24 * HOUR, 7 * DAY)
    val pts = remember(Hub.samples, range) { levelPoints(Hub.samples, spans[range]) }
    Section("Battery level") {
        Segmented(listOf("6 h", "24 h", "7 d"), range) { range = it }
        if (pts.size < 2) EmptyNote("The chart fills in as readings come in. Keep the app's recording on.")
        else LineChart(pts, height = 160.dp, yLabel = { "${it.toInt()}%" }, xLabel = { if (range == 2) dayText(it) else clockText(it) })
    }
}

// =========================================================================================== Charging
@Composable
fun ChargingTab() {
    val c = Hub.cur; val st = Hub.settings
    TabColumn {
        ScreenHeader(if (c != null && c.plugged) plugName(c.plug) else "Not plugged in", "Charging") {
            IconPill(BIcons.History, "Charging history") { Ui.historyTab = 0; Ui.open(Page.History) }
        }
        SoftCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel(if (c != null && c.plugged) "Charging current" else "Current draw")
                Text(c?.let { fmtMa(it.mA) } ?: "–", fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (c != null && c.plugged) { Tag(speedLabel(c.watts, c.plug), 0, BIcons.Bolt); Tag(plugName(c.plug), 1) } else Tag("On battery", 1, BIcons.Battery)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Power", c?.let { fmtW(it.watts) } ?: "–", Modifier.weight(1f))
            StatBox("Voltage", c?.let { f2(it.mV / 1000.0) + " V" } ?: "–", Modifier.weight(1f))
            StatBox("Battery temp", c?.let { fmtTemp(it.tenthC, st.tempF) } ?: "–", Modifier.weight(1f))
        }
        CurrentChartCard(c)
        TimeToFullCard(c)
        ChargeScoreCard()
        CompareChargersCard()
    }
}

@Composable
private fun CurrentChartCard(c: Sample?) {
    var mode by remember { mutableIntStateOf(0) }
    val open = Hub.liveSession
    val session = remember(Hub.samples, open?.start, open?.kind) {
        if (open != null && open.isCharge) Hub.samples.filter { it.t >= open.start }.let { w -> val step = max(1, w.size / 200); w.filterIndexed { i, _ -> i % step == 0 || i == w.size - 1 }.map { it.t to it.mA.toFloat() } } else emptyList()
    }
    val pts = if (mode == 0) Hub.live else session      // one point a second while the screen is on
    Section("Current, " + if (mode == 0) "last 10 minutes" else "this charge") {
        Segmented(listOf("Live", "This charge"), mode) { mode = it }
        if (pts.size < 2) EmptyNote(if (mode == 1) "Plug in to see this charge's current." else "Readings appear here as they come in.")
        else {
            val hi = pts.maxOf { it.second }; val lo = pts.minOf { it.second }
            val yMax = max(500f, ceil(max(hi, 0f) / 500f) * 500f); val yMin = if (lo < 0) -ceil(-lo / 500f) * 500f else 0f
            LineChart(pts, height = 150.dp, yMin = yMin, yMax = yMax, yLabel = { if (it == 0f) "0" else String.format(Locale.US, "%.1f A", it / 1000f) }, xLabel = { clockText(it) })
        }
        Fine("Charging current is read from the battery gauge. Many phones report it in steps, so small dips are normal.")
    }
}

@Composable
private fun TimeToFullCard(c: Sample?) {
    val t = Hub.ttf
    Section("Time to full") {
        if (c == null || !c.plugged || t == null) EmptyNote(if (c != null && c.plugged) "Worked out once the charge has a few minutes behind it." else "Plug in a charger and the estimate shows up here.")
        else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox("Screen off", fmtMin(t.offMin), Modifier.weight(1f)); StatBox("Screen on", t.onMin?.let { fmtMin(it) } ?: "–", Modifier.weight(1f))
            }
            Fine("Worked out from the real charge curve, so it slows down after 80%.")
        }
    }
}

@Composable
private fun ChargeScoreCard() {
    val st = Hub.settings
    val s = Hub.liveSession?.takeIf { it.isCharge } ?: Hub.sessionsOf(KIND_CHARGE).lastOrNull()
    Section("Charge score") {
        if (s == null || s.score <= 0) EmptyNote("The score appears once a charge has run for a few minutes.")
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            BigRing(s.score / 100f, 96.dp, stroke = 9.dp) { Text(s.score.toString(), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(scoreWord(s.score), fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
                Fine("Average ${fmtW(s.avgW)}, peaked at ${fmtTemp(s.maxT10, st.tempF)}. Speed counts 45%, heat 35% and steadiness 20%.")
            }
        }
    }
}

private data class ChargerRow(val plug: Int, val avgW: Double, val score: Int, val n: Int)

@Composable
private fun CompareChargersCard() {
    val rows = remember(Hub.sessions) {
        Hub.sessionsOf(KIND_CHARGE).filter { it.avgW > 0 }.takeLast(16).groupBy { it.plug }
            .map { (p, l) -> ChargerRow(p, l.map { it.avgW }.average(), l.filter { it.score > 0 }.map { it.score }.average().let { if (it.isNaN()) 0 else it.toInt() }, l.size) }
            .sortedByDescending { it.avgW }
    }
    Section("Compare chargers") {
        if (rows.isEmpty()) EmptyNote("After a few charges, each kind of charger is ranked here.")
        else {
            val top = rows.maxOf { it.avgW }
            rows.forEach { r ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row { Text(plugName(r.plug), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink, modifier = Modifier.weight(1f)); Text(fmtW(r.avgW) + (if (r.score > 0) " · ${r.score}" else ""), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink, style = Pnum) }
                    SplitBar(listOf((r.avgW / top).toFloat() to PB.Blue, (1 - r.avgW / top).toFloat().coerceAtLeast(0f) to PB.Seg), height = 8.dp)
                }
            }
            Fine("Average power per kind of charger over your last 16 charges.")
        }
    }
}

// =========================================================================================== Health
@Composable
fun HealthTab() {
    val h = Hub.health; val st = Hub.settings
    TabColumn {
        ScreenHeader("Estimated from your charging", "Health") { IconPill(PmIcons.Refresh, "Recalculate") { Hub.recalc() } }
        SoftCard(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                BigRing(h.percent / 100f, 148.dp, stroke = 11.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(if (h.percent > 0) h.percent.toString() else "–", fontSize = 42.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                            if (h.percent > 0) Text("%", fontSize = 18.sp, color = PB.Muted, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 6.dp))
                        }
                        Text(healthWord(h.percent), fontSize = 12.sp, color = PB.Muted)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel("Estimated capacity")
                    Text(if (h.capMah > 0) thousands(h.capMah) + " mAh" else "–", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                    Text(if (st.designMah > 0) "Design ${thousands(st.designMah)} mAh" else "Design size not set", fontSize = 12.sp, color = PB.Muted)
                    Tag(h.confidence.label, if (h.confidence == Confidence.High) 0 else 1, if (h.confidence == Confidence.High) PmIcons.Check else null)
                }
            }
        }
        if (Hub.twoCellSuspect) NoticeCard("Is this a two-cell phone?", "The battery's counter reports about half of the ${thousands(st.designMah)} mAh your phone declares. Phones with two cells often report only one, which makes mAh, mA, watts and health all read about half. If that fits your phone, switch this on and new readings are doubled (history saved before stays as it was). It can be switched off again under Health.", "Double the readings") { Hub.update { it.copy(calib = it.calib.copy(twoCell = true)) } }
        if (st.designMah == 0) NoticeCard("Enter your battery's design size", "Health is the estimated capacity divided by the size the battery was made with. You can find it in your phone's specs.", "Enter it") { Ui.sheet = Sheet.Design }
        val lost = if (h.capMah > 0 && st.designMah > h.capMah) st.designMah - h.capMah else 0
        val wear = HealthEst.wearPerCycle(st.designMah, h.capMah, Hub.cycles)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox(if (Hub.cyclesReported) "Cycles" else "Cycles (est.)", Hub.cycles.toString(), Modifier.weight(1f))
            StatBox("Capacity lost mAh", if (h.capMah > 0) thousands(lost) else "–", Modifier.weight(1f))
            StatBox("Wear / cycle mAh", if (wear > 0) f1(wear) else "–", Modifier.weight(1f))
        }
        MonthsCard()
        HowCard()
    }
}

@Composable
private fun MonthsCard() {
    val st = Hub.settings
    val months = remember(Hub.sessions, st.designMah) { HealthEst.byMonth(Hub.sessions, st.designMah) }
    var pick by remember { mutableIntStateOf(-1) }
    Section("Health over time") {
        if (months.size < 2) EmptyNote("One reading per month. The bars appear after your second month of charging.")
        else {
            val shown = months.takeLast(12)
            val vals = shown.map { it.second.toFloat() }
            val labels = shown.map { java.time.Month.of(it.first % 100).getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()) }
            BarChart(vals, labels, height = 130.dp, selected = pick.takeIf { it in shown.indices } ?: shown.lastIndex, floor = (vals.min() - 10f).coerceAtLeast(0f), onPick = { pick = it })
            val i = pick.takeIf { it in shown.indices } ?: shown.lastIndex
            val (key, pct) = shown[i]
            DetailBox(java.time.Month.of(key % 100).getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) + " " + key / 100) {
                DetailRow("Health", "$pct%", true)
                DetailRow("Capacity", thousands(st.designMah * pct / 100) + " mAh")
            }
            Fine("Tap a bar for that month.")
        }
    }
}

@Composable
private fun HowCard() {
    val st = Hub.settings
    SoftCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            SectionLabel("How it is estimated")
            PanelGroup {
                PanelRow("Method", BIcons.Gauge, "Charge counter against level change, over charges that cover 30% or more", subLines = 3)
                PanelToggle("Two-cell phone", "Doubles the readings. Turn on if the estimate is about half of what it should be.", st.calib.twoCell, BIcons.Battery) { v -> Hub.update { it.copy(calib = it.calib.copy(twoCell = v)) } }
                PanelRow("Design capacity", BIcons.Battery, if (st.designMah > 0) thousands(st.designMah) + " mAh" else "Not set", subLines = 1, trailing = { Chev() }, onClick = { Ui.sheet = Sheet.Design })
            }
            PanelHint("Gets better after every charge that covers a wide range. A phone that only ever charges from 70% to 100% cannot be measured well.")
        }
    }
}

// =========================================================================================== Usage
private data class Win(val label: String, val from: Long, val to: Long, val daily: Boolean)

@Composable
fun UsageTab() {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    LaunchedEffect(tick) { Hub.refreshUsageAccess(); Hub.refreshApps() }
    var mode by remember { mutableIntStateOf(0) }
    val now = Hub.cur?.t ?: System.currentTimeMillis()
    val lastDis = Hub.liveSession?.takeIf { !it.isCharge } ?: Hub.sessionsOf(KIND_DISCHARGE).lastOrNull()
    val win = when {
        mode == 0 && lastDis != null -> Win(clockText(lastDis.start) + " to " + clockText(if (lastDis.open) now else lastDis.end), lastDis.start, if (lastDis.open) now + 60_000L else lastDis.end, false)
        mode == 0 -> Win("No discharge recorded yet", now - 6 * HOUR, now + 60_000L, false)
        mode == 1 -> Win("Last 24 hours", now - DAY, now + 60_000L, false)
        else -> Win("Last 7 days", now - 7 * DAY, now + 60_000L, true)
    }
    val sp = remember(Hub.samples, win.from, win.to) { UsageMath.split(Hub.samples.filter { it.t in win.from..win.to }, win.from, win.to) }
    val bins = remember(Hub.samples, win.from, win.to) {
        val b = HourMath.bins(Hub.samples, win.from, win.to, if (win.daily) HourMath.DAY else HourMath.HOUR)
        if (win.daily) b else b.takeLast(24)
    }
    var pick by remember { mutableIntStateOf(-1) }
    TabColumn {
        ScreenHeader(win.label, "Usage") { IconPill(PmIcons.Refresh, "Refresh") { Hub.refreshApps() } }
        Segmented(listOf("Last discharge", "24 h", "7 d"), mode) { mode = it; pick = -1 }
        Section("Where the " + (if (sp.spanMs > 0) fmtDur(sp.spanMs) else "time") + " went") {
            SplitBar(listOf(sp.onMs.toFloat() to PB.Blue, sp.awakeMs.toFloat() to PB.Warn, sp.deepMs.toFloat() to PB.Seg))
            Legend(listOf("Screen on" to PB.Blue, "Awake" to PB.Warn, "Deep sleep" to PB.Seg))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatBox("Screen on", fmtDur(sp.onMs), Modifier.weight(1f)); StatBox("Screen off", fmtDur(sp.offMs), Modifier.weight(1f)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatBox("Deep sleep", fmtDur(sp.deepMs), Modifier.weight(1f)); StatBox("Awake", fmtDur(sp.awakeMs), Modifier.weight(1f)) }
        }
        Section(if (win.daily) "Drain per day" else "Drain per hour") {
            if (bins.none { it.usedPct > 0 }) EmptyNote("Nothing used on battery in this window yet.")
            else {
                val cal = Calendar.getInstance()
                val labels = bins.mapIndexed { i, b -> cal.timeInMillis = b.start; if (win.daily) java.text.SimpleDateFormat("EEEEE", Locale.getDefault()).format(java.util.Date(b.start)) else if (i % 2 == 0) cal.get(Calendar.HOUR_OF_DAY).toString() else "" }
                BarChart(bins.map { it.usedPct.toFloat() }, labels, height = 110.dp, selected = pick.takeIf { it in bins.indices }, onPick = { pick = it })
                bins.getOrNull(pick)?.let { b ->
                    DetailBox(if (win.daily) dayText(b.start) else clockText(b.start) + " – " + clockText(b.start + HOUR)) {
                        DetailRow("Used", f1(b.usedPct) + "%", true)
                        DetailRow("Screen on", fmtDur(b.onMs))
                    }
                }
            }
        }
        AppsCard(ctx)
    }
}

@Composable
private fun AppsCard(ctx: android.content.Context) {
    Section("Apps today, estimated") {
        when {
            !Hub.usageAccess -> NoticeCard("Allow usage access", "Android only shares how long each app was on screen if you allow it once. Nothing leaves your phone.", "Open settings") { UsageReader.openSettings(ctx) }
            Hub.appsLoading && Hub.apps.isEmpty() -> EmptyNote("Reading app use…")
            Hub.apps.isEmpty() -> EmptyNote("No app was used long enough to rank yet today.")
            else -> {
                val top = Hub.apps.maxOf { it.mAh }
                Column { Hub.apps.forEach { AppRow(it, top) } }
                Fine("Android does not share exact per-app battery use. These are estimated from how long each app was on screen and the battery that was used.")
            }
        }
    }
}
