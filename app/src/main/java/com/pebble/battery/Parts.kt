package com.pebble.battery

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/*
 * Small shared pieces for the Battery screens. Everything is built from the zip's own components (SoftCard, IconPill, PanelGroup, Segmented, ...),
 * so a new screen only needs the layout.
 */

/** Digits keep the same width, so a changing number does not make the text next to it jump. */
val Pnum = TextStyle(fontFeatureSettings = "pnum")

/** A full-screen page with a Back button, a title, and a scrolling column of content. Pages open from the Menu and cover the tab bar. */
@Composable
fun PageScaffold(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxSize().background(PB.Backdrop).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconPill(PmIcons.Back, "Back", onClick = onBack)
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (actions != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
    }
}

/** The title block at the top of each tab: a small line above (the date or a hint), the big title, and round buttons on the right. */
@Composable
fun ScreenHeader(small: String, title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(small, fontSize = 13.sp, color = PB.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, letterSpacing = (-0.8).sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** A small rounded label. kind: 0 accent, 1 muted, 2 warning, 3 danger. */
@Composable
fun Tag(text: String, kind: Int = 0, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val (bg, fg) = when (kind) {
        1 -> PB.Chip to PB.Muted
        2 -> PB.Warn.copy(.16f) to PB.Warn
        3 -> PB.Danger.copy(.14f) to PB.Danger
        else -> PB.Soft to PB.Blue
    }
    Row(modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), fg)
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = fg)
    }
}

/** One "label ... value" line inside a [DetailBox]. */
@Composable
fun DetailRow(label: String, value: String, accent: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, fontSize = 13.sp, color = PB.Muted, modifier = Modifier.weight(1f))
    Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (accent) PB.Blue else PB.Ink, style = Pnum)
}

/** A soft inset box with a bold title, used for what-you-tapped details under a chart and for release notes. */
@Composable
fun DetailBox(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(PB.Chip).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Text(title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
    content()
}

/** A banner with a title, a sentence and an optional button. Used for permissions and for things that need the person's attention. */
@Composable
fun NoticeCard(title: String, text: String, button: String? = null, onClick: () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(PB.Soft).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
    Text(text, fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp)
    if (button != null) SmallButton(button, Modifier.fillMaxWidth().padding(top = 4.dp), onClick = onClick)
}

/** Shown where a list or chart has nothing to show yet. */
@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 12.dp), contentAlignment = Alignment.Center) {
    Text(text, fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/** A card with a small title on top. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = SoftCard(modifier.fillMaxWidth()) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionLabel(title) }
            trailing?.invoke()
        }
        content()
    }
}

/** A line of small print under a card's content. */
@Composable
fun Fine(text: String) = Text(text, fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp)

/** One app in the Usage list: letter avatar, name, a bar relative to the biggest app, and an estimated mAh with its share. */
@Composable
fun AppRow(app: AppShare, maxMah: Int, modifier: Modifier = Modifier) {
    val frac = if (maxMah > 0) (app.mAh.toFloat() / maxMah).coerceIn(0.03f, 1f) else 0.03f
    Row(modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Avatar(app.label.ifBlank { app.pkg }.take(1), PB.AvBg, 40.dp, PB.AvFg)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(app.label.ifBlank { app.pkg }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(6.dp)).background(PB.Seg)) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(PB.Blue))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("≈" + fmtMah(app.mAh), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink, style = Pnum)
            Text("${app.pct}%" + if (app.fgMs > 0) " · " + fmtDur(app.fgMs) else "", fontSize = 11.sp, color = PB.Muted, style = Pnum)
        }
    }
}

/** A row of equal stat boxes (the zip's [StatBox]). */
@Composable
fun StatRow(vararg items: Triple<String, String, String?>) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    items.forEach { (label, value, sub) -> StatBox(label, value, Modifier.weight(1f), sub = sub) }
}

/** Counts up each time the person comes back to the app (the activity resumed), so a screen can re-read things like permissions after Settings. */
@Composable
fun rememberResumeTick(): Int {
    val owner = LocalContext.current as? ComponentActivity
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val lc = owner?.lifecycle
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lc?.addObserver(ob)
        onDispose { lc?.removeObserver(ob) }
    }
    return tick
}

/** The time of day as "07:00". */
fun hourText(h: Int): String = String.format(java.util.Locale.US, "%02d:00", h.coerceIn(0, 24) % 24)

/** A small right-pointing chevron for rows that open something. */
@Composable
fun Chev() = Icon(PmIcons.Chevron, null, Modifier.size(18.dp), PB.Muted)

/** A big whole-number field with a unit after it. Only digits are accepted. */
@Composable
fun NumberField(value: String, onValue: (String) -> Unit, suffix: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).background(PB.Chip).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value, { v -> onValue(v.filter { it.isDigit() }.take(6)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, fontFeatureSettings = "pnum"), cursorBrush = SolidColor(PB.Blue), modifier = Modifier.weight(1f),
        )
        Text(suffix, color = PB.Muted, fontSize = 14.sp)
    }
}

// ---- time and number text (device language and clock settings)
fun clockText(t: Long): String = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(t))
fun dayText(t: Long): String = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(java.util.Date(t))
fun dateTimeText(t: Long): String = dayText(t) + ", " + clockText(t)
fun f1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
fun f2(v: Double): String = String.format(java.util.Locale.US, "%.2f", v)
fun thousands(v: Int): String = String.format(java.util.Locale.US, "%,d", v)
