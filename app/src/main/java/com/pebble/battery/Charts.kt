package com.pebble.battery

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Charts drawn with Canvas. They follow the zip's look: soft hairlines, rounded caps, one accent colour, and a smooth curve
 * (quadratic segments through the midpoints of the readings, the same shape the prototype images use).
 */

/** Builds the smooth path through [pts]. */
private fun smooth(pts: List<Offset>): Path {
    val p = Path()
    if (pts.isEmpty()) return p
    p.moveTo(pts[0].x, pts[0].y)
    if (pts.size == 2) { p.lineTo(pts[1].x, pts[1].y); return p }
    for (i in 1 until pts.size - 1) {
        val mx = (pts[i].x + pts[i + 1].x) / 2f; val my = (pts[i].y + pts[i + 1].y) / 2f
        p.quadraticBezierTo(pts[i].x, pts[i].y, mx, my)
    }
    p.lineTo(pts.last().x, pts.last().y)
    return p
}

/**
 * A line (and optional soft fill) of readings over time. [points] are (time in ms, value). The time axis runs from the first to the last point.
 * [yLabel] formats the three horizontal grid labels, [xLabel] the four labels under the chart.
 */
@Composable
fun LineChart(
    points: List<Pair<Long, Float>>, modifier: Modifier = Modifier, height: Dp = 160.dp,
    yMin: Float = 0f, yMax: Float = 100f, yLabel: (Float) -> String = { it.toInt().toString() }, xLabel: (Long) -> String = { "" },
    color: Color = PB.Blue, fill: Boolean = true, markLast: Boolean = true,
    xMin: Long? = null, xMax: Long? = null,           // a fixed time window: the line fills in from the right instead of stretching the points it has over the whole width
) {
    val measurer = rememberTextMeasurer()
    val hair = PB.Hairline; val card = PB.Card
    val style = TextStyle(fontSize = 10.sp, color = PB.Muted, fontFeatureSettings = "pnum")
    val data = remember(points) { points.sortedBy { it.first } }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val ticks = listOf(yMin, (yMin + yMax) / 2f, yMax)
        val labels = ticks.map { yLabel(it) }
        val widest = labels.maxOf { measurer.measure(it, style).size.width }
        val padL = widest + 8.dp.toPx(); val padR = 10.dp.toPx(); val padT = 8.dp.toPx(); val padB = 20.dp.toPx()
        val w = size.width - padL - padR; val h = size.height - padT - padB
        if (w <= 0f || h <= 0f) return@Canvas
        fun yOf(v: Float) = padT + (1f - ((v - yMin) / (yMax - yMin).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)) * h
        ticks.forEachIndexed { i, t ->
            val y = yOf(t)
            drawLine(hair, Offset(padL, y), Offset(size.width - padR, y), 1.dp.toPx())
            val m = measurer.measure(labels[i], style)
            drawText(measurer, labels[i], Offset(padL - 6.dp.toPx() - m.size.width, y - m.size.height / 2f), style)
        }
        if (data.isEmpty()) return@Canvas
        // a reading every second would be 600 points in 300 px and draw a smear: average neighbours down to one point about every 7 dp
        val shown = Insight.bucket(data, maxOf(3, (w / 7.dp.toPx()).toInt()))
        val x0 = xMin ?: shown.first().first; val x1 = xMax ?: shown.last().first
        fun xOf(t: Long) = if (x1 == x0) padL + w / 2f else padL + (t - x0).toFloat() / (x1 - x0).toFloat() * w
        val pts = shown.map { Offset(xOf(it.first), yOf(it.second)) }
        // x labels: four, spread over the width, kept inside the canvas
        if (x1 > x0) for (i in 0..3) {
            val t = x0 + (x1 - x0) * i / 3
            val txt = xLabel(t); if (txt.isEmpty()) continue
            val m = measurer.measure(txt, style)
            val cx = xOf(t).coerceIn(m.size.width / 2f, size.width - m.size.width / 2f)
            drawText(measurer, txt, Offset(cx - m.size.width / 2f, size.height - padB + 5.dp.toPx()), style)
        }
        if (pts.size >= 2) {
            val line = smooth(pts)
            if (fill) {
                val area = Path().apply { addPath(line); lineTo(pts.last().x, padT + h); lineTo(pts.first().x, padT + h); close() }
                drawPath(area, Brush.verticalGradient(listOf(color.copy(.24f), color.copy(0f)), startY = padT, endY = padT + h))
            }
            drawPath(line, color, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (markLast) {
            val l = pts.last()
            drawCircle(card, 7.dp.toPx(), l); drawCircle(color, 4.5.dp.toPx(), l)
        }
    }
}

/**
 * Bars with labels under them. A tap picks a bar ([onPick]); the picked bar is drawn in the strong accent, the others softer.
 * [floor] is the value that sits at the bottom (80 for health, so 86 and 94 look different).
 */
@Composable
fun BarChart(
    values: List<Float>, labels: List<String> = emptyList(), modifier: Modifier = Modifier, height: Dp = 130.dp,
    selected: Int? = null, floor: Float = 0f, onPick: ((Int) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val strong = PB.Blue; val soft = PB.Violet.copy(.34f)
    val style = TextStyle(fontSize = 10.sp, color = PB.Muted, fontFeatureSettings = "pnum")
    val max = (values.maxOrNull() ?: 1f).coerceAtLeast(floor + 0.001f)
    val tap = if (onPick == null) Modifier else Modifier.pointerInput(values.size) {
        detectTapGestures { o -> if (values.isNotEmpty()) onPick((o.x / (size.width / values.size)).toInt().coerceIn(0, values.size - 1)) }
    }
    Canvas(modifier.fillMaxWidth().height(height).then(tap)) {
        if (values.isEmpty()) return@Canvas
        val padB = if (labels.isNotEmpty()) 18.dp.toPx() else 0f
        val h = size.height - padB; val slot = size.width / values.size
        val bw = (slot * 0.6f).coerceAtMost(30.dp.toPx())
        values.forEachIndexed { i, v ->
            val frac = ((v - floor) / (max - floor)).coerceIn(0f, 1f)
            val bh = if (v <= floor) 2.dp.toPx() else (h * frac).coerceAtLeast(4.dp.toPx())
            val x = i * slot + (slot - bw) / 2f
            drawRoundRect(if (selected == i) strong else soft, Offset(x, h - bh), Size(bw, bh), CornerRadius(bw / 2.6f, bw / 2.6f))
            val lab = labels.getOrNull(i)
            if (!lab.isNullOrEmpty()) {
                val m = measurer.measure(lab, style)
                drawText(measurer, lab, Offset(i * slot + (slot - m.size.width) / 2f, h + 5.dp.toPx()), style)
            }
        }
    }
}

/** A ring with anything you like inside it. The arc animates to [progress] (0 to 1). */
@Composable
fun BigRing(progress: Float, size: Dp, modifier: Modifier = Modifier, stroke: Dp = 10.dp, color: Color = PB.Blue, content: @Composable BoxScope.() -> Unit = {}) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700), label = "bigRing")
    val track = PB.Chip
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val st = Stroke(stroke.toPx(), cap = StrokeCap.Round); val inset = stroke.toPx() / 2
            val a = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), a, style = st)
            if (p > 0.001f) drawArc(color, -90f, 360f * p, false, Offset(inset, inset), a, style = st)
        }
        content()
    }
}

/** One rounded bar split into coloured parts. The first of each pair is the share (any positive number). */
@Composable
fun SplitBar(parts: List<Pair<Float, Color>>, modifier: Modifier = Modifier, height: Dp = 14.dp) {
    val real = parts.filter { it.first > 0f }
    if (real.isEmpty()) {
        Box(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(PB.Seg))
        return
    }
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        real.forEach { (w, c) -> Box(Modifier.weight(w).fillMaxHeight().background(c)) }
    }
}

/** Dots with names, drawn under a [SplitBar]. */
@Composable
fun Legend(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    items.forEach { (name, c) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(c))
            Text(name, fontSize = 12.sp, color = PB.Muted)
        }
    }
}

/** A tiny line with no axes, for lists. */
@Composable
fun Sparkline(values: List<Float>, modifier: Modifier = Modifier, color: Color = PB.Blue) {
    Canvas(modifier.height(28.dp).fillMaxWidth()) {
        if (values.size < 2) return@Canvas
        val lo = values.min(); val hi = values.max(); val span = (hi - lo).coerceAtLeast(0.0001f)
        val pad = 3.dp.toPx()
        val pts = values.mapIndexed { i, v -> Offset(pad + i.toFloat() / (values.size - 1) * (size.width - pad * 2), pad + (1f - (v - lo) / span) * (size.height - pad * 2)) }
        drawPath(smooth(pts), color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
