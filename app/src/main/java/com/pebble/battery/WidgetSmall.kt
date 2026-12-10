package com.pebble.battery

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min

/**
 * The sizes a widget can be placed in. [Default] is the size each widget already had (2 × 2, 4 × 1 or 4 × 2, and 2 × 1 for Temperature and Time left).
 * [Wide] is 2 × 1 and [Tiny] is 1 × 1. [wDp] and [hDp] are the nominal size used for the preview on the Widgets page and as a fallback
 * when the launcher does not report one.
 */
enum class WidgetSize(val label: String, val wDp: Int, val hDp: Int) {
    Default("Default", 0, 0), Wide("2 × 1", 150, 72), Tiny("1 × 1", 64, 64)
}

/** Temperature and Time left were already 2 × 1, so for them the 2 × 1 widget is the one they always had. */
val WidgetKind.alreadyWide: Boolean get() = this == WidgetKind.Temp || this == WidgetKind.TimeLeft

/** The size that is really drawn and registered for [size]: 2 × 1 of an already-2 × 1 widget is its [WidgetSize.Default]. */
fun WidgetKind.resolve(size: WidgetSize): WidgetSize = if (size == WidgetSize.Wide && alreadyWide) WidgetSize.Default else size

/** Width and height in dp to draw this widget at when the launcher has not said how big it is. */
fun WidgetKind.dims(size: WidgetSize): Pair<Int, Int> { val s = resolve(size); return if (s == WidgetSize.Default) wDp to hDp else s.wDp to s.hDp }

/**
 * The 2 × 1 and 1 × 1 drawings of every widget. They are laid out in a small design space (about 150 × 70 for 2 × 1, 64 × 64 for 1 × 1) that is
 * scaled to whatever size the launcher gives the widget, so the type stays in proportion on any phone. The look (card, colours, type, ring and
 * bar styles) comes from [WidgetRender], the same as the larger widgets.
 */
internal object WidgetSmall {
    fun draw(ctx: Context, c: Canvas, pen: WidgetRender.Pen, k: WidgetRender.Ink, kind: WidgetKind, size: WidgetSize, cur: Sample?, w: Float, h: Float) {
        val isTiny = size == WidgetSize.Tiny
        val s = if (isTiny) min(w, h) / 64f else min(w / 150f, h / 70f)
        c.save(); c.scale(s, s)
        val bw = w / s; val bh = h / s
        try { if (isTiny) oneByOne(ctx, c, pen, k, kind, cur, bw, bh) else twoByOne(ctx, c, pen, k, kind, cur, bw, bh) } finally { c.restore() }
    }

    private val CENTER = Paint.Align.CENTER
    private val RIGHT = Paint.Align.RIGHT

    private fun timeText(cur: Sample?): String? =
        if (cur != null && cur.plugged) { if (cur.status == STATUS_FULL) "Full" else Hub.ttf?.let { fmtMin(it.offMin) + " to full" } }
        else Hub.drain?.minLeft?.let { fmtMin(it) + " left" }

    /** The first charge session on record (the running one while plugged in), or null. */
    private fun chargeSession(): Session? = Hub.liveSession?.takeIf { it.isCharge } ?: Hub.sessionsOf(KIND_CHARGE).lastOrNull()

    private fun sessionEnd(s: Session, cur: Sample?): Int = if (s.open && cur != null) cur.level else s.endLevel

    /** Bluetooth devices to show: connected ones first, refreshed once when the list is empty and the permission is there. */
    private fun devices(ctx: Context): List<BtDevice> {
        if (BtBattery.list.isEmpty() && BtBattery.hasPermission(ctx)) try { BtBattery.refresh(ctx) } catch (e: Exception) { }
        val all = BtBattery.list
        return all.filter { it.connected }.ifEmpty { all }
    }

    private fun measure(pen: WidgetRender.Pen, s: String, size: Float, strong: Boolean): Float {
        pen.p.reset(); pen.p.typeface = if (strong) pen.bold else pen.regular; pen.p.textSize = size
        return pen.p.measureText(s)
    }

    /** [s] cut with an ellipsis so that it is at most [maxW] wide at [size]. Used with the smallest size the text may shrink to, so a name is only cut when shrinking cannot make it fit. */
    private fun ellipsize(pen: WidgetRender.Pen, s: String, size: Float, strong: Boolean, maxW: Float): String {
        if (measure(pen, s, size, strong) <= maxW) return s
        var t = s
        while (t.length > 1 && measure(pen, t.trimEnd() + "…", size, strong) > maxW) t = t.dropLast(1)
        return t.trimEnd() + "…"
    }

    private fun noDevices(ctx: Context, c: Canvas, pen: WidgetRender.Pen, k: WidgetRender.Ink, cx: Float, cy: Float, size: Float, maxW: Float) {
        val allowed = BtBattery.hasPermission(ctx)
        pen.text(c, if (allowed) "No devices" else "Open the app", cx, cy - 1f, size, k.ink, true, CENTER, maxW)
        pen.text(c, if (allowed) "paired yet" else "to allow", cx, cy + size, size - 3f, k.muted, false, CENTER, maxW)
    }

    /** The last 24 hours of battery level as a filled line. False when there are too few readings yet. */
    private fun spark(c: Canvas, k: WidgetRender.Ink, left: Float, top: Float, right: Float, bottom: Float, stroke: Float): Boolean {
        val pts = Hub.samples.filter { it.t >= System.currentTimeMillis() - 24 * 3_600_000L }
        if (pts.size < 2) return false
        val step = max(1, pts.size / 90)
        val use = pts.filterIndexed { i, _ -> i % step == 0 || i == pts.size - 1 }
        val x0 = use.first().t; val x1 = max(use.last().t, x0 + 1)
        val xy = use.map { (left + (it.t - x0).toFloat() / (x1 - x0) * (right - left)) to (bottom - it.level / 100f * (bottom - top)) }
        val line = Path(); line.moveTo(xy[0].first, xy[0].second)
        for (i in 1 until xy.size - 1) line.quadTo(xy[i].first, xy[i].second, (xy[i].first + xy[i + 1].first) / 2, (xy[i].second + xy[i + 1].second) / 2)
        line.lineTo(xy.last().first, xy.last().second)
        val area = Path(line); area.lineTo(xy.last().first, bottom); area.lineTo(xy[0].first, bottom); area.close()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, top, 0f, bottom, (k.accent and 0x00FFFFFF) or 0x55000000, k.accent and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawPath(area, p)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = k.accent
        c.drawPath(line, p)
        return true
    }

    // ------------------------------------------------------------------------------------------------------------ 1 x 1 (design space 64 x 64 or a little taller)
    private fun oneByOne(ctx: Context, c: Canvas, pen: WidgetRender.Pen, k: WidgetRender.Ink, kind: WidgetKind, cur: Sample?, W: Float, H: Float) {
        val cx = W / 2; val cy = H / 2; val mw = W - 10f; val st = Hub.settings
        fun label(s: String, y: Float) = pen.text(c, s, cx, y, 9f, k.muted, false, CENTER, mw)
        fun big(s: String, y: Float, size: Float) = pen.text(c, s, cx, y, size, k.ink, true, CENTER, mw)
        val lvl = cur?.level ?: 0
        when (kind) {
            WidgetKind.LevelRing -> {
                val r = min(W, H) / 2f - 8f; val on = cur != null && cur.plugged
                pen.ring(c, cx, cy, r, 5.5f, lvl / 100f, k.track, WidgetRender.levelColor(k, cur))
                pen.text(c, if (cur != null) "${cur.level}%" else "–", cx, cy + if (on) 8f else 6f, 16f, k.ink, true, CENTER, r * 1.4f)
                if (on) pen.bolt(c, cx, cy - 11f, 8f, k.accent)
            }
            WidgetKind.LevelBar -> {
                label(WidgetRender.stateText(cur), cy - 15f)
                big(if (cur != null) "$lvl%" else "–", cy + 8f, 20f)
                val x0 = 10f; val x1 = W - 10f; val y0 = cy + 17f
                pen.fill(c, RectF(x0, y0, x1, y0 + 6f), 3f, k.track)
                if (lvl > 0) pen.fill(c, RectF(x0, y0, x0 + max(6f, (x1 - x0) * lvl / 100f), y0 + 6f), 3f, WidgetRender.levelColor(k, cur))
            }
            WidgetKind.Speed -> {
                val on = cur != null && cur.plugged
                pen.bolt(c, cx, cy - 17f, 14f, if (on) k.accent else k.muted)
                big(if (cur != null) fmtW(cur.watts) else "–", cy + 9f, 16f)
                label(if (on) "Charging" else "On battery", cy + 23f)
            }
            WidgetKind.Temp -> {
                label("Temperature", cy - 11f)
                big(cur?.let { fmtTemp(it.tenthC, st.tempF) } ?: "–", cy + 11f, 20f)
            }
            WidgetKind.Health -> {
                val hl = Hub.health
                label("Health", cy - 14f)
                big(if (hl.percent > 0) "${hl.percent}%" else "–", cy + 8f, 22f)
                label(if (hl.capMah > 0) thousands(hl.capMah) + " mAh" else "still learning", cy + 22f)
            }
            WidgetKind.TimeLeft -> {
                val charging = cur != null && cur.plugged
                val t = Hub.ttf; val d = Hub.drain
                val v = if (charging) (if (cur!!.status == STATUS_FULL) "Full" else t?.let { fmtMin(it.offMin) } ?: "–") else d?.minLeft?.let { fmtMin(it) } ?: "–"
                label(if (charging) "To full" else "Time left", cy - 10f)
                big(v, cy + 12f, 18f)
            }
            WidgetKind.Screen -> {
                label("Screen on", cy - 14f)
                big(fmtDur(Hub.today.onMs), cy + 9f, 19f)
                label("today", cy + 23f)
            }
            WidgetKind.Drain -> {
                pen.text(c, if (cur != null) "$lvl%" else "–", 9f, 19f, 15f, k.ink, true, maxW = 30f)
                pen.text(c, "24 h", W - 9f, 18f, 8f, k.muted, false, RIGHT)
                if (!spark(c, k, 9f, 28f, W - 9f, H - 10f, 2f)) pen.text(c, "Filling in", cx, (28f + H - 10f) / 2f + 3f, 9f, k.muted, false, CENTER, mw)
            }
            WidgetKind.Session -> {
                val s = chargeSession()
                label(if (s != null && s.open) "Charging now" else "Last charge", cy - 16f)
                if (s == null) big("None yet", cy + 6f, 13f)
                else {
                    big("${s.startLevel}→${sessionEnd(s, cur)}%", cy + 5f, 15f)
                    label(if (s.mAh != 0) "+" + thousands(kotlin.math.abs(s.mAh)) + " mAh" else fmtDur(s.ms), cy + 20f)
                }
            }
            WidgetKind.Combo -> {
                val r = 14f; val ry = cy - 10f; val on = cur != null && cur.plugged
                pen.ring(c, cx, ry, r, 4.5f, lvl / 100f, k.track, WidgetRender.levelColor(k, cur))
                pen.text(c, if (cur != null) "${cur.level}" else "–", cx, ry + 4.5f, 13f, k.ink, true, CENTER, r * 1.35f)
                label(if (on) fmtW(cur!!.watts) else cur?.let { fmtTemp(it.tenthC, st.tempF) } ?: "", cy + 15f)
                label(timeText(cur) ?: "", cy + 25f)
            }
            WidgetKind.Bluetooth -> {
                val d = devices(ctx).let { l -> l.firstOrNull { it.level >= 0 } ?: l.firstOrNull() }
                if (d == null) { noDevices(ctx, c, pen, k, cx, cy, 11f, mw); return }
                pen.text(c, ellipsize(pen, d.name, 8f, false, mw), cx, cy - 14f, 10f, k.muted, false, CENTER, mw)
                big(if (d.level >= 0) "${d.level}%" else "–", cy + 9f, 20f)
                if (d.level >= 0) {
                    val x0 = 12f; val x1 = W - 12f; val y0 = cy + 17f; val col = if (d.level < 20) k.danger else k.accent
                    pen.fill(c, RectF(x0, y0, x1, y0 + 4f), 2f, k.track)
                    if (d.level > 0) pen.fill(c, RectF(x0, y0, x0 + max(4f, (x1 - x0) * d.level / 100f), y0 + 4f), 2f, col)
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------ 2 x 1 (design space 150 x 70 or larger)
    private fun twoByOne(ctx: Context, c: Canvas, pen: WidgetRender.Pen, k: WidgetRender.Ink, kind: WidgetKind, cur: Sample?, W: Float, H: Float) {
        val pad = 12f; val cy = H / 2; val st = Hub.settings
        val lvl = cur?.level ?: 0
        val lvlColor = WidgetRender.levelColor(k, cur)
        when (kind) {
            WidgetKind.LevelRing -> {
                val r = min(H / 2f - 10f, 26f); val cx = pad + r + 2f; val x = cx + r + 14f; val mw = W - x - pad
                pen.ring(c, cx, cy, r, 7f, lvl / 100f, k.track, lvlColor)
                if (cur != null && cur.plugged) pen.bolt(c, cx, cy, r * 0.8f, k.accent)
                pen.text(c, if (cur != null) "${cur.level}%" else "–", x, cy + 3f, 26f, k.ink, true, maxW = mw)
                pen.text(c, WidgetRender.stateText(cur), x, cy + 19f, 10f, k.muted, maxW = mw)
            }
            WidgetKind.LevelBar -> {
                pen.text(c, if (cur != null) "$lvl%" else "–", pad, cy - 3f, 24f, k.ink, true, maxW = 64f)
                val watts = cur != null && cur.plugged && (cur.charging || cur.mA > 0)
                val right = if (watts) fmtW(cur!!.watts) else WidgetRender.stateText(cur)
                pen.text(c, right, W - pad, cy - 5f, 10f, k.muted, false, RIGHT, W - 2 * pad - 70f)
                if (watts) pen.bolt(c, W - pad - measure(pen, right, 10f, false) - 7f, cy - 8.5f, 11f, k.accent)
                val y0 = cy + 8f
                pen.fill(c, RectF(pad, y0, W - pad, y0 + 10f), 5f, k.track)
                if (lvl > 0) pen.fill(c, RectF(pad, y0, pad + max(10f, (W - 2 * pad) * lvl / 100f), y0 + 10f), 5f, lvlColor)
            }
            WidgetKind.Speed -> {
                val on = cur != null && cur.plugged; val x = pad + 30f; val mw = W - x - pad
                pen.bolt(c, pad + 10f, cy, 26f, if (on) k.accent else k.muted)
                pen.text(c, if (cur != null) fmtW(cur.watts) else "–", x, cy + 3f, 24f, k.ink, true, maxW = mw)
                pen.text(c, if (cur == null) "" else if (on) fmtMa(cur.mA) + " · Charging" else "On battery", x, cy + 19f, 10f, k.muted, maxW = mw)
            }
            WidgetKind.Temp -> {   // already 2 × 1: the original widget is used, but keep a sensible drawing if this is ever reached
                pen.text(c, cur?.let { fmtTemp(it.tenthC, st.tempF) } ?: "–", pad, cy + 6f, 26f, k.ink, true, maxW = W - 2 * pad)
                pen.text(c, "Battery temperature", pad, cy + 22f, 10f, k.muted, maxW = W - 2 * pad)
            }
            WidgetKind.Health -> {
                val hl = Hub.health; val r = min(H / 2f - 10f, 24f); val rx = W - pad - r - 2f
                pen.text(c, "Health", pad, cy - 8f, 11f, k.muted)
                pen.text(c, if (hl.percent > 0) "${hl.percent}%" else "–", pad, cy + 17f, 28f, k.ink, true, maxW = rx - r - pad - 8f)
                pen.ring(c, rx, cy, r, 6f, hl.percent / 100f, k.track, k.accent)
                if (hl.capMah > 0) {
                    pen.text(c, thousands(hl.capMah), rx, cy + 1f, 10f, k.ink, true, CENTER, r * 1.5f)
                    pen.text(c, "mAh", rx, cy + 11f, 8f, k.muted, false, CENTER)
                }
            }
            WidgetKind.TimeLeft -> {   // already 2 × 1, see Temp
                val charging = cur != null && cur.plugged
                val v = if (charging) (if (cur!!.status == STATUS_FULL) "Full" else Hub.ttf?.let { fmtMin(it.offMin) } ?: "–") else Hub.drain?.minLeft?.let { fmtMin(it) } ?: "–"
                pen.text(c, if (charging) "To full" else "Time left", pad, cy - 6f, 11f, k.muted)
                pen.text(c, v, pad, cy + 20f, 26f, k.ink, true, maxW = W - 2 * pad)
            }
            WidgetKind.Screen -> {
                pen.text(c, "Screen on today", pad, cy - 8f, 11f, k.muted, maxW = W - 2 * pad)
                pen.text(c, fmtDur(Hub.today.onMs), pad, cy + 18f, 28f, k.ink, true, maxW = W - 2 * pad)
            }
            WidgetKind.Drain -> {
                val d = Hub.drain
                pen.text(c, if (cur != null) "$lvl%" else "–", pad, 24f, 20f, k.ink, true, maxW = 56f)
                pen.text(c, if (cur != null && cur.plugged) "Charging" else if (d != null) f1(d.pctPerH) + "% an hour" else "Measuring…", W - pad, 22f, 10f, k.muted, false, RIGHT, W - 2 * pad - 60f)
                val top = 32f; val bottom = H - 10f
                if (!spark(c, k, pad, top, W - pad, bottom, 2.2f)) pen.text(c, "Fills in as readings come in", W / 2, (top + bottom) / 2 + 3f, 10f, k.muted, false, CENTER, W - 2 * pad)
            }
            WidgetKind.Session -> {
                val s = chargeSession(); val mw = W - 2 * pad
                pen.text(c, if (s != null && s.open) "Charging now" else "Last charge", pad, cy - 14f, 10f, k.muted, maxW = mw)
                if (s == null) pen.text(c, "No charge yet", pad, cy + 8f, 18f, k.ink, true, maxW = mw)
                else {
                    pen.text(c, "${s.startLevel} → ${sessionEnd(s, cur)}%", pad, cy + 8f, 22f, k.ink, true, maxW = mw)
                    val detail = listOfNotNull(if (s.mAh != 0) "+" + thousands(kotlin.math.abs(s.mAh)) + " mAh" else fmtDur(s.ms), if (s.score > 0) "Score ${s.score}" else null).joinToString(" · ")
                    pen.text(c, detail, pad, cy + 23f, 10f, k.muted, maxW = mw)
                }
            }
            WidgetKind.Combo -> {
                val r = min(H / 2f - 10f, 22f); val cx = pad + r + 2f; val x = cx + r + 12f; val mw = W - x - pad
                pen.ring(c, cx, cy, r, 6f, lvl / 100f, k.track, lvlColor)
                pen.text(c, if (cur != null) "${cur.level}%" else "–", cx, cy + 5f, 14f, k.ink, true, CENTER, r * 1.5f)
                pen.text(c, WidgetRender.stateText(cur), x, cy - 9f, 13f, k.ink, true, maxW = mw)
                val line2 = listOfNotNull(cur?.let { fmtTemp(it.tenthC, st.tempF) }, if (cur != null && cur.plugged) fmtW(cur.watts) else null).joinToString(" · ")
                pen.text(c, line2, x, cy + 5f, 10f, k.muted, maxW = mw)
                pen.text(c, timeText(cur) ?: "", x, cy + 18f, 10f, k.muted, maxW = mw)
            }
            WidgetKind.Bluetooth -> {
                val list = devices(ctx).take(if (H >= 90f) 3 else 2)
                if (list.isEmpty()) { noDevices(ctx, c, pen, k, W / 2, cy, 13f, W - 2 * pad); return }
                val rowH = (H - 16f) / list.size
                list.forEachIndexed { i, d ->
                    val base = 8f + i * rowH + rowH / 2f
                    pen.text(c, ellipsize(pen, d.name, 9f, true, W - 2 * pad - 44f), pad, base, 12f, k.ink, true, maxW = W - 2 * pad - 44f)
                    pen.text(c, if (d.level >= 0) "${d.level}%" else "–", W - pad, base, 12f, if (d.level in 0..19) k.danger else k.ink, true, RIGHT)
                    pen.fill(c, RectF(pad, base + 5f, W - pad, base + 9f), 2f, k.track)
                    if (d.level > 0) pen.fill(c, RectF(pad, base + 5f, pad + max(4f, (W - 2 * pad) * d.level / 100f), base + 9f), 2f, if (d.level < 20) k.danger else k.accent)
                }
            }
        }
    }
}
