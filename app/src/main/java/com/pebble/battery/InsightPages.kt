package com.pebble.battery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Four pages added from the older Voltly-style app: Battery info, Battery level (zoom and pan), Session and Electric current.
 * They only read from Hub; none of the existing pages or cards was changed. The maths is in CoreInsight.kt (tested) and CoreRates.kt.
 */

private const val MIN = 60_000L
private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

/** The stored readings from [from] on, plus the live one when it is newer. */
@Composable
private fun rememberReadings(from: Long): List<Sample> {
    val cur = Hub.cur
    return remember(Hub.samples, from, cur?.t) {
        val w = Hub.samples.filter { it.t >= from }
        if (cur != null && cur.t >= from && (w.isEmpty() || cur.t > w.last().t)) w + cur else w
    }
}

private fun thin(points: List<Pair<Long, Float>>, limit: Int = 300): List<Pair<Long, Float>> {
    val step = max(1, points.size / limit)
    return points.filterIndexed { i, _ -> i % step == 0 || i == points.size - 1 }
}

private fun mins(m: Int?): String = m?.let { fmtMin(it) } ?: "–"

/** A label, a big value and a small line under it, in a soft inset box. */
@Composable
private fun Metric(label: String, value: String, sub: String, modifier: Modifier = Modifier) =
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(PB.Chip).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label.uppercase(), fontSize = 10.sp, letterSpacing = 0.4.sp, fontWeight = FontWeight.Bold, color = PB.Muted, maxLines = 1)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum, maxLines = 1)
        if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = PB.Muted, style = Pnum, maxLines = 1)
    }

/** A small pill button that can be on or off. */
@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) =
    Box(Modifier.clip(RoundedCornerShape(50)).background(if (on) PB.Blue else PB.Chip).bouncy(onClick = onClick).padding(horizontal = 13.dp, vertical = 7.dp)) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (on) PB.OnAccent else PB.Muted)
    }

// =========================================================================================== Battery info
@Composable
fun BatteryInfoPage(onBack: () -> Unit) {
    val c = Hub.cur
    val now = c?.t ?: System.currentTimeMillis()
    val open = Hub.liveSession
    val running = open != null && !open.isCharge
    val lastDis = remember(Hub.sessions) { Hub.sessionsOf(KIND_DISCHARGE).lastOrNull() }
    val dis = if (running) open else lastDis
    var tab by remember { mutableIntStateOf(if (running) 1 else 0) }
    var asBars by remember { mutableStateOf(true) }
    val from = if (tab == 0) now - DAY else (dis?.start ?: (now - 6 * HOUR))
    val end = if (tab == 0 || running || dis == null) now else max(dis.end, from + MIN)
    val readings = rememberReadings(from)
    val d = Hub.drain
    val live = c != null && !c.plugged && end == now
    val rate = if (live) (d?.pctPerH ?: 0.0) else 0.0
    val level = c?.level ?: 0
    val emptyIn = if (live) Insight.emptyAt(now, level, rate)?.minus(now) else null
    val horizon = emptyIn?.let { min(it, max((now - from) / 4, 30 * MIN)) } ?: 0L
    val viewTo = end + horizon
    val left = Insight.left(level, if (live) d else null)

    PageScaffold("Battery info", onBack) {
        Segmented(listOf("Last 24 hours", "Since unplug"), tab) { tab = it }
        if (tab == 1 && dis == null) EmptyNote("No discharge has been recorded yet. Unplug the phone and this fills in.")
        else {
            Fine((if (tab == 0) "Last 24 hours" else "From " + dateTimeText(from)) + " to " + (if (end == now) "now" else dateTimeText(end)) + ".")
            Section("Estimated remaining time") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBox("Total left", mins(left.total), Modifier.weight(1f))
                    StatBox("Active left", mins(left.active), Modifier.weight(1f))
                    StatBox("Idle left", mins(left.idle), Modifier.weight(1f))
                }
                Fine(
                    if (!live) "Time left is only worked out while the phone is on battery."
                    else "Active is with the screen on, Idle with it off. " + (d?.let { RateCalc.basis(it) }?.takeIf { it.isNotEmpty() }?.let { "Rates from: $it." } ?: "Still measuring.")
                )
            }
            Section("Battery level", trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconPill(XIcons.Trend, "Line", tint = if (asBars) PB.Muted else PB.OnAccent, bg = if (asBars) PB.Card else PB.Blue) { asBars = false }
                    IconPill(XIcons.Columns, "Bars", tint = if (asBars) PB.OnAccent else PB.Muted, bg = if (asBars) PB.Blue else PB.Card) { asBars = true }
                    IconPill(XIcons.Expand, "Open the big chart") { Ui.open(Page.Level) }
                }
            }) {
                if (readings.size < 2) EmptyNote("The chart fills in as readings come in. Keep recording on.")
                else if (asBars) {
                    val bars = remember(readings, from, viewTo, end, rate) { Insight.bars(readings, from, viewTo, 36, end, rate) }
                    LevelBars(bars, from, viewTo)
                } else {
                    val pts = remember(readings, end) { thin(readings.filter { it.t <= end }.map { it.t to it.level.toFloat() }) }
                    val proj = if (horizon > 0) viewTo to max(0f, (level - rate * horizon / HOUR).toFloat()) else null
                    LevelLine(pts, from, viewTo, projection = proj)
                }
                Fine(if (horizon > 0) "The faint part is a forecast at the current average drain. It is not a reading." else "Readings only. A forecast needs the phone on battery with a known drain rate.")
            }
            val tl = remember(readings, from, end) { Insight.timeline(readings, from, end) }
            fun tot(r: Insight.Row) = tl.getValue(r).sumOf { it.to - it.from }
            Section("Timeline") {
                TrackRow("Screen on", XIcons.Sun, tl.getValue(Insight.Row.On), from, end, PB.Blue, fmtDur(tot(Insight.Row.On)))
                TrackRow("Screen off", XIcons.Moon, tl.getValue(Insight.Row.Off), from, end, PB.Violet.copy(alpha = 0.7f), fmtDur(tot(Insight.Row.Off)))
                TrackRow("Deep sleep", XIcons.Zzz, tl.getValue(Insight.Row.Deep), from, end, PB.Muted, fmtDur(tot(Insight.Row.Deep)))
                TrackRow("Awake", XIcons.Eye, tl.getValue(Insight.Row.Awake), from, end, PB.Warn, fmtDur(tot(Insight.Row.Awake)))
                TrackRow("Charging", XIcons.Plug, tl.getValue(Insight.Row.Charging), from, end, PB.Green, fmtDur(tot(Insight.Row.Charging)))
                Row(Modifier.fillMaxWidth()) {
                    Text(clockText(from), fontSize = 10.sp, color = PB.Muted, style = Pnum, modifier = Modifier.weight(1f))
                    Text(clockText(end), fontSize = 10.sp, color = PB.Muted, style = Pnum)
                }
                Fine("Screen off is split into deep sleep (the processor slept for at least half of the interval) and awake. Times are from the readings the app stored, so they are as exact as the reading interval.")
            }
        }
    }
}

// =========================================================================================== Battery level (zoom and pan)
@Composable
fun LevelPage(onBack: () -> Unit) {
    val c = Hub.cur
    val now = c?.t ?: System.currentTimeMillis()
    val readings = rememberReadings(now - 7 * DAY)
    val bounds = Insight.View(min(readings.firstOrNull()?.t ?: (now - DAY), now - HOUR), now)
    var spanMs by remember { mutableLongStateOf(DAY) }
    var endMs by remember { mutableStateOf<Long?>(null) }          // null: stay at the newest reading
    val span = spanMs.coerceIn(min(10 * MIN, bounds.span), bounds.span)
    val to = (endMs ?: bounds.to).coerceIn(bounds.from + span, bounds.to)
    val view = Insight.View(to - span, to)
    fun setView(v: Insight.View) { spanMs = v.span; endMs = if (v.to >= bounds.to - 1_000L) null else v.to }
    val pts = remember(readings) { readings.map { it.t to it.level.toFloat() } }
    val stats = remember(readings, view) { Insight.levelStats(readings, view.from, view.to) }

    PageScaffold("Battery level", onBack) {
        SoftCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text((stats?.latest ?: c?.level)?.toString() ?: "–", fontSize = 48.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                    Text("%", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Muted, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
                    Spacer(Modifier.weight(1f))
                    stats?.let { Text("Latest in view\n" + clockText(it.latestAt), fontSize = 11.sp, color = PB.Muted, lineHeight = 14.sp, modifier = Modifier.padding(bottom = 6.dp)) }
                }
                if (readings.size < 2) EmptyNote("The chart fills in as readings come in. Keep recording on.")
                else ZoomLevelChart(pts, view, bounds, { setView(it) })
                Fine("Pinch to zoom. Drag to move along the time axis.")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val spans = listOf("All" to bounds.span, "7d" to 7 * DAY, "24h" to DAY, "6h" to 6 * HOUR, "1h" to HOUR)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        spans.forEach { (name, s) ->
                            val want = min(s, bounds.span)
                            Chip(name, abs(view.span - want) < MIN) { spanMs = want; endMs = null }
                        }
                    }
                    IconPill(XIcons.ZoomOut, "Zoom out") { setView(Insight.zoom(view, 1 / 1.6, 0.5, bounds)) }
                    IconPill(XIcons.ZoomIn, "Zoom in") { setView(Insight.zoom(view, 1.6, 0.5, bounds)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Lowest", stats?.let { "${it.lowest}%" } ?: "–", Modifier.weight(1f))
            StatBox("Average", stats?.let { f1(it.average) + "%" } ?: "–", Modifier.weight(1f))
            StatBox("Highest", stats?.let { "${it.highest}%" } ?: "–", Modifier.weight(1f))
        }
        Fine("Showing " + fmtDur(view.span) + " · " + (stats?.count ?: 0) + " readings. The average is weighted by time, so a long stretch at one level counts for more than a brief one.")
    }
}

// =========================================================================================== Session
@Composable
private fun PartCard(title: String, icon: ImageVector, tint: Color, p: Insight.Part, charge: Boolean) {
    SoftCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(19.dp), tint) }
                Column {
                    Text(title, fontSize = 13.sp, color = PB.Muted)
                    Text(fmtDurS(p.ms), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Metric(if (charge) "Added" else "Used", (if (charge) "+" else "−") + f1(p.pct) + "%", thousands(p.mah.roundToInt()) + " mAh", Modifier.weight(1f))
                Metric(if (charge) "Charging rate" else "Discharging rate", p.rate?.let { f1(it) + "%/h" } ?: "–", if (p.ma > 0) "~" + thousands(p.ma) + " mA" else "too soon", Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun SessionPage(onBack: () -> Unit) {
    val c = Hub.cur
    val now = c?.t ?: System.currentTimeMillis()
    val open = Hub.liveSession
    var tab by remember { mutableIntStateOf(if (open?.isCharge == true) 0 else 1) }       // 0 charging, 1 discharging
    val charge = tab == 0
    val kind = if (charge) KIND_CHARGE else KIND_DISCHARGE
    val running = open != null && open.kind == kind
    val last = remember(Hub.sessions, kind) { Hub.sessionsOf(kind).lastOrNull() }
    val s = if (running) open else last
    PageScaffold("Session", onBack) {
        Segmented(listOf("Charging", "Discharging"), tab) { tab = it }
        if (s == null) {
            EmptyNote(if (charge) "No charge has been recorded yet. Plug the phone in." else "No discharge has been recorded yet. Unplug the phone.")
            return@PageScaffold
        }
        val from = s.start
        val to = if (running) now else max(s.end, from + MIN)
        val readings = rememberReadings(from)
        val cap = Hub.capUsed
        val r = if (running && !charge) Hub.rates1 else null
        val rates = r ?: remember(readings, from, to, charge) { RateCalc.window(readings, from, to, charging = charge, fine = if (charge) null else Hub.curSeries) }
        val sp = remember(readings, from, to) { UsageMath.split(readings, from, to) }
        val v = Insight.session(rates, sp, cap)
        Fine("Since the " + (if (charge) "phone was plugged in" else "phone was unplugged") + " at " + dateTimeText(from) + (if (running) " (still going)." else ", until " + dateTimeText(to) + "."))
        PartCard("Total time", BIcons.Clock, PB.Blue, v.total, charge)
        PartCard("Screen on time", XIcons.Sun, PB.Violet, v.on, charge)
        PartCard("Screen off time", XIcons.Moon, PB.Muted, v.off, charge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val offMs = max(v.off.ms, v.deepMs + v.awakeMs)
            Metric("Deep sleep", fmtDurS(v.deepMs), (Insight.share(v.deepMs, offMs) * 100).roundToInt().toString() + "% of screen off", Modifier.weight(1f))
            Metric("Held awake", fmtDurS(v.awakeMs), (Insight.share(v.awakeMs, offMs) * 100).roundToInt().toString() + "% of screen off", Modifier.weight(1f))
        }
        Section("Time split") {
            SplitBar(listOf(v.on.ms.toFloat() to PB.Blue, v.awakeMs.toFloat() to PB.Warn, v.deepMs.toFloat() to PB.Muted))
            Legend(listOf("Screen on" to PB.Blue, "Awake" to PB.Warn, "Deep sleep" to PB.Muted))
        }
        Fine(
            "Charge used comes from the battery's charge counter when it moves in small steps, and from the current readings added up when it does not. " +
                "The same figures feed the notification, so the two always agree."
        )
    }
}

// =========================================================================================== Electric current
@Composable
fun CurrentPage(onBack: () -> Unit) {
    val c = Hub.cur
    val now = c?.t ?: System.currentTimeMillis()
    var tab by remember { mutableIntStateOf(if (c?.plugged == true) 0 else 1) }       // 0 charging, 1 discharging
    var range by remember { mutableIntStateOf(1) }
    val charge = tab == 0
    val spans = longArrayOf(MIN, 10 * MIN, HOUR, 6 * HOUR)
    val from = now - spans[range]
    val inState = c != null && (c.plugged == charge)
    // 1 m and 10 m come from the live readings (one a second while the screen is on, and the saved 5-second points from before); 1 h and 6 h from the saved points and readings
    val pts = remember(Hub.live, Hub.curSeries, Hub.samples, range, tab, if (range <= 1) c?.t else null) {
        val raw = if (range <= 1) Hub.live.filter { it.first >= from } else CurrentSeries.merge(Hub.curSeries, Hub.samples, from)
        thin(raw.filter { if (charge) it.second > 0f else it.second < 0f })
    }
    val stats = Insight.currentStats(pts.map { it.second })
    PageScaffold("Electric current", onBack) {
        Segmented(listOf("Charging", "Discharging"), tab) { tab = it }
        SoftCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(if (charge) "Charging current" else "Discharging current")
                    Spacer(Modifier.weight(1f))
                    if (inState && Hub.running) Tag("Live", 0, XIcons.Trend)
                }
                Text(if (inState) c?.let { fmtMa(it.mA) } ?: "–" else pts.lastOrNull()?.let { fmtMa(it.second.roundToInt()) } ?: "–", fontSize = 46.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                Text(
                    if (inState && c != null) fmtW(c.watts) + " · " + thousands(c.mV) + " mV" else if (charge) "Not charging right now. Showing the last charge in this range." else "On a charger right now. Showing the last discharge in this range.",
                    fontSize = 13.sp, color = PB.Muted, style = Pnum,
                )
            }
        }
        Section("Current over time") {
            Segmented(listOf("1m", "10m", "1h", "6h"), range) { range = it }
            if (pts.size < 2) EmptyNote("Readings appear here as they come in. They are saved, so the chart is still here when you come back.")
            else {
                val hi = pts.maxOf { it.second }; val lo = pts.minOf { it.second }
                val (yMin, yMax) = CurrentSeries.axis(lo, hi)
                LineChart(
                    pts, height = 170.dp, yMin = yMin, yMax = yMax, xMin = from, xMax = now,
                    yLabel = { if (it == 0f) "0" else String.format(Locale.US, "%,d", it.roundToInt()) },
                    xLabel = { val s = max(0L, (now - it) / 1000); if (s < 120) "${s}s" else if (s < 7200) "${s / 60}m" else "${s / 3600}h" },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric("Average", stats?.let { thousands(it.avg) + " mA" } ?: "–", "", Modifier.weight(1f))
            Metric("Minimum", stats?.let { thousands(it.min) + " mA" } ?: "–", "", Modifier.weight(1f))
            Metric("Maximum", stats?.let { thousands(it.max) + " mA" } ?: "–", "", Modifier.weight(1f))
        }
        Fine("Negative current means the battery is being drawn on (discharging), positive means it is being charged. If your phone shows these the wrong way round, Settings has \"Charging shows as\". Readings jump from second to second, so look at the average.")
    }
}
