package com.pebble.battery

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Puts the rendered bitmaps on the home screen. Each widget is one ImageView (res/layout/widget_image.xml), drawn by [WidgetRender]. */
object Widgets {
    private fun provider(kind: WidgetKind): Class<*> = when (kind) {
        WidgetKind.LevelRing -> WidgetLevelRing::class.java
        WidgetKind.LevelBar -> WidgetLevelBar::class.java
        WidgetKind.Speed -> WidgetSpeed::class.java
        WidgetKind.Temp -> WidgetTemp::class.java
        WidgetKind.Health -> WidgetHealth::class.java
        WidgetKind.TimeLeft -> WidgetTimeLeft::class.java
        WidgetKind.Screen -> WidgetScreen::class.java
        WidgetKind.Drain -> WidgetDrain::class.java
        WidgetKind.Session -> WidgetSession::class.java
        WidgetKind.Combo -> WidgetCombo::class.java
        WidgetKind.Bluetooth -> WidgetBluetooth::class.java
    }

    private fun providerFor(kind: WidgetKind, size: WidgetSize): Class<*> = when (kind.resolve(size)) {
        WidgetSize.Default -> provider(kind)
        WidgetSize.Wide -> when (kind) {
            WidgetKind.LevelRing -> WidgetLevelRingWide::class.java
            WidgetKind.LevelBar -> WidgetLevelBarWide::class.java
            WidgetKind.Speed -> WidgetSpeedWide::class.java
            WidgetKind.Health -> WidgetHealthWide::class.java
            WidgetKind.Screen -> WidgetScreenWide::class.java
            WidgetKind.Drain -> WidgetDrainWide::class.java
            WidgetKind.Session -> WidgetSessionWide::class.java
            WidgetKind.Combo -> WidgetComboWide::class.java
            WidgetKind.Bluetooth -> WidgetBluetoothWide::class.java
            else -> provider(kind)   // Temperature and Time left are 2 × 1 already
        }
        WidgetSize.Tiny -> when (kind) {
            WidgetKind.LevelRing -> WidgetLevelRingTiny::class.java
            WidgetKind.LevelBar -> WidgetLevelBarTiny::class.java
            WidgetKind.Speed -> WidgetSpeedTiny::class.java
            WidgetKind.Temp -> WidgetTempTiny::class.java
            WidgetKind.Health -> WidgetHealthTiny::class.java
            WidgetKind.TimeLeft -> WidgetTimeLeftTiny::class.java
            WidgetKind.Screen -> WidgetScreenTiny::class.java
            WidgetKind.Drain -> WidgetDrainTiny::class.java
            WidgetKind.Session -> WidgetSessionTiny::class.java
            WidgetKind.Combo -> WidgetComboTiny::class.java
            WidgetKind.Bluetooth -> WidgetBluetoothTiny::class.java
        }
    }

    private fun component(ctx: Context, kind: WidgetKind, size: WidgetSize = WidgetSize.Default) = ComponentName(ctx, providerFor(kind, size))

    // Asking the system which of the 31 widgets are on the home screen is 31 calls, so it is done once, then every 10 minutes and whenever one is added or removed.
    // Without any widget placed, a refresh costs one comparison. The last picture sent for each widget is remembered (as a hash), and an identical picture is not sent
    // again: every update is a call into the launcher's process, and most refreshes (a figure that did not change) would be the same picture.
    private val placed = HashSet<String>()
    @Volatile private var scannedAt = 0L
    private val sent = HashMap<Int, Int>()

    private fun pairKey(kind: WidgetKind, size: WidgetSize) = kind.name + ":" + kind.resolve(size).name

    /** Called when a widget is added, removed or the launcher asks for an update: the next refresh looks again. */
    fun invalidate() { scannedAt = 0L }

    fun placedCount(): Int = synchronized(placed) { placed.size }

    fun forget(ids: IntArray) { synchronized(sent) { for (i in ids) sent.remove(i) } }

    private fun scan(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val now = HashSet<String>()
        for (k in WidgetKind.entries) for (z in WidgetSize.entries) if (k.resolve(z) == z && mgr.getAppWidgetIds(component(ctx, k, z)).isNotEmpty()) now.add(pairKey(k, z))
        synchronized(placed) { placed.clear(); placed.addAll(now) }
        scannedAt = android.os.SystemClock.elapsedRealtime()
    }

    /** Redraws every widget the person has placed. Cheap when there are none. */
    fun refreshAll(ctx: Context, force: Boolean = false) {
        try {
            if (android.os.SystemClock.elapsedRealtime() - scannedAt > 10 * 60_000L) scan(ctx)
            val mine = synchronized(placed) { HashSet(placed) }
            if (mine.isEmpty()) return
            for (k in WidgetKind.entries) for (z in WidgetSize.entries) if (k.resolve(z) == z && pairKey(k, z) in mine) refresh(ctx, k, z, force)
        } catch (e: Exception) { }
    }

    fun refresh(ctx: Context, kind: WidgetKind, size: WidgetSize = WidgetSize.Default, force: Boolean = false) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(component(ctx, kind, size))
            for (id in ids) update(ctx, mgr, id, kind, size, force)
        } catch (e: Exception) { }
    }

    /** Draws one widget and sends it, unless the picture is the same as the one already there (and [force] is false). */
    fun update(ctx: Context, mgr: AppWidgetManager, id: Int, kind: WidgetKind, size: WidgetSize = WidgetSize.Default, force: Boolean = false) {
        try {
            val o = mgr.getAppWidgetOptions(id)
            val (dw, dh) = kind.dims(size)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, dw).takeIf { it > 0 } ?: dw
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, dh).takeIf { it > 0 } ?: dh
            val rv = RemoteViews(ctx.packageName, R.layout.widget_image)
            val bmp = WidgetRender.bitmap(ctx, kind, w, h, kind.resolve(size))
            val px = IntArray(bmp.width * bmp.height); bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val hash = px.contentHashCode() * 31 + bmp.width
            synchronized(sent) { if (!force && sent[id] == hash) { WorkStats.widgetSkipped.incrementAndGet(); bmp.recycle(); return }; sent[id] = hash }
            WorkStats.widgetSent.incrementAndGet()
            rv.setImageViewBitmap(R.id.img, bmp)
            val open = PendingIntent.getActivity(ctx, kind.ordinal + 100 * kind.resolve(size).ordinal, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            rv.setOnClickPendingIntent(R.id.root, open)
            mgr.updateAppWidget(id, rv)
        } catch (e: Exception) { }
    }

    /** Asks the launcher to add a widget (Android 8 and newer). False when this launcher cannot do it from inside an app. */
    fun pin(ctx: Context, kind: WidgetKind, size: WidgetSize = WidgetSize.Default): Boolean = try {
        val mgr = AppWidgetManager.getInstance(ctx)
        mgr.isRequestPinAppWidgetSupported && mgr.requestPinAppWidget(component(ctx, kind, size), null, null)
    } catch (e: Exception) { false }
}

open class BaseWidget(private val kind: WidgetKind, private val size: WidgetSize = WidgetSize.Default) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) { Widgets.invalidate(); for (id in appWidgetIds) Widgets.update(context, appWidgetManager, id, kind, size, force = true) }
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) { Widgets.update(context, appWidgetManager, appWidgetId, kind, size, force = true) }
    override fun onEnabled(context: Context) { Widgets.invalidate() }
    override fun onDisabled(context: Context) { Widgets.invalidate() }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) { Widgets.forget(appWidgetIds); Widgets.invalidate() }
}

class WidgetLevelRing : BaseWidget(WidgetKind.LevelRing)
class WidgetLevelBar : BaseWidget(WidgetKind.LevelBar)
class WidgetSpeed : BaseWidget(WidgetKind.Speed)
class WidgetTemp : BaseWidget(WidgetKind.Temp)
class WidgetHealth : BaseWidget(WidgetKind.Health)
class WidgetTimeLeft : BaseWidget(WidgetKind.TimeLeft)
class WidgetScreen : BaseWidget(WidgetKind.Screen)
class WidgetDrain : BaseWidget(WidgetKind.Drain)
class WidgetSession : BaseWidget(WidgetKind.Session)
class WidgetCombo : BaseWidget(WidgetKind.Combo)
class WidgetBluetooth : BaseWidget(WidgetKind.Bluetooth)

// 2 × 1 and 1 × 1 versions. Temperature and Time left were already 2 × 1, so they only have a 1 × 1 added.
class WidgetLevelRingWide : BaseWidget(WidgetKind.LevelRing, WidgetSize.Wide)
class WidgetLevelBarWide : BaseWidget(WidgetKind.LevelBar, WidgetSize.Wide)
class WidgetSpeedWide : BaseWidget(WidgetKind.Speed, WidgetSize.Wide)
class WidgetHealthWide : BaseWidget(WidgetKind.Health, WidgetSize.Wide)
class WidgetScreenWide : BaseWidget(WidgetKind.Screen, WidgetSize.Wide)
class WidgetDrainWide : BaseWidget(WidgetKind.Drain, WidgetSize.Wide)
class WidgetSessionWide : BaseWidget(WidgetKind.Session, WidgetSize.Wide)
class WidgetComboWide : BaseWidget(WidgetKind.Combo, WidgetSize.Wide)
class WidgetBluetoothWide : BaseWidget(WidgetKind.Bluetooth, WidgetSize.Wide)
class WidgetLevelRingTiny : BaseWidget(WidgetKind.LevelRing, WidgetSize.Tiny)
class WidgetLevelBarTiny : BaseWidget(WidgetKind.LevelBar, WidgetSize.Tiny)
class WidgetSpeedTiny : BaseWidget(WidgetKind.Speed, WidgetSize.Tiny)
class WidgetTempTiny : BaseWidget(WidgetKind.Temp, WidgetSize.Tiny)
class WidgetHealthTiny : BaseWidget(WidgetKind.Health, WidgetSize.Tiny)
class WidgetTimeLeftTiny : BaseWidget(WidgetKind.TimeLeft, WidgetSize.Tiny)
class WidgetScreenTiny : BaseWidget(WidgetKind.Screen, WidgetSize.Tiny)
class WidgetDrainTiny : BaseWidget(WidgetKind.Drain, WidgetSize.Tiny)
class WidgetSessionTiny : BaseWidget(WidgetKind.Session, WidgetSize.Tiny)
class WidgetComboTiny : BaseWidget(WidgetKind.Combo, WidgetSize.Tiny)
class WidgetBluetoothTiny : BaseWidget(WidgetKind.Bluetooth, WidgetSize.Tiny)
