package com.pebble.battery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The History tab: every charge and discharge the app has recorded, newest first and grouped by day, with filters, totals, a per-day chart, charging habits and records.
 * The numbers come from History (CoreHistory.kt, tested); this file only draws them. A tap on a card opens the same detail sheet as the older History page.
 */

private const val PAGE = 30
private const val HOUR_MS = 3_600_000L

@Composable
fun HistoryTab() {
    val ctx = LocalContext.current; val st = Hub.settings
    val scope = rememberCoroutineScope()
    val save = rememberSaveFile("text/csv") { uri -> saveAsync(scope, ctx, uri) { Hub.csvSessions().toByteArray() } }
    val now = Hub.cur?.t ?: System.currentTimeMillis()
    val today = History.dayStart(now)
    val filter = Ui.historyFilter; val range = Ui.historyRange
    val cap = if (Hub.health.capMah > 0) Hub.health.capMah else st.designMah

    val running = remember(Hub.open, Hub.liveSession) { History.current(Hub.open, Hub.liveSession) }
    val list = remember(Hub.sessions, running, filter, range, today) { History.select(Hub.sessions, running, filter, History.from(range, now)) }
    val totals = remember(list) { History.totals(list) }
    val drain = remember(list) { History.drain(list) }
    val watts = remember(list) { History.chargeWatts(list) }
    val dayTotals = remember(list) { History.byDay(list).associate { it.start to History.totals(it.items) } }

    var shown by remember(filter, range) { mutableIntStateOf(PAGE) }
    var pick by remember(filter, range) { mutableIntStateOf(-1) }
    val visible = remember(list, shown) { History.byDay(list.take(shown)) }

    val showUse = filter != History.CHARGES; val showCharge = filter != History.DISCHARGES
    val bins = remember(list, today, range) {
        val from = if (range == History.EVERYTHING) (list.lastOrNull()?.start ?: now) else History.from(range, now)
        History.perDay(list, from, now).takeLast(30)
    }
    val chartTitle = (if (showUse) "Used per day" else "Charged per day") + if (bins.size >= 30) ", last 30 days" else ""

    TabColumn {
        ScreenHeader("Every charge and discharge", "History") { IconPill(BIcons.Download, "Export CSV") { save("pebble-sessions.csv") } }
        Segmented(listOf("All", "Charging", "Discharging"), filter) { Ui.historyFilter = it }
        Segmented(listOf("7 days", "30 days", "All time"), range) { Ui.historyRange = it }

        if (list.isEmpty()) {
            SoftCard(Modifier.fillMaxWidth()) {
                EmptyNote(
                    when (filter) {
                        History.CHARGES -> "No charge recorded in this time yet. Plug the phone in and it shows up here."
                        History.DISCHARGES -> "No discharge recorded in this time yet. It shows up here once the phone has run on battery for a while."
                        else -> "Nothing recorded in this time yet. Charges and discharges show up here as the app watches them."
                    },
                )
            }
        } else {
            Section(when (range) { History.WEEK -> "Last 7 days"; History.MONTH -> "Last 30 days"; else -> "All time" }) {
                if (showUse || showCharge) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showUse) StatBox("Used", "${totals.usedPct}%", Modifier.weight(1f), sub = if (totals.usedMah > 0) thousands(totals.usedMah) + " mAh" else null, subUp = false)
                    if (showCharge) StatBox("Charged", "${totals.chargedPct}%", Modifier.weight(1f), sub = if (totals.chargedMah > 0) thousands(totals.chargedMah) + " mAh" else null)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showUse) StatBox("On battery", fmtDur(totals.onBatteryMs), Modifier.weight(1f))
                    if (showCharge) StatBox("On the charger", fmtDur(totals.pluggedMs), Modifier.weight(1f))
                }
                if (showUse && drain != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBox("Average drain", f1(drain.pctPerHour) + " %/h", Modifier.weight(1f))
                    StatBox("A full battery lasts", fmtDur((drain.hoursPerFull * HOUR_MS).toLong()), Modifier.weight(1f))
                }
                if (showCharge && watts != null) DetailRow("Average charging speed", fmtW(watts))
                Fine(
                    listOfNotNull(
                        if (showCharge) plural(totals.charges, "charge") else null, if (showUse) plural(totals.discharges, "discharge") else null,
                        if (showCharge && totals.chargedPct >= 20) "about " + f1(totals.cycles) + " full batteries charged" else null,
                    ).joinToString(" · "),
                )
            }

            if (bins.any { (if (showUse) it.usedPct else it.chargedPct) > 0.0 }) Section(chartTitle) {
                val week = bins.size <= 7
                val labels = bins.mapIndexed { i, b ->
                    if (week) java.text.SimpleDateFormat("EEEEE", Locale.getDefault()).format(java.util.Date(b.start))
                    else if (i % 5 == 0) Calendar.getInstance().apply { timeInMillis = b.start }.get(Calendar.DAY_OF_MONTH).toString() else ""
                }
                BarChart(bins.map { (if (showUse) it.usedPct else it.chargedPct).toFloat() }, labels, height = 110.dp, selected = pick.takeIf { it in bins.indices }, onPick = { pick = it })
                bins.getOrNull(pick)?.let { b ->
                    DetailBox(dayText(b.start)) {
                        if (showUse) DetailRow("Used", f1(b.usedPct) + "%" + if (b.usedMah >= 1) " · " + thousands(b.usedMah.roundToInt()) + " mAh" else "", true)
                        if (showCharge) DetailRow("Charged", f1(b.chargedPct) + "%" + if (b.chargedMah >= 1) " · " + thousands(b.chargedMah.roundToInt()) + " mAh" else "")
                    }
                }
            }

            visible.forEach { g ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(dayHead(g.start, today), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, modifier = Modifier.weight(1f))
                        dayTotals[g.start]?.let { Text(dayLine(it), fontSize = 12.sp, color = PB.Muted, style = Pnum) }
                    }
                    g.items.forEach { s -> HistoryCard(s, History.verified(s, cap), st.tempF) }
                }
            }
            if (list.size > shown) BigButton("Show more (${list.size - shown} left)", primary = false) { shown += PAGE }
        }

        HabitsCard()
        RecordsCard(st.tempF)
    }
}

private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

private fun dayHead(start: Long, today: Long): String = when {
    start >= today -> "Today"
    start >= History.addDays(today, -1) -> "Yesterday"
    else -> dayText(start)
}

private fun dayLine(t: History.Totals): String = listOfNotNull(if (t.usedPct > 0) "-${t.usedPct}%" else null, if (t.chargedPct > 0) "+${t.chargedPct}%" else null).joinToString(" · ")

// ------------------------------------------------------------------ one session
@Composable
private fun HistoryCard(s: Session, verified: Boolean, tempF: Boolean) {
    val color = if (s.isCharge) PB.Green else PB.Danger
    val pct = if (s.isCharge) max(0, s.delta) else max(0, -s.delta)
    val signed = if (pct == 0) "0%" else (if (s.isCharge) "+" else "-") + pct + "%"
    val title = when {
        s.open && s.isCharge -> "Charging for "
        s.open -> "On battery for "
        s.isCharge -> "Charged for "
        else -> "Used for "
    } + fmtDur(s.ms)
    SoftCard(Modifier.fillMaxWidth().bouncy { Ui.sheet = Sheet.Detail(s) }, radius = 24.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink, style = Pnum)
                    if (s.open) Tag("Now") else if (verified) VerifiedTag()
                }
                Text(
                    if (s.mAh != 0) signed + " • " + thousands(abs(s.mAh)) + " mAh" else signed,
                    fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum, modifier = Modifier.padding(start = 10.dp),
                )
            }
            Text(
                "${s.startLevel}% at ${clockText(s.start)} → " + if (s.open) "${s.endLevel}% now" else "${s.endLevel}% at ${clockText(s.end)}",
                fontSize = 12.sp, color = PB.Muted, style = Pnum,
            )
            LevelRange(s.startLevel, s.endLevel, color)
            val bits = ArrayList<String>()
            if (s.isCharge) {
                bits.add(plugShort(s.plug)); if (s.avgW > 0) bits.add(fmtW(s.avgW)); if (s.maxT10 > 0) bits.add("up to " + fmtTemp(s.maxT10, tempF))
            } else {
                History.pctPerHour(s)?.let { bits.add(f1(it) + " %/h") }
                if (s.onMs > 0) bits.add("screen on " + fmtDur(s.onMs))
                if (s.deepMs > 0) bits.add("deep sleep " + fmtDur(s.deepMs))
            }
            if (bits.isNotEmpty()) Text(bits.joinToString(" · "), fontSize = 12.sp, color = PB.Muted, style = Pnum)
        }
    }
}

@Composable
private fun VerifiedTag() = Row(
    Modifier.clip(RoundedCornerShape(50)).background(PB.Green.copy(.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
) {
    Icon(PmIcons.Check, null, Modifier.size(13.dp), PB.Green)
    Text("Verified charge", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PB.Green)
}

/** A thin bar from 0 to 100% with the part the level moved through filled in. */
@Composable
private fun LevelRange(from: Int, to: Int, color: Color) {
    val track = PB.Chip
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val round = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, Offset.Zero, size, round)
        val lo = min(from, to).coerceIn(0, 100); val hi = max(from, to).coerceIn(0, 100)
        val w = max(size.width * (hi - lo) / 100f, size.height)
        val x = min(size.width * lo / 100f, size.width - w)
        drawRoundRect(color, Offset(x, 0f), Size(w, size.height), round)
    }
}

// ------------------------------------------------------------------ habits and records
@Composable
private fun HabitsCard() {
    val charges = Hub.sessionsOf(KIND_CHARGE).takeLast(40)
    val h = remember(Hub.sessions, Hub.samples) { History.habits(charges, Hub.samples) } ?: return
    Section("Charging habits") {
        Column {
            DetailRow("You plug in at", "${h.avgStartLevel}% on average")
            DetailRow("You unplug at", "${h.avgEndLevel}% on average")
            h.typicalHour?.let { DetailRow("You usually plug in", "around " + clockText(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, it); set(Calendar.MINUTE, 0) }.timeInMillis)) }
            DetailRow("Charges that reach 100%", "${h.toFullPct}%")
            DetailRow("Charges that start at 15% or less", "${h.lowStartPct}%")
            DetailRow("Time at 100% on the charger", f1(h.hoursAt100PerDay) + " h a day")
        }
        h.tips.forEach { Fine("• $it") }
        Fine("Based on your last ${h.charges} charges and the readings of the last 7 days.")
    }
}

@Composable
private fun RecordsCard(tempF: Boolean) {
    val r = remember(Hub.sessions) { History.records(Hub.sessions) }
    val rows = listOfNotNull(
        r.longestOnBattery?.let { Triple("Longest on battery", fmtDur(it.ms), it) },
        r.biggestDrain?.let { Triple("Biggest drain", "-${-it.delta}%", it) },
        r.fastestCharge?.let { Triple("Fastest charge", fmtW(it.avgW), it) },
        r.longestCharge?.let { Triple("Longest charge", fmtDur(it.ms), it) },
        r.hottest?.let { Triple("Hottest session", fmtTemp(it.maxT10, tempF), it) },
    )
    if (rows.isEmpty()) return
    Section("Records") {
        rows.forEach { (label, value, s) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).bouncy { Ui.sheet = Sheet.Detail(s) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink)
                    Text(dateTimeText(s.start), fontSize = 12.sp, color = PB.Muted, style = Pnum)
                }
                Text(value, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = PB.Blue, style = Pnum)
            }
        }
        Fine("Tap one to open that session.")
    }
}
