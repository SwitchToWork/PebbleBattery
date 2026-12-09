package com.pebble.battery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.max

/*
 * Charts for the Insight pages, drawn with Canvas in the same style as Charts.kt: soft hairlines, rounded caps, one accent colour.
 * Charts.kt itself is not touched.
 */

private fun axisText(t: Long, spanMs: Long) = if (spanMs > 36 * 3_600_000L) dayText(t) else clockText(t)

/* PB.Muted is a @Composable getter, so the style has to be built inside composition, not in a property getter. */
@Composable
private fun axisStyle() = TextStyle(fontSize = 10.sp, color = PB.Muted, fontFeatureSettings = "pnum")

/**
 * The level as bars from [from] to [to]. Bars with `projected` set (after now) are drawn faint: they follow the current drain rate down to 0.
 */
@Composable
fun LevelBars(bars: List<Insight.LevelBar>, from: Long, to: Long, modifier: Modifier = Modifier, height: Dp = 170.dp, color: Color = PB.Blue) {
    val tm = rememberTextMeasurer()
    val hair = PB.Hairline; val style = axisStyle()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val left = 36.dp.toPx(); val right = 6.dp.toPx(); val top = 8.dp.toPx(); val bottom = 20.dp.toPx()
        val w = size.width - left - right; val h = size.height - top - bottom
        if (w <= 0f || h <= 0f) return@Canvas
        for (v in listOf(0, 50, 100)) {
            val y = top + h * (1f - v / 100f)
            drawLine(hair, Offset(left, y), Offset(size.width - right, y), 1.dp.toPx())
            val txt = "$v%"; val m = tm.measure(txt, style)
            drawText(tm, txt, Offset(left - 6.dp.toPx() - m.size.width, y - m.size.height / 2f), style)
        }
        // bars closer than 12 dp apart run together: join neighbours (average level) until each has room
        val g = max(1, ceil(12.dp.toPx() / (w / max(1, bars.size))).toInt())
        val shown = if (g <= 1) bars else bars.chunked(g).map { grp ->
            val real = grp.filter { it.level >= 0f }
            Insight.LevelBar(if (real.isEmpty()) -1f else real.map { it.level }.average().toFloat(), grp.last().projected)
        }
        val n = shown.size
        if (n > 0) {
            val slot = w / n; val bw = slot * 0.58f
            shown.forEachIndexed { i, b ->
                if (b.level < 0f) return@forEachIndexed
                val bh = max(h * b.level / 100f, 2.dp.toPx())
                drawRoundRect(
                    if (b.projected) color.copy(alpha = 0.26f) else color, Offset(left + slot * i + (slot - bw) / 2f, top + h - bh), Size(bw, bh), CornerRadius(bw / 2f),
                )
            }
        }
        val span = to - from
        if (span > 0) for (k in 0..3) {
            val txt = axisText(from + span * k / 3, span); val m = tm.measure(txt, style)
            drawText(tm, txt, Offset(left + w * k / 3f - m.size.width * k / 3f, size.height - bottom + 5.dp.toPx()), style)
        }
    }
}

/**
 * The level as a line from [from] to [to], with an optional dotted [projection] that carries on from the last reading to where the battery would be at the right edge.
 * [points] are (time, level 0 to 100).
 */
@Composable
fun LevelLine(
    points: List<Pair<Long, Float>>, from: Long, to: Long, modifier: Modifier = Modifier, height: Dp = 170.dp,
    projection: Pair<Long, Float>? = null, color: Color = PB.Blue,
) {
    val tm = rememberTextMeasurer()
    val hair = PB.Hairline; val card = PB.Card; val style = axisStyle()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val left = 36.dp.toPx(); val right = 10.dp.toPx(); val top = 8.dp.toPx(); val bottom = 20.dp.toPx()
        val w = size.width - left - right; val h = size.height - top - bottom
        val span = to - from
        if (w <= 0f || h <= 0f || span <= 0) return@Canvas
        fun xOf(t: Long) = left + ((t - from).toFloat() / span).coerceIn(0f, 1f) * w
        fun yOf(v: Float) = top + (1f - (v / 100f).coerceIn(0f, 1f)) * h
        for (v in listOf(0, 50, 100)) {
            val y = yOf(v.toFloat())
            drawLine(hair, Offset(left, y), Offset(size.width - right, y), 1.dp.toPx())
            val txt = "$v%"; val m = tm.measure(txt, style)
            drawText(tm, txt, Offset(left - 6.dp.toPx() - m.size.width, y - m.size.height / 2f), style)
        }
        for (k in 0..3) {
            val txt = axisText(from + span * k / 3, span); val m = tm.measure(txt, style)
            drawText(tm, txt, Offset(left + w * k / 3f - m.size.width * k / 3f, size.height - bottom + 5.dp.toPx()), style)
        }
        val data = points.filter { it.first in from..to }.sortedBy { it.first }
        if (data.size >= 2) {
            val pts = data.map { Offset(xOf(it.first), yOf(it.second)) }
            val line = Path().apply { moveTo(pts[0].x, pts[0].y); for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y) }
            val area = Path().apply { addPath(line); lineTo(pts.last().x, top + h); lineTo(pts.first().x, top + h); close() }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(.22f), color.copy(0f)), startY = top, endY = top + h))
            drawPath(line, color, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val last = data.lastOrNull()
        if (last != null && projection != null) {
            val a = Offset(xOf(last.first), yOf(last.second)); val b = Offset(xOf(projection.first), yOf(projection.second))
            val dash = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y) }
            drawPath(dash, color.copy(alpha = 0.55f), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 14f))))
        }
        if (last != null) {
            val l = Offset(xOf(last.first), yOf(last.second))
            drawCircle(card, 7.dp.toPx(), l); drawCircle(color, 4.5.dp.toPx(), l)
        }
    }
}

/**
 * The big chart on the Battery level page. Pinch to zoom, drag to move along the time axis. [view] is the part of [bounds] on screen; the page owns it
 * and gets every change through [onView]. The maths for zooming and moving is [Insight.zoom] and [Insight.pan].
 */
@Composable
fun ZoomLevelChart(
    points: List<Pair<Long, Float>>, view: Insight.View, bounds: Insight.View, onView: (Insight.View) -> Unit,
    modifier: Modifier = Modifier, height: Dp = 260.dp, color: Color = PB.Blue,
) {
    val tm = rememberTextMeasurer()
    val hair = PB.Hairline; val card = PB.Card; val style = axisStyle()
    val current by rememberUpdatedState(view)
    val push by rememberUpdatedState(onView)
    Canvas(
        modifier.fillMaxWidth().height(height).pointerInput(bounds) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                val w = size.width.toFloat()
                if (w > 0f) {
                    var v = current
                    if (zoom != 1f) v = Insight.zoom(v, zoom.toDouble(), (centroid.x / w).toDouble(), bounds)
                    if (pan.x != 0f) v = Insight.pan(v, (-pan.x / w).toDouble(), bounds)
                    if (v != current) push(v)
                }
            }
        },
    ) {
        val left = 40.dp.toPx(); val right = 10.dp.toPx(); val top = 8.dp.toPx(); val bottom = 22.dp.toPx()
        val w = size.width - left - right; val h = size.height - top - bottom
        val span = view.span
        if (w <= 0f || h <= 0f || span <= 0) return@Canvas
        fun xOf(t: Long) = left + (t - view.from).toFloat() / span * w
        fun yOf(v: Float) = top + (1f - (v / 100f).coerceIn(0f, 1f)) * h
        for (v in listOf(0, 25, 50, 75, 100)) {
            val y = yOf(v.toFloat())
            drawLine(hair, Offset(left, y), Offset(size.width - right, y), 1.dp.toPx())
            val txt = "$v%"; val m = tm.measure(txt, style)
            drawText(tm, txt, Offset(left - 6.dp.toPx() - m.size.width, y - m.size.height / 2f), style)
        }
        for (k in 0..4) {
            val x = left + w * k / 4f
            drawLine(hair, Offset(x, top), Offset(x, top + h), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
            val txt = axisText(view.from + span * k / 4, span); val m = tm.measure(txt, style)
            drawText(tm, txt, Offset(x - m.size.width * k / 4f, size.height - bottom + 5.dp.toPx()), style)
        }
        // only what is on screen (plus one point either side so the line reaches the edges), thinned to what a phone can show
        val margin = span / 20
        val inView = points.filter { it.first in (view.from - margin)..(view.to + margin) }
        val data = Insight.bucket(inView, max(3, (w / 4.dp.toPx()).toInt()))
        if (data.size >= 2) {
            val clipLeft = left; val clipRight = size.width - right
            val pts = data.map { Offset(xOf(it.first).coerceIn(clipLeft, clipRight), yOf(it.second)) }
            val line = Path().apply { moveTo(pts[0].x, pts[0].y); for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y) }
            val area = Path().apply { addPath(line); lineTo(pts.last().x, top + h); lineTo(pts.first().x, top + h); close() }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(.20f), color.copy(0f)), startY = top, endY = top + h))
            drawPath(line, color, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (view.to >= bounds.to) { val l = pts.last(); drawCircle(card, 7.dp.toPx(), l); drawCircle(color, 4.5.dp.toPx(), l) }
        }
    }
}

/** One row of the timeline: an icon and a name above a bar that is filled where [segs] say so. */
@Composable
fun TrackRow(title: String, icon: ImageVector, segs: List<Insight.Seg>, from: Long, to: Long, color: Color, total: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(14.dp), color)
            }
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink, modifier = Modifier.weight(1f))
            Text(total, fontSize = 12.sp, color = PB.Muted, style = Pnum)
        }
        val track = PB.Chip
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val r = size.height / 2f
            drawRoundRect(track, Offset.Zero, size, CornerRadius(r))
            val span = to - from
            if (span <= 0) return@Canvas
            for (s in segs) {
                val x0 = ((s.from - from).toFloat() / span).coerceIn(0f, 1f) * size.width
                val x1 = ((s.to - from).toFloat() / span).coerceIn(0f, 1f) * size.width
                if (x1 > x0) drawRoundRect(color, Offset(x0, 0f), Size(max(x1 - x0, 3.dp.toPx()), size.height), CornerRadius(r))
            }
        }
    }
}
