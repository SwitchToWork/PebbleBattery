package com.pebble.battery

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Plays the alarm sound on the alarm stream at the user's volume, and vibrates. Quiet-hours alarms never call this. */
object AlarmPlayer {
    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null

    fun play(ctx: Context, volumePct: Int, vibrate: Boolean) {
        val app = ctx.applicationContext
        handler.post {
            try {
                ringtone?.stop()
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val r = RingtoneManager.getRingtone(app, uri)
                if (r != null && volumePct > 0) {
                    r.audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    if (Build.VERSION.SDK_INT >= 28) { r.volume = (volumePct / 100f).coerceIn(0f, 1f); r.isLooping = false }
                    r.play(); ringtone = r
                    handler.postDelayed({ try { r.stop() } catch (e: Exception) { } }, 6000)
                }
            } catch (e: Exception) { }
            if (vibrate) try {
                val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java)?.defaultVibrator else @Suppress("DEPRECATION") app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
            } catch (e: Exception) { }
        }
    }
}
