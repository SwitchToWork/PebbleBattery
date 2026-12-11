package com.pebble.battery

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * Diagnostics: what the phone actually reports, and how every figure on the Home tab, in the notification and in the widgets is worked out from it.
 * Phones disagree about units and signs, and nothing on screen can say which one yours is. This page shows each raw number next to the converted one,
 * so a figure that looks wrong can be traced to its cause in one look. "Copy" puts the whole page on the clipboard as plain text.
 */

private class DiagSection(val title: String, val rows: List<Pair<String, String>>)

private val PROBE = listOf("current_now", "current_avg", "voltage_now", "charge_counter", "charge_full", "charge_full_design", "cycle_count", "capacity", "status", "temp", "technology", "health")

/** Reads the battery's own files. Many phones let apps read some of them and block the rest; a blocked file is listed as such. */
private fun probeFiles(): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    for (dir in listOf("battery", "bms")) {
        val root = java.io.File("/sys/class/power_supply/$dir")
        if (!root.exists()) continue
        for (n in PROBE) {
            val f = java.io.File(root, n)
            val v = try { if (!f.exists()) null else f.readText().trim().take(40).ifEmpty { "(empty)" } } catch (e: Exception) { "blocked" }
            if (v != null) out.add("$dir/$n" to v)
        }
    }
    return out
}

/** A charge_full_design style file in micro-amp-hours (or milli-amp-hours) as whole mAh, or null. */
private fun fileMah(v: String): Int? {
    val n = v.toLongOrNull() ?: return null
    return when { n >= 100_000 -> (n / 1000).toInt(); n in 1_000..30_000 -> n.toInt(); else -> null }?.takeIf { it in 1_000..30_000 }
}

private fun n(v: Long) = if (v == Sampler.NOREAD) "not available" else String.format(Locale.US, "%,d", v)
private fun mahText(v: Double) = String.format(Locale.US, "%,.1f mAh", v)

private fun windowSection(title: String, r: Rates?, cap: Int): DiagSection {
    if (r == null) return DiagSection(title, listOf("Window" to "not on battery"))
    val rows = ArrayList<Pair<String, String>>()
    rows.add("Time on battery" to fmtDurS(r.spanMs))
    rows.add("Screen on" to fmtDurS(r.onMs) + " · " + mahText(r.onMah) + " · " + f2(r.onPct) + " level points")
    rows.add("Screen off" to fmtDurS(r.offMs) + " · " + mahText(r.offMah) + " · " + f2(r.offPct) + " level points")
    rows.add("Charge figure from" to when (r.src) { SRC_COUNTER -> "the charge counter"; SRC_CURRENT -> "current readings added up (the short saved points while the screen is on)"; else -> "nothing (level steps only)" })
    r.basis?.let { b -> rows.add("Rates measured over" to fmtDurS(b.spanMs) + " of it, from one update to the last one (screen on " + fmtDurS(b.onMs) + " · off " + fmtDurS(b.offMs) + ")") }
    rows.add("Battery size used" to if (cap > 0) thousands(cap) + " mAh" else "unknown")
    fun rate(on: Boolean): String {
        val v = r.rate(on, cap) ?: return "too little data yet"
        val e = r.mah(on); val h = r.ms(on) / 3_600_000.0
        val how = if (r.src != SRC_NONE && cap > 0 && e > 0) "${f1(e)} mAh ÷ $cap × 100 ÷ ${f2(h)} h" else "${f2(if (on) r.onPct else r.offPct)} points ÷ ${f2(h)} h"
        return f1(v) + "%/h  (" + how + ")"
    }
    rows.add("Active rate" to rate(true))
    rows.add("Idle rate" to rate(false))
    r.average(cap)?.let { rows.add("Average rate" to f1(it) + "%/h") }
    return DiagSection(title, rows)
}

private fun buildSections(probe: List<Pair<String, String>>): List<DiagSection> {
    val st = Hub.settings; val raw = Sampler.raw; val d = Hub.drain; val cal = Hub.cal
    val out = ArrayList<DiagSection>()
    run {
        val now = System.currentTimeMillis()
        val cov = Coverage.of(Hub.samples, now - 24 * 3_600_000L, now)
        val rows = ArrayList<Pair<String, String>>()
        rows.add("Watched" to "${cov.pct}% (" + fmtDur(cov.watchedMs) + " of " + fmtDur(cov.to - cov.from) + ")")
        rows.add("Not watched" to if (cov.gaps.isEmpty()) "nothing" else fmtDur(cov.gapMs) + " in " + cov.gaps.size)
        Coverage.biggest(cov, 8).forEach { rows.add(java.text.SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(java.util.Date(it.start)) + " to " + clockText(it.end) to fmtDur(it.ms)) }
        rows.add("Monitor running now" to if (Hub.running) "yes" else "no")
        rows.add("Readings stored, last 24 h" to Hub.samples.count { it.t >= now - 24 * 3_600_000L }.toString())
        out.add(DiagSection("Was the app watching? (a silence of 10 minutes or more is a gap)", rows))
    }
    if (raw == null) out.add(DiagSection("Reading now", listOf("Status" to "waiting for the first reading")))
    else {
        val sec = (System.currentTimeMillis() - raw.t) / 1000
        val v = raw.mV / 1000.0
        val power = abs(raw.mA.toLong() * raw.mV) / 1_000_000.0
        out.add(DiagSection("Reading now (" + (if (sec <= 1) "just now" else "$sec s ago") + ")", listOf(
            "Current, raw" to n(raw.currentNow),
            "Current, phone's own average" to n(raw.currentAvg),
            "Read as" to cal.unitText(st.calib),
            "Sign" to cal.signText(st.calib),
            "Learned from" to cal.votesText(),
            "Current used" to fmtMa(raw.mA),
            "Voltage, raw" to raw.extraMv.toString() + " (battery broadcast)",
            "Voltage, battery file" to n(raw.sysMv),
            "Voltage used" to raw.mV.toString() + " mV",
            "Power" to String.format(Locale.US, "%,d mA × %.3f V = %.2f W", abs(raw.mA), v, power),
            "Temperature, raw" to raw.extraTemp.toString() + " (tenths of °C)",
            "Temperature, battery file" to n(raw.sysTemp),
            "Temperature used" to String.format(Locale.US, "%.1f °C", raw.tenthC / 10.0),
            "Charge counter, raw" to n(raw.uahRaw) + " µAh",
            "Charge counter used" to n(raw.uahUsed) + " µAh (" + thousands((raw.uahUsed / 1000).toInt()) + " mAh)",
            "Level · status · plug" to "${raw.level}% · ${raw.status} · ${raw.plug}",
            "Size the counter implies" to if (raw.uahUsed > 0 && raw.level >= 10) thousands((raw.uahUsed / 1000.0 * 100 / raw.level).roundToInt()) + " mAh" else "needs level 10% or more",
        )))
    }
    out.add(DiagSection("Battery size", listOf(
        "Typed in Settings" to if (st.designMah > 0) thousands(st.designMah) + " mAh" else "not set",
        "Declared by the phone" to (SystemInfo.declaredMah(Hub.ctx)?.let { thousands(it) + " mAh" } ?: "not available"),
        "Estimated from your charges" to if (Hub.health.capMah > 0) thousands(Hub.health.capMah) + " mAh (${Hub.health.confidence.label})" else "not yet",
        "Used for percentages" to if (Hub.capUsed > 0) thousands(Hub.capUsed) + " mAh" else "unknown",
    )))
    val o = Hub.liveSession
    out.add(windowSection(if (o != null && !o.isCharge) "This discharge, since " + clockText(o.start) else "This discharge", Hub.rates1, Hub.capUsed))
    out.add(windowSection("Last 24 hours (unplugged time only)", Hub.rates24, Hub.capUsed))
    out.add(DiagSection("What is shown", listOf(
        "Active" to (d?.let { if (it.onPctPerH >= 0.05) f1(it.onPctPerH) + "%/h" + (if (it.onMa > 0) " · ~${it.onMa} mA" else "") else "measuring" } ?: "no data"),
        "Idle" to (d?.let { if (it.offPctPerH >= 0.05) f1(it.offPctPerH) + "%/h" + (if (it.offMa > 0) " · ~${it.offMa} mA" else "") else "measuring" } ?: "no data"),
        "Average" to (d?.let { f1(it.pctPerH) + "%/h" } ?: "no data"),
        "Time left" to (d?.minLeft?.let { fmtMin(it) } ?: "no estimate"),
        "Active and idle from" to (d?.let { RateCalc.basis(it).ifEmpty { "nothing yet" } } ?: "-"),
        "How this phone's charge counter behaves" to GaugeProbe.probe(Hub.samples, System.currentTimeMillis()).text,
    )))
    val up = ((System.currentTimeMillis() - WorkStats.since) / 60_000L).coerceAtLeast(1)
    fun pair(done: Long, skipped: Long) = "$done sent, $skipped left out as unchanged"
    out.add(DiagSection("What the app itself does (in the $up min since it started)", listOf(
        "Readings taken" to WorkStats.readings.get().toString() + " (" + f1(WorkStats.readings.get().toDouble() / up) + " a minute)",
        "Readings stored in the history" to WorkStats.stored.get().toString(),
        "Battery broadcasts ignored, screen off" to WorkStats.broadcastsSkipped.get().toString(),
        "Notification updates" to pair(WorkStats.notePosted.get(), WorkStats.noteSkipped.get()),
        "Widget pictures" to pair(WorkStats.widgetSent.get(), WorkStats.widgetSkipped.get()),
        "Widgets on the home screen" to Widgets.placedCount().toString() + " kind(s) placed",
        "Monitor service" to if (Hub.running) "running" else "not running",
    )))
    out.add(DiagSection("Battery files this phone lets apps read", if (probe.isEmpty()) listOf("Files" to "none readable") else probe.map { (k, v) ->
        k to (fileMah(v)?.takeIf { k.endsWith("charge_full") || k.endsWith("charge_full_design") }?.let { "$v (= ${thousands(it)} mAh)" } ?: v)
    }))
    return out
}

private fun asText(sections: List<DiagSection>): String = buildString {
    append("Pebble Battery diagnostics\n")
    for (s in sections) { append("\n").append(s.title).append("\n"); for ((k, v) in s.rows) append("  ").append(k).append(": ").append(v).append("\n") }
}

/** Label on the left, value on the right; both may wrap, since some values are whole formulas. */
@Composable
private fun DiagRow(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(label, fontSize = 13.sp, color = PB.Muted, modifier = Modifier.weight(0.42f))
    Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink, style = Pnum, textAlign = TextAlign.End, modifier = Modifier.weight(0.58f))
}

@Composable
fun DiagnosticsPage(onBack: () -> Unit) {
    val clip = LocalClipboardManager.current
    DisposableEffect(Unit) { Sampler.wantAvg = true; onDispose { Sampler.wantAvg = false } }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    var probe by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(tick / 5) { probe = withContext(Dispatchers.IO) { probeFiles() } }
    var copied by remember { mutableStateOf(false) }
    // read the live state so the page redraws with it
    @Suppress("UNUSED_VARIABLE") val touch = listOf(Hub.cur, Hub.drain, Hub.rates1, Hub.rates24, Hub.capUsed, tick)
    val sections = buildSections(probe)
    val designFile = probe.firstOrNull { it.first == "battery/charge_full_design" || it.first == "bms/charge_full_design" }?.second?.let { fileMah(it) }
    PageScaffold("Diagnostics", onBack, actions = { IconPill(BIcons.File, "Copy") { clip.setText(AnnotatedString(asText(sections))); copied = true } }) {
        NoticeCard(
            "Why this page is here",
            "If a number looks wrong, the raw value and what was done to it are side by side below. " + if (copied) "Copied. Paste it wherever you need to." else "Copy puts everything on the clipboard as text.",
        )
        if (designFile != null && Hub.settings.designMah == 0)
            NoticeCard("Your phone reports a design size", "The battery file says ${thousands(designFile)} mAh. Using it makes the percentages and mAh figures exact.", "Use ${thousands(designFile)} mAh") { Hub.setDesign(designFile) }
        sections.forEach { s ->
            DetailBox(s.title) { s.rows.forEach { (k, v) -> DiagRow(k, v) } }
        }
        Fine("Values marked blocked exist but this phone does not let apps read them. Current and charge counter come from Android's battery manager, not from these files.")
    }
}
