package com.pebble.battery

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/*
 * Extra cards for the Home tab, from the older Voltly-style app. Each one opens the matching Insight page. [MoreHomeCards] is called once, at the end of HomeTab;
 * the cards above it are unchanged.
 */

private const val DAY = 86_400_000L

/** A small tappable card: a caption, a big value and one line under it. */
@Composable
private fun InfoTile(label: String, value: String, sub: String, modifier: Modifier = Modifier, extra: (@Composable ColumnScope.() -> Unit)? = null, onClick: () -> Unit) =
    SoftCard(modifier.bouncy(onClick = onClick), radius = 24.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label.uppercase(), fontSize = 10.sp, letterSpacing = 0.4.sp, fontWeight = FontWeight.Bold, color = PB.Muted, maxLines = 1)
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum, maxLines = 1)
            if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = PB.Muted, style = Pnum, maxLines = 2, lineHeight = 15.sp)
            extra?.invoke(this)
        }
    }

@Composable
fun MoreHomeCards() {
    val c = Hub.cur
    if (c == null) return
    val d = Hub.drain
    val open = Hub.liveSession
    val running = open != null && !open.isCharge
    val unplugged = !c.plugged
    val left = Insight.left(c.level, if (unplugged) d else null)
    val cap = Hub.capUsed
    val r = if (running) Hub.rates1 else null

    SectionLabel("Quick views")

    // Battery info: the level as bars over the last day, with the time left
    SoftCard(Modifier.fillMaxWidth().bouncy { Ui.open(Page.BatteryInfo) }) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BigRing(c.level / 100f, 64.dp, stroke = 7.dp) { Text("${c.level}%", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum) }
                Column(Modifier.weight(1f)) {
                    Text("Battery info", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
                    Text(
                        if (unplugged) (left.total?.let { fmtMin(it) + " left" } ?: "Still measuring") + " · " + (d?.let { f1(it.pctPerH) + "%/h average" } ?: "no average yet") else plugName(c.plug),
                        fontSize = 13.sp, color = PB.Muted, style = Pnum,
                    )
                }
                Chev()
            }
            val bars = remember(Hub.samples, c.t / 60_000) { Insight.bars(Hub.samples, c.t - DAY, c.t, 36, c.t, 0.0) }
            LevelBars(bars, c.t - DAY, c.t, height = 120.dp)
        }
    }

    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        InfoTile("Remaining", if (unplugged) (left.total?.let { fmtMin(it) } ?: "–") else "–", if (unplugged) (d?.let { f1(it.pctPerH) + " %/h average" } ?: "measuring") else "on charger", Modifier.weight(1f).fillMaxHeight()) { Ui.open(Page.BatteryInfo) }
        val rr = r ?: Hub.rates1
        InfoTile(
            "Current session",
            if (running && rr != null) "−" + f1(rr.pct(true, cap) + rr.pct(false, cap)) + "%" else if (open != null && open.isCharge) "+" + (c.level - open.startLevel).coerceAtLeast(0) + "%" else "–",
            if (running && rr != null) thousands((rr.onMah + rr.offMah).roundToInt()) + " mAh · " + fmtDur(rr.spanMs) else if (open != null) fmtDur(c.t - open.start) else "no session yet",
            Modifier.weight(1f).fillMaxHeight(),
        ) { Ui.open(Page.Session) }
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val h = Hub.health
        InfoTile(
            "Battery health", if (h.percent > 0) "${h.percent}% ${healthWord(h.percent)}" else "Learning", if (h.percent > 0 && Hub.settings.designMah > 0) thousands(h.capMah) + " of " + thousands(Hub.settings.designMah) + " mAh" else "needs a few charges",
            Modifier.weight(1f).fillMaxHeight(),
        ) { Ui.tab = 2 }
        InfoTile(
            "Electric current", fmtMa(c.mA), fmtW(c.watts), Modifier.weight(1f).fillMaxHeight(),
            extra = { Sparkline(Insight.bucket(Hub.live.takeLast(120), 30).map { it.second }) },
        ) { Ui.open(Page.Current) }
    }
    if (unplugged) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        InfoTile(
            "Active drain", d?.takeIf { it.onPctPerH >= 0.05 }?.let { f1(it.onPctPerH) + "%/h" } ?: "–",
            "screen on only" + (d?.takeIf { it.onMa > 0 }?.let { " · ~${thousands(it.onMa)} mA" } ?: ""), Modifier.weight(1f).fillMaxHeight(),
        ) { Ui.open(Page.Session) }
        InfoTile(
            "Idle drain", d?.takeIf { it.offPctPerH >= 0.05 }?.let { f1(it.offPctPerH) + "%/h" } ?: "–",
            "screen off only" + (d?.takeIf { it.offMa > 0 }?.let { " · ~${thousands(it.offMa)} mA" } ?: ""), Modifier.weight(1f).fillMaxHeight(),
        ) { Ui.open(Page.Session) }
    }
}
