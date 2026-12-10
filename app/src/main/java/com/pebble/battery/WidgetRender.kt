package com.pebble.battery

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The 11 home-screen widgets. [wDp] and [hDp] are the default size, also used for the preview on the Widgets page. */
enum class WidgetKind(val label: String, val size: String, val wDp: Int, val hDp: Int) {
    LevelRing("Level ring", "2 × 2", 110, 110), LevelBar("Level bar", "4 × 1", 250, 56), Speed("Charging speed", "2 × 2", 110, 110),
    Temp("Temperature", "2 × 1", 110, 56), Health("Health", "2 × 2", 110, 110), TimeLeft("Time left", "2 × 1", 110, 56),
    Screen("Screen time", "2 × 2", 110, 110), Drain("Drain graph", "4 × 2", 250, 110), Session("Charge summary", "2 × 2", 110, 110),
    Combo("Everything", "4 × 2", 250, 110), Bluetooth("Bluetooth", "4 × 2", 250, 110),
}

/**
 * Draws a widget into a Bitmap with Canvas (in dp units), using the app's theme and accent. Every widget is one ImageView, so the look is exactly
 * the app's and no widget layout can drift from it. The same function draws the previews on the Widgets page.
 */
object WidgetRender {
    internal class Ink(val card: Int, val ink: Int, val muted: Int, val accent: Int, val track: Int, val warn: Int, val danger: Int)

    internal fun ink(ctx: Context): Ink {
        val s = Hub.settings
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val p = buildPal(s.theme, s.accent, s.customAccent, null, night)
        return Ink(p.card.toArgb(), p.ink.toArgb(), p.muted.toArgb(), p.accentD.toArgb(), p.seg.toArgb(), p.warn.toArgb(), p.danger.toArgb())
    }

    internal class Pen(ctx: Context) {
        val regular: Typeface = try { ResourcesCompat.getFont(ctx, R.font.onegit_sans) ?: Typeface.DEFAULT } catch (e: Exception) { Typeface.DEFAULT }
        val bold: Typeface = Typeface.create(regular, Typeface.BOLD)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        /** Draws [s] with its baseline at [y]. When [maxW] is set the text shrinks until it fits. */
        fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, strong: Boolean = false, align: Paint.Align = Paint.Align.LEFT, maxW: Float = 0f) {
            p.reset(); p.isAntiAlias = true; p.typeface = if (strong) bold else regular; p.color = color; p.textAlign = align; p.fontFeatureSettings = "pnum"
            var sz = size; p.textSize = sz
            if (maxW > 0f) while (p.measureText(s) > maxW && sz > 7f) { sz -= 0.5f; p.textSize = sz }
            c.drawText(s, x, y, p)
        }

        fun fill(c: Canvas, r: RectF, rad: Float, color: Int) { p.reset(); p.isAntiAlias = true; p.color = color; c.drawRoundRect(r, rad, rad, p) }

        fun ring(c: Canvas, cx: Float, cy: Float, r: Float, stroke: Float, progress: Float, track: Int, color: Int) {
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND
            val box = RectF(cx - r, cy - r, cx + r, cy + r)
            p.color = track; c.drawArc(box, 0f, 360f, false, p)
            if (progress > 0.004f) { p.color = color; c.drawArc(box, -90f, 360f * progress.coerceIn(0f, 1f), false, p) }
        }

        fun bolt(c: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
            val pts = floatArrayOf(0.58f, 0f, 0.12f, 0.58f, 0.44f, 0.58f, 0.36f, 1f, 0.88f, 0.38f, 0.56f, 0.38f)
            val path = Path()
            for (i in 0 until 6) { val x = cx + (pts[i * 2] - 0.5f) * size * 0.8f; val y = cy + (pts[i * 2 + 1] - 0.5f) * size; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            path.close()
            p.reset(); p.isAntiAlias = true; p.color = color; p.style = Paint.Style.FILL; c.drawPath(path, p)
        }
    }

    internal fun stateText(cur: Sample?): String = when {
        cur == null -> "Waiting"
        cur.plugged && cur.status == STATUS_FULL -> "Full"
        cur.plugged && (cur.charging || cur.mA > 0) -> "Charging"
        cur.plugged -> "Plugged in"
        else -> "On battery"
    }

    internal fun levelColor(k: Ink, cur: Sample?): Int = when {
        cur == null || cur.plugged -> k.accent
        cur.level <= 10 -> k.danger
        cur.level <= 20 -> k.warn
        else -> k.accent
    }

    fun bitmap(ctx: Context, kind: WidgetKind, wDp: Int, hDp: Int, size: WidgetSize = WidgetSize.Default): Bitmap {
        val dens = ctx.resources.displayMetrics.density
        val w = wDp.coerceIn(40, 420).toFloat(); val h = hDp.coerceIn(40, 420).toFloat()
        val bmp = Bitmap.createBitmap((w * dens).roundToInt().coerceAtLeast(1), (h * dens).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); c.scale(dens, dens)
        val k = ink(ctx); val pen = Pen(ctx); val st = Hub.settings
        val cur = Hub.cur ?: try { Sampler.read(ctx, Hub.cal, st.calib, st.designMah) } catch (e: Exception) { null }
        pen.fill(c, RectF(0f, 0f, w, h), min(28f, min(w, h) / 2.3f), k.card)
        if (size != WidgetSize.Default) { WidgetSmall.draw(ctx, c, pen, k, kind, size, cur, w, h); return bmp }
        val pad = 14f
        when (kind) {
            WidgetKind.LevelRing -> {
                val r = min(w, h) / 2f - pad
                pen.ring(c, w / 2, h / 2, r, 9f, (cur?.level ?: 0) / 100f, k.track, levelColor(k, cur))
                pen.text(c, if (cur != null) "${cur.level}%" else "–", w / 2, h / 2 + 8f, 26f, k.ink, true, Paint.Align.CENTER, r * 1.3f)
                if (cur != null && cur.plugged) pen.bolt(c, w / 2, h / 2 + 24f, 14f, k.accent)
            }
            WidgetKind.LevelBar -> {
                val lvl = cur?.level ?: 0
                pen.text(c, if (cur != null) "$lvl%" else "–", pad, h / 2 + 8f, 24f, k.ink, true, maxW = 64f)
                val bx = pad + 70f; val bw = w - bx - pad
                pen.text(c, stateText(cur) + if (cur != null && cur.plugged) " · " + fmtW(cur.watts) else "", bx, h / 2 - 8f, 11f, k.muted, maxW = bw)
                pen.fill(c, RectF(bx, h / 2 + 2f, bx + bw, h / 2 + 12f), 5f, k.track)
                if (lvl > 0) pen.fill(c, RectF(bx, h / 2 + 2f, bx + max(10f, bw * lvl / 100f), h / 2 + 12f), 5f, levelColor(k, cur))
            }
            WidgetKind.Speed -> {
                val on = cur != null && cur.plugged
                pen.bolt(c, w / 2, 30f, 22f, if (on) k.accent else k.muted)
                pen.text(c, if (cur != null) fmtW(cur.watts) else "–", w / 2, h / 2 + 14f, 24f, k.ink, true, Paint.Align.CENTER, w - 2 * pad)
                pen.text(c, if (cur != null) fmtMa(cur.mA) else "", w / 2, h / 2 + 32f, 11f, k.muted, false, Paint.Align.CENTER, w - 2 * pad)
                pen.text(c, if (on) "Charging" else "On battery", w / 2, h - 10f, 10f, k.muted, false, Paint.Align.CENTER, w - 2 * pad)
            }
            WidgetKind.Temp -> {
                pen.text(c, cur?.let { fmtTemp(it.tenthC, st.tempF) } ?: "–", pad, h / 2 + 4f, 22f, k.ink, true, maxW = w - 2 * pad)
                pen.text(c, "Battery temperature", pad, h / 2 + 20f, 10f, k.muted, maxW = w - 2 * pad)
            }
            WidgetKind.Health -> {
                val hl = Hub.health
                pen.text(c, "Health", w / 2, 24f, 11f, k.muted, false, Paint.Align.CENTER)
                pen.text(c, if (hl.percent > 0) "${hl.percent}%" else "–", w / 2, h / 2 + 12f, 30f, k.ink, true, Paint.Align.CENTER, w - 2 * pad)
                pen.text(c, if (hl.capMah > 0) thousands(hl.capMah) + " mAh" else "still learning", w / 2, h / 2 + 32f, 11f, k.muted, false, Paint.Align.CENTER, w - 2 * pad)
            }
            WidgetKind.TimeLeft -> {
                val charging = cur != null && cur.plugged
                val t = Hub.ttf; val d = Hub.drain
                val big = if (charging) (if (cur!!.status == STATUS_FULL) "Full" else t?.let { fmtMin(it.offMin) } ?: "–") else d?.minLeft?.let { fmtMin(it) } ?: "–"
                pen.text(c, if (charging) "To full" else "Time left", pad, h / 2 - 4f, 10f, k.muted)
                pen.text(c, big, pad, h / 2 + 18f, 20f, k.ink, true, maxW = w - 2 * pad)
            }
            WidgetKind.Screen -> {
                val sp = Hub.today
                pen.text(c, "Screen on", w / 2, 28f, 11f, k.muted, false, Paint.Align.CENTER)
                pen.text(c, fmtDur(sp.onMs), w / 2, h / 2 + 12f, 24f, k.ink, true, Paint.Align.CENTER, w - 2 * pad)
                pen.text(c, "today", w / 2, h / 2 + 32f, 11f, k.muted, false, Paint.Align.CENTER)
            }
            WidgetKind.Drain -> drainChart(c, pen, k, cur, w, h)
            WidgetKind.Session -> {
                val s = Hub.liveSession?.takeIf { it.isCharge } ?: Hub.sessionsOf(KIND_CHARGE).lastOrNull()
                pen.text(c, if (s != null && s.open) "Charging now" else "Last charge", w / 2, 26f, 11f, k.muted, false, Paint.Align.CENTER)
                if (s == null) pen.text(c, "No charge yet", w / 2, h / 2 + 6f, 14f, k.ink, true, Paint.Align.CENTER, w - 2 * pad)
                else {
                    pen.text(c, "${s.startLevel} → ${if (s.open && cur != null) cur.level else s.endLevel}%", w / 2, h / 2 + 8f, 20f, k.ink, true, Paint.Align.CENTER, w - 2 * pad)
                    pen.text(c, if (s.mAh != 0) "+" + thousands(kotlin.math.abs(s.mAh)) + " mAh" else fmtDur(s.ms), w / 2, h / 2 + 28f, 11f, k.muted, false, Paint.Align.CENTER, w - 2 * pad)
                    if (s.score > 0) pen.text(c, "Score ${s.score}", w / 2, h - 10f, 11f, k.accent, true, Paint.Align.CENTER)
                }
            }
            WidgetKind.Combo -> {
                val r = min(h / 2f - pad, 40f); val cx = pad + r + 2f
                pen.ring(c, cx, h / 2, r, 8f, (cur?.level ?: 0) / 100f, k.track, levelColor(k, cur))
                pen.text(c, if (cur != null) "${cur.level}%" else "–", cx, h / 2 + 7f, 20f, k.ink, true, Paint.Align.CENTER, r * 1.4f)
                val x = cx + r + 18f; val mw = w - x - pad
                pen.text(c, stateText(cur) + if (cur != null && cur.plugged) " · " + fmtW(cur.watts) else "", x, h / 2 - 14f, 15f, k.ink, true, maxW = mw)
                val line2 = listOfNotNull(cur?.let { fmtTemp(it.tenthC, st.tempF) }, if (cur != null && cur.plugged) Hub.ttf?.let { fmtMin(it.offMin) + " to full" } else Hub.drain?.minLeft?.let { fmtMin(it) + " left" }).joinToString(" · ")
                pen.text(c, line2, x, h / 2 + 4f, 12f, k.muted, maxW = mw)
                pen.text(c, if (Hub.health.percent > 0) "Health ${Hub.health.percent}%" else "Health: still learning", x, h / 2 + 22f, 12f, k.muted, maxW = mw)
            }
            WidgetKind.Bluetooth -> bluetooth(ctx, c, pen, k, w, h)
        }
        return bmp
    }

    private fun drainChart(c: Canvas, pen: Pen, k: Ink, cur: Sample?, w: Float, h: Float) {
        val pad = 14f
        pen.text(c, if (cur != null) "${cur.level}%" else "–", pad, 32f, 22f, k.ink, true, maxW = 70f)
        val d = Hub.drain
        pen.text(c, if (cur != null && cur.plugged) "Charging" else if (d != null) f1(d.pctPerH) + "% an hour" else "Measuring…", w - pad, 30f, 12f, k.muted, false, Paint.Align.RIGHT, w - 100f)
        val pts = Hub.samples.filter { it.t >= System.currentTimeMillis() - 24 * 3_600_000L }
        val top = 46f; val bottom = h - 14f; val left = pad; val right = w - pad
        if (pts.size < 2) { pen.text(c, "Fills in as readings come in", w / 2, (top + bottom) / 2 + 4f, 11f, k.muted, false, Paint.Align.CENTER); return }
        val step = max(1, pts.size / 120)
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
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = k.accent
        c.drawPath(line, p)
    }

    private fun bluetooth(ctx: Context, c: Canvas, pen: Pen, k: Ink, w: Float, h: Float) {
        val pad = 14f
        if (BtBattery.list.isEmpty() && BtBattery.hasPermission(ctx)) try { BtBattery.refresh(ctx) } catch (e: Exception) { }
        val all = BtBattery.list
        val list = (all.filter { it.connected }.ifEmpty { all }).take(3)
        if (list.isEmpty()) {
            pen.text(c, if (BtBattery.hasPermission(ctx)) "No Bluetooth devices" else "Open the app to allow", w / 2, h / 2 - 2f, 14f, k.ink, true, Paint.Align.CENTER, w - 2 * pad)
            pen.text(c, if (BtBattery.hasPermission(ctx)) "Pair earbuds or a watch" else "nearby devices", w / 2, h / 2 + 16f, 11f, k.muted, false, Paint.Align.CENTER, w - 2 * pad)
            return
        }
        val rowH = (h - 2 * 10f) / 3f
        list.forEachIndexed { i, d ->
            val top = 10f + i * rowH; val base = top + rowH / 2f
            pen.text(c, d.name, pad, base - 1f, 13f, k.ink, true, maxW = w - 2 * pad - 54f)
            pen.text(c, if (d.level >= 0) "${d.level}%" else "–", w - pad, base - 1f, 13f, if (d.level in 0..19) k.danger else k.ink, true, Paint.Align.RIGHT)
            pen.fill(c, RectF(pad, base + 4f, w - pad, base + 8f), 2f, k.track)
            if (d.level > 0) pen.fill(c, RectF(pad, base + 4f, pad + max(4f, (w - 2 * pad) * d.level / 100f), base + 8f), 2f, if (d.level < 20) k.danger else k.accent)
        }
    }
}
