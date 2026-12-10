package com.pebble.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** After a restart or an app update: start the monitor again, and make sure the fallback jobs are scheduled. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val st = Prefs.read(ctx)
        try { UpdateSchedule.apply(ctx, st) } catch (e: Exception) { }
        try { SampleWorker.schedule(ctx) } catch (e: Exception) { }
        if (st.setupDone) {
            // Android 12 and newer sometimes refuse to start a foreground service from the background. The 15 minute worker keeps recording either way.
            try { MonitorService.start(ctx) } catch (e: Exception) { }
        }
    }
}

/** The fallback: one reading every 15 minutes (Android's minimum), for when the monitor service is not running. */
class SampleWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Hub.init(applicationContext as android.app.Application)
        // The monitor already took a reading in the last five minutes: nothing to add, so the phone is not kept busy for nothing.
        if (Hub.running && Hub.cur?.let { System.currentTimeMillis() - it.t < 5 * 60_000L } == true) return Result.success()
        Sampler.read(applicationContext, Hub.cal, Hub.settings.calib, Hub.settings.designMah)?.let { Hub.onSample(it, false) }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx.applicationContext).enqueueUniquePeriodicWork("pebble-sample", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SampleWorker>(15, TimeUnit.MINUTES).build())
        }
    }
}
