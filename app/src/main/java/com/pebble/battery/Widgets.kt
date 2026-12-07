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

    private fun component(ctx: Context, kind: WidgetKind) = ComponentName(ctx, provider(kind))

    /** Redraws every widget the person has placed. Cheap when there are none. */
    fun refreshAll(ctx: Context) { for (k in WidgetKind.entries) refresh(ctx, k) }

    fun refresh(ctx: Context, kind: WidgetKind) {
        try {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(component(ctx, kind))
            for (id in ids) update(ctx, mgr, id, kind)
        } catch (e: Exception) { }
    }

    fun update(ctx: Context, mgr: AppWidgetManager, id: Int, kind: WidgetKind) {
        try {
            val o = mgr.getAppWidgetOptions(id)
            val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, kind.wDp).takeIf { it > 0 } ?: kind.wDp
            val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, kind.hDp).takeIf { it > 0 } ?: kind.hDp
            val rv = RemoteViews(ctx.packageName, R.layout.widget_image)
            rv.setImageViewBitmap(R.id.img, WidgetRender.bitmap(ctx, kind, w, h))
            val open = PendingIntent.getActivity(ctx, kind.ordinal, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            rv.setOnClickPendingIntent(R.id.root, open)
            mgr.updateAppWidget(id, rv)
        } catch (e: Exception) { }
    }

    /** Asks the launcher to add a widget (Android 8 and newer). False when this launcher cannot do it from inside an app. */
    fun pin(ctx: Context, kind: WidgetKind): Boolean = try {
        val mgr = AppWidgetManager.getInstance(ctx)
        mgr.isRequestPinAppWidgetSupported && mgr.requestPinAppWidget(component(ctx, kind), null, null)
    } catch (e: Exception) { false }
}

open class BaseWidget(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) { for (id in appWidgetIds) Widgets.update(context, appWidgetManager, id, kind) }
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) { Widgets.update(context, appWidgetManager, appWidgetId, kind) }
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
