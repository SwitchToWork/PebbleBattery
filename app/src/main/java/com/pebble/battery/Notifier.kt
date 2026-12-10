package com.pebble.battery

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Notifier {
    const val CH_ONGOING = "ongoing"
    const val CH_ALERT = "alerts"
    const val CH_QUIET = "quiet"
    const val CH_REPORT = "report"
    const val ID_ONGOING = 1001

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_ONGOING, "Battery monitor", NotificationManager.IMPORTANCE_LOW).apply {
            description = "The always-visible reading that keeps the monitor running"; setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Battery alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Full, low, hot and fast-drain alarms"; enableVibration(true); setSound(null, null)    // the sound is played by AlarmPlayer at your alarm volume
        })
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, "Quiet alarms", NotificationManager.IMPORTANCE_LOW).apply { description = "Alarms that fire during quiet hours: no sound, no vibration" })
        nm.createNotificationChannel(NotificationChannel(CH_REPORT, "Reports", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Charge summaries and overnight drain"; setSound(null, null) })
    }

    private fun canPost(ctx: Context) = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private var openMain: PendingIntent? = null

    /** The ongoing notification is rebuilt every second while the screen is on, and getActivity is a call into the system each time, so the plain "open the app" one is kept. */
    private fun open(ctx: Context, page: String? = null): PendingIntent {
        if (page == null) openMain?.let { return it }
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (page != null) i.putExtra("page", page)
        val pi = PendingIntent.getActivity(ctx, page?.hashCode() ?: 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (page == null) openMain = pi
        return pi
    }

    private fun post(ctx: Context, id: Int, n: Notification) {
        if (!canPost(ctx)) return
        try { ctx.getSystemService(NotificationManager::class.java)?.notify(id, n) } catch (e: Exception) { }
    }

    private var numText = ""
    private var numBmp: Bitmap? = null
    /** The notification is rebuilt every second while the screen is on; the number only changes now and then, so its bitmap is kept. */
    @Synchronized private fun cachedNumber(text: String): Bitmap {
        val have = numBmp
        if (have != null && numText == text) return have
        val b = numberBitmap(text); numBmp = b; numText = text
        return b
    }

    /** A 96 px white-on-transparent bitmap of a short number: the status bar shows it as the notification's small icon. */
    fun numberBitmap(text: String): Bitmap {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; textSize = 84f }
        while (p.measureText(text) > 92f && p.textSize > 20f) p.textSize -= 4f
        c.drawText(text, 48f, 48f - (p.ascent() + p.descent()) / 2f, p)
        return bmp
    }

    /** What the status bar number says for the user's choice. Mode 3 alternates between level and temperature every 30 seconds. */
    fun statusText(s: Sample, mode: Int, tempF: Boolean, nowMs: Long = System.currentTimeMillis()): String? = when (mode) {
        1 -> "${s.level}"
        2 -> (if (tempF) cToF(s.tempC) else s.tempC).toInt().toString()
        3 -> if ((nowMs / 30_000) % 2 == 0L) "${s.level}" else (if (tempF) cToF(s.tempC) else s.tempC).toInt().toString()
        else -> null
    }

    private fun pctText(v: Double): String = "\u2212" + String.format(Locale.US, "%.1f", v) + "%"
    private fun rateText(r: Double?, ma: Int = 0): String =
        if (r == null || r < 0.05) "measuring…" else String.format(Locale.US, "%.1f%%/h", r) + (if (ma > 0) " (~$ma mA)" else "")
    private fun leftText(level: Int, r: Double?): String = if (r == null || r < 0.05) "measuring…" else fmtMin((level / r * 60).roundToInt().coerceIn(1, 99 * 60))

    /**
     * The expanded notification, in the order Voltly uses: current, power and temperature; screen on and off with the percent and mAh each cost;
     * deep sleep and held-awake time; the drain rate while active and idle; the time left when used actively and when idle; and the 24 h average the app shows. The numbers cover the running
     * discharge (or charge) since it began. The first line is also the collapsed text.
     */
    fun details(s: Sample, st: Settings): List<String> {
        val power = (if (s.mA == 0) "current not reported" else String.format(Locale.US, "%,d mA", abs(s.mA)) + " · " + fmtW(s.watts)) + " · " + fmtTemp(s.tenthC, st.tempF)
        val sp = Hub.since
        val screen = "Screen on ${fmtDurS(sp.onMs)} · off ${fmtDurS(sp.offMs)}"
        if (s.plugged) {
            val o = Hub.liveSession?.takeIf { it.isCharge }
            return listOfNotNull(
                power,
                plugName(s.plug) + if (s.charging) " · " + speedLabel(s.watts, s.plug) else if (s.status == STATUS_FULL) " · Full" else " · not charging",
                o?.let { val d = s.level - it.startLevel; "Charged ${if (d >= 0) "+" else ""}$d% · ${it.mAh} mAh in ${fmtDurS(it.ms)}" },
                if (s.charging) Hub.ttf?.let { "To full: ${fmtMin(it.offMin)} screen off" + (it.onMin?.let { m -> " · ${fmtMin(m)} screen on" } ?: "") } else null,
                screen,
                "Deep sleep ${fmtDurS(sp.deepMs)} · Held awake ${fmtDurS(sp.awakeMs)}",
            )
        }
        val cap = Hub.capUsed.takeIf { it > 0 } ?: Hub.health.capMah.takeIf { it > 0 } ?: st.designMah
        val d = Hub.drain
        // the usage lines and the rates are worked out from the same window ([Hub.rates1]), so "21m 52s, -2.8%" and "7.7%/h" always agree
        val r = Hub.rates1?.takeIf { it.spanMs > 0 }
        fun usage(on: Boolean): String {
            val ms = r?.ms(on) ?: if (on) sp.onMs else sp.offMs
            val mah = r?.mah(on) ?: if (on) sp.onMah else sp.offMah
            val pts = if (r != null) r.pct(on, cap) else (if (cap > 0 && mah > 0) mah * 100.0 / cap else if (on) sp.onPct else sp.offPct)
            return "Screen ${if (on) "on" else "off"} ${fmtDurS(ms)} · ${pctText(pts)} · ${mah.roundToInt()} mAh"
        }
        val b = d?.let { RateCalc.basis(it) } ?: ""
        val tag = if (b.isEmpty() || b == "this discharge") "" else " · $b"
        return listOf(
            power,
            usage(true),
            usage(false),
            "Deep sleep ${fmtDurS(sp.deepMs)} · Held awake ${fmtDurS(sp.awakeMs)}",
            "Active ${rateText(d?.onPctPerH, d?.onMa ?: 0)} · Idle ${rateText(d?.offPctPerH, d?.offMa ?: 0)}$tag",
            "Active ${leftText(s.level, d?.onPctPerH)} · Idle ${leftText(s.level, d?.offPctPerH)}",
            "Average ${rateText(d?.pctPerH)} · last 24 h",
        )
    }

    /** The notification the monitor service shows. [s] is null until the first reading. */
    fun ongoing(ctx: Context, s: Sample?, st: Settings): Notification {
        val b = NotificationCompat.Builder(ctx, CH_ONGOING).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE).setContentIntent(open(ctx))
        val num = if (s != null) statusText(s, st.statusIcon, st.tempF) else null
        if (num != null) b.setSmallIcon(IconCompat.createWithBitmap(cachedNumber(num))) else b.setSmallIcon(R.drawable.ic_notif)
        if (s == null) return b.setContentTitle("Pebble Battery").setContentText("Starting…").build()
        val state = when { s.charging -> "Charging"; s.plugged && s.status == STATUS_FULL -> "Full"; s.plugged -> "Plugged in"; else -> "Discharging" }
        val tail = when {
            s.charging -> Hub.ttf?.let { "${fmtMin(it.offMin)} to full" }
            !s.plugged -> Hub.drain?.minLeft?.let { "${fmtMin(it)} left" } ?: "estimating time left"
            else -> null
        }
        val lines = details(s, st)
        b.setContentTitle("${s.level}% · $state" + (tail?.let { " · $it" } ?: "")).setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
        return b.build()
    }

    fun alarm(ctx: Context, e: AlarmEvent, st: Settings) {
        val (title, body) = alarmText(e, st.tempF)
        val b = NotificationCompat.Builder(ctx, if (e.silent) CH_QUIET else CH_ALERT).setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setAutoCancel(true).setContentIntent(open(ctx))
            .setPriority(if (e.silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_ALARM)
        post(ctx, 2000 + e.kind.ordinal, b.build())
        if (!e.silent) AlarmPlayer.play(ctx, st.alarms.volume, st.alarms.vibrate)
    }

    fun summary(ctx: Context, s: Session, st: Settings) {
        val gained = s.endLevel - s.startLevel
        val text = "${if (gained >= 0) "+" else ""}$gained% in ${fmtDur(s.ms)} · ${fmtW(s.avgW)} avg · peak ${fmtTemp(s.maxT10, st.tempF)}" + if (s.score > 0) " · score ${s.score}" else ""
        val b = NotificationCompat.Builder(ctx, CH_REPORT).setSmallIcon(R.drawable.ic_notif).setContentTitle(if (s.full) "Charged to full" else "Charge finished")
            .setContentText(text).setAutoCancel(true).setContentIntent(open(ctx, "History"))
        post(ctx, 3001, b.build())
    }

    fun overnight(ctx: Context, o: Overnight, st: Settings) {
        val lost = o.startLevel - o.endLevel
        val text = "${fmtDur((o.to - o.from))} with the screen off. ${fmtPct1(o.pctPerH)} per hour" + if (o.deepShare > 0) ", ${(o.deepShare * 100).toInt()}% of it in deep sleep." else "."
        val b = NotificationCompat.Builder(ctx, CH_REPORT).setSmallIcon(R.drawable.ic_notif).setContentTitle("Overnight: lost $lost%").setContentText(text)
            .setAutoCancel(true).setContentIntent(open(ctx, "Reports"))
        post(ctx, 3002, b.build())
    }
}
