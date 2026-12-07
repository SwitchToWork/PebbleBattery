package com.pebble.battery

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** A plain two-page A4 report made with Android's PdfDocument. No font files or libraries, so it works offline everywhere. */
object PdfReport {
    private const val W = 595; private const val H = 842; private const val M = 40f
    private const val INK = 0xFF1D2A17.toInt(); private const val MUTED = 0xFF5C6B55.toInt(); private const val ACCENT = 0xFF4C6B2F.toInt(); private const val SOFT = 0xFFEFF2E8.toInt()

    private class Pg(val doc: PdfDocument, val num: Int) {
        val page: PdfDocument.Page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, num).create())
        val c: Canvas = page.canvas
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun text(s: String, x: Float, y: Float, size: Float, color: Int = INK, bold: Boolean = false, right: Boolean = false, maxW: Float = 0f) {
            p.reset(); p.isAntiAlias = true; p.typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL); p.textSize = size; p.color = color
            var t = s
            if (maxW > 0f && p.measureText(t) > maxW) {
                while (t.length > 1 && p.measureText(t + "…") > maxW) t = t.dropLast(1)
                t = t.trimEnd() + "…"
            }
            p.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(t, x, y, p)
        }
        fun box(l: Float, t: Float, r: Float, b: Float, color: Int, rad: Float = 10f) { p.reset(); p.isAntiAlias = true; p.color = color; c.drawRoundRect(RectF(l, t, r, b), rad, rad, p) }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, w: Float = 0.7f) { p.reset(); p.isAntiAlias = true; p.color = color; p.strokeWidth = w; c.drawLine(x1, y1, x2, y2, p) }
        fun finish() { doc.finishPage(page) }
    }

    fun write(out: OutputStream, r: ReportData, tempF: Boolean, appName: String = "Pebble Battery") {
        val doc = PdfDocument()
        val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault()); val short = SimpleDateFormat("d MMM", Locale.getDefault()); val stamp = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
        try {
            // ---------------- page 1
            val a = Pg(doc, 1)
            a.text(appName, M, 62f, 24f, ACCENT, true)
            a.text("Battery report", M, 84f, 13f, MUTED)
            a.text(day.format(Date(r.from)) + " to " + day.format(Date(r.to)), W - M, 62f, 12f, MUTED, right = true)
            a.text("Made " + stamp.format(Date()), W - M, 80f, 10f, MUTED, right = true)
            a.line(M, 98f, W - M, 98f, SOFT, 2f)

            val days = max(1.0, (r.to - r.from) / 86_400_000.0)
            val cells = listOf(
                "Screen on per day" to fmtDur((r.screenOnMs / days).toLong()), "Screen off" to fmtDur(r.screenOffMs), "Deep sleep" to fmtDur(r.deepMs), "Awake" to fmtDur(r.awakeMs),
                "Charges" to r.sessions.count { it.isCharge }.toString(), "Full cycles" to f1(r.cycles), "Hottest" to (r.temp?.let { fmtTemp((it.max * 10).toInt(), tempF) } ?: "-"),
                "Drain on battery" to if (r.avgDrainPctH > 0) f1(r.avgDrainPctH) + "% an hour" else "-",
            )
            val cw = (W - 2 * M - 3 * 10f) / 4f
            cells.forEachIndexed { i, (label, value) ->
                val x = M + (i % 4) * (cw + 10f); val y = 116f + (i / 4) * 66f
                a.box(x, y, x + cw, y + 56f, SOFT)
                a.text(label, x + 10f, y + 20f, 9f, MUTED, maxW = cw - 20f)
                a.text(value, x + 10f, y + 43f, 15f, INK, true, maxW = cw - 20f)
            }

            var y = 268f
            a.text("Battery health", M, y, 13f, ACCENT, true); y += 20f
            val h = r.health
            a.text(if (h.percent > 0) "${h.percent}% (${healthWord(h.percent)}) · estimated capacity ${thousands(h.capMah)} mAh · ${h.confidence.label.lowercase()}" else "Not enough data yet to estimate health.", M, y, 11f, INK); y += 30f

            a.text("Battery level", M, y, 13f, ACCENT, true); y += 12f
            val top = y; val bottom = y + 150f; val left = M + 28f; val right = W - M
            for (g in 0..2) { val gy = bottom - (bottom - top) * g / 2f; a.line(left, gy, right, gy, SOFT); a.text("${g * 50}%", left - 6f, gy + 3f, 8f, MUTED, right = true) }
            val pts = r.levels.sortedBy { it.t }
            if (pts.size >= 2) {
                val x0 = pts.first().t; val x1 = max(pts.last().t, x0 + 1)
                val path = Path()
                pts.forEachIndexed { i, s -> val px = left + (s.t - x0).toFloat() / (x1 - x0) * (right - left); val py = bottom - s.level / 100f * (bottom - top); if (i == 0) path.moveTo(px, py) else path.lineTo(px, py) }
                a.p.reset(); a.p.isAntiAlias = true; a.p.style = Paint.Style.STROKE; a.p.strokeWidth = 1.6f; a.p.color = ACCENT; a.p.strokeJoin = Paint.Join.ROUND; a.c.drawPath(path, a.p)
                a.text(short.format(Date(x0)), left, bottom + 14f, 8f, MUTED); a.text(short.format(Date(x1)), right, bottom + 14f, 8f, MUTED, right = true)
            } else a.text("No readings in this period.", left + 8f, (top + bottom) / 2, 10f, MUTED)
            y = bottom + 40f

            r.bestCharge?.let { s ->
                a.text("Best charge", M, y, 13f, ACCENT, true); y += 18f
                a.text("${s.startLevel}% to ${s.endLevel}% on ${plugName(s.plug).lowercase()}, ${fmtDur(s.ms)}, average ${fmtW(s.avgW)}, score ${s.score} (${scoreWord(s.score)})", M, y, 11f, INK); y += 30f
            }
            if (r.apps.isNotEmpty()) {
                a.text("Apps, estimated", M, y, 13f, ACCENT, true); y += 16f
                val topMah = max(1, r.apps.maxOf { it.mAh })
                for (app in r.apps.take(8)) {
                    if (y > H - 50f) break
                    a.text(app.label.ifBlank { app.pkg }, M, y + 9f, 10f, INK, maxW = 170f)
                    a.box(M + 180f, y + 1f, M + 180f + (W - 2 * M - 260f) * app.mAh / topMah, y + 11f, ACCENT, 4f)
                    a.text("≈" + thousands(app.mAh) + " mAh · ${app.pct}%", W - M, y + 9f, 10f, MUTED, right = true)
                    y += 19f
                }
                a.text("Android does not share exact per-app battery use; these are estimates from screen time and the battery used.", M, y + 8f, 8f, MUTED)
            }
            a.text("$appName · page 1", W / 2f, H - 24f, 8f, MUTED)
            a.finish()

            // ---------------- page 2: sessions
            val list = r.sessions.sortedByDescending { it.start }.take(30)
            if (list.isNotEmpty()) {
                val b = Pg(doc, 2)
                b.text("Charges and discharges", M, 62f, 16f, ACCENT, true)
                val cols = floatArrayOf(M, M + 110f, M + 190f, M + 270f, M + 345f, M + 420f)
                val head = listOf("When", "Kind", "Level", "Time", "mAh", "Score")
                head.forEachIndexed { i, t -> b.text(t, cols[i], 92f, 9f, MUTED, true) }
                b.line(M, 98f, W - M, 98f, SOFT, 1.5f)
                var ry = 116f
                for (s in list) {
                    if (ry > H - 50f) break
                    b.text(stamp.format(Date(s.start)), cols[0], ry, 10f)
                    b.text(if (s.isCharge) "Charge " + plugShort(s.plug) else "Discharge", cols[1], ry, 10f, maxW = 76f)
                    b.text("${s.startLevel} → ${s.endLevel}%", cols[2], ry, 10f)
                    b.text(fmtDur(s.ms), cols[3], ry, 10f)
                    b.text(if (s.mAh != 0) (if (s.isCharge) "+" else "-") + thousands(abs(s.mAh)) else "-", cols[4], ry, 10f)
                    b.text(if (s.isCharge && s.score > 0) s.score.toString() else "-", cols[5], ry, 10f)
                    ry += 21.5f
                }
                b.text("$appName · page 2", W / 2f, H - 24f, 8f, MUTED)
                b.finish()
            }
            doc.writeTo(out)
        } finally { doc.close() }
    }
}
