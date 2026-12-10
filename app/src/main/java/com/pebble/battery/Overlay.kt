package com.pebble.battery

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** A small floating label with the battery, drawn over other apps (TYPE_APPLICATION_OVERLAY). It takes no touches. */
object Overlay {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var box: LinearLayout? = null
    private var shownWhat = -1

    fun canDraw(ctx: Context): Boolean = AndroidSettings.canDrawOverlays(ctx)

    fun openSettings(ctx: Context) {
        try { ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
    }

    /** The lines the overlay shows, for the live label and for the preview on the Overlay page. The second line is the big one. */
    fun lines(c: Sample?, what: Int, tempF: Boolean, ttf: Ttf?): List<String> {
        if (c == null) return listOf("Battery", "–")
        return when (what) {
            1 -> listOf("Battery", "${c.level}%")
            2 -> listOf(if (c.plugged) "Charging power" else "Power use", fmtW(c.watts), fmtMa(c.mA))
            else -> listOf("Battery", "${c.level}%", listOfNotNull(fmtTemp(c.tenthC, tempF), if (c.plugged && c.status != STATUS_FULL) ttf?.let { fmtMin(it.offMin) + " to full" } else null).joinToString(" · "))
        }
    }

    /** Adds, updates or removes the label to match the settings. Safe to call from any thread, as often as readings arrive. */
    fun sync(ctx: Context) {
        if (box == null && !Hub.settings.overlayOn) return      // nothing shown and nothing to show: no need to wake the main thread every second
        val app = ctx.applicationContext
        main.post {
            try {
                val s = Hub.settings
                if (!s.overlayOn || !canDraw(app)) { remove(app); return@post }
                val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val density = app.resources.displayMetrics.density
                val lines = lines(Hub.cur, s.overlayWhat, s.tempF, Hub.ttf)
                var b = box
                if (b == null || shownWhat != lines.size) {
                    remove(app)
                    b = LinearLayout(app).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((14 * density).toInt(), (9 * density).toInt(), (14 * density).toInt(), (9 * density).toInt())
                        background = GradientDrawable().apply { setColor(0xCC000000.toInt()); cornerRadius = 18 * density }
                        for (i in lines.indices) addView(TextView(app).apply { setTextColor(Color.WHITE); textSize = if (i == 1) 20f else 12f; if (i == 1) setTypeface(typeface, android.graphics.Typeface.BOLD) })
                    }
                    val lp = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT,
                    ).apply { gravity = Gravity.TOP or Gravity.START; x = (12 * density).toInt(); y = (s.overlayY * density).toInt() }
                    wm.addView(b, lp)
                    box = b; shownWhat = lines.size
                }
                val view = b ?: return@post
                for (i in lines.indices) (view.getChildAt(i) as? TextView)?.text = lines[i]
                val lp = view.layoutParams as? WindowManager.LayoutParams
                val y = (s.overlayY * density).toInt()
                if (lp != null && lp.y != y) { lp.y = y; wm.updateViewLayout(view, lp) }
            } catch (e: Exception) { remove(app) }
        }
    }

    private fun remove(app: Context) {
        val b = box ?: return
        box = null; shownWhat = -1
        try { (app.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(b) } catch (e: Exception) { }
    }
}
