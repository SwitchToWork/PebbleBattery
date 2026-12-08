package com.pebble.battery

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat

/**
 * Keeps the battery readings coming while the app is closed. A foreground service (type specialUse) with the ongoing notification, listening for
 * battery, screen and power events, plus a timer at the user's sampling interval. All it does with a reading is hand it to [Hub].
 */
class MonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastNote = 0L
    private var lastNoteKey = ""

    private val tick = object : Runnable {
        override fun run() {
            sample(false)
            handler.postDelayed(this, Hub.settings.intervalSec.coerceIn(10, 3600) * 1000L)
        }
    }

    /** A reading every second while the screen is on, so the app, the notification, the overlay and the widgets are live. With the screen off the loop stops (it would keep the phone from deep sleep), and the interval timer above carries on. */
    private val liveLoop = object : Runnable {
        override fun run() {
            val pm = getSystemService(PowerManager::class.java)
            if (pm == null || pm.isInteractive) { sample(false); handler.postDelayed(this, 1000) }
        }
    }
    private fun startLive() { handler.removeCallbacks(liveLoop); handler.post(liveLoop) }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> Sampler.fromIntent(ctx, i, Hub.cal, Hub.settings.calib, Hub.settings.designMah)?.let { Hub.onSample(it, false) }
                Intent.ACTION_SCREEN_ON -> { sample(true); Hub.onScreen(true); startLive() }
                Intent.ACTION_SCREEN_OFF -> { handler.removeCallbacks(liveLoop); sample(true); Hub.onScreen(false) }
                Intent.ACTION_POWER_CONNECTED -> { sample(true); Hub.onPower(true) }
                Intent.ACTION_POWER_DISCONNECTED -> { sample(true); Hub.onPower(false) }
            }
        }
    }

    private fun sample(event: Boolean) {
        Sampler.read(this, Hub.cal, Hub.settings.calib, Hub.settings.designMah)?.let { Hub.onSample(it, event) }
    }

    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
        val n = Notifier.ongoing(this, Hub.cur, Hub.settings)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notifier.ID_ONGOING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(Notifier.ID_ONGOING, n)
        } catch (e: Exception) { stopSelf(); return }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(receiver, f)
        Hub.onLive = { s -> refreshNote(s) }
        try { BtBattery.start(this); BtBattery.refresh(this) } catch (e: Exception) { }
        Hub.markRunning(true)
        handler.post(tick)
        startLive()
    }

    /** Updates the ongoing notification: every second while the screen is on, otherwise when something visible changed or every 30 seconds (so the alternating number keeps alternating). */
    private fun refreshNote(s: Sample) {
        val st = Hub.settings
        val key = "${s.level}|${s.tenthC / 5}|${s.plug}|${s.status}|${st.statusIcon}|${st.tempF}"
        val now = System.currentTimeMillis()
        if (s.screen) { if (now - lastNote < 900) return } else if (key == lastNoteKey && now - lastNote < 30_000) return
        lastNoteKey = key; lastNote = now
        try { getSystemService(NotificationManager::class.java)?.notify(Notifier.ID_ONGOING, Notifier.ongoing(this, s, st)) } catch (e: Exception) { }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(receiver) } catch (e: Exception) { }
        Hub.onLive = null
        try { BtBattery.stop(this) } catch (e: Exception) { }
        Hub.markRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) { ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java)) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, MonitorService::class.java)) }
    }
}
