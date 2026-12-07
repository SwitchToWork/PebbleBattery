package com.pebble.battery

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings as AndroidSettings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat

/** The small icon of a waiting notification, for the always-on screen. */
data class NotifIcon(val pkg: String, val bitmap: Bitmap?)

/** What is playing, for the always-on screen. */
data class MediaInfo(val title: String, val artist: String, val playing: Boolean)

/** What the always-on screen reads. Filled by [NotifListener]; empty until the person allows notification access in Android's settings. */
object NotifBridge {
    var icons: List<NotifIcon> by mutableStateOf(emptyList())
    var media: MediaInfo? by mutableStateOf(null)
    @Volatile internal var controller: MediaController? = null

    fun listenerEnabled(ctx: Context): Boolean = try { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) } catch (e: Exception) { false }

    fun openSettings(ctx: Context) {
        try { ctx.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
    }

    /** 0 previous, 1 play or pause, 2 next. */
    fun mediaControl(action: Int) {
        try {
            val c = controller ?: return
            when (action) {
                0 -> c.transportControls.skipToPrevious()
                2 -> c.transportControls.skipToNext()
                else -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
            }
        } catch (e: Exception) { }
    }
}

/**
 * Reads which apps have a notification waiting and what is playing. It never reads the text of a notification: only the app and its small icon,
 * and the title and artist of the current media session.
 */
class NotifListener : NotificationListenerService() {
    private var sessions: MediaSessionManager? = null
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { readMedia(it) }
    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { readMedia(null) }
        override fun onMetadataChanged(metadata: MediaMetadata?) { readMedia(null) }
    }
    private var watched: MediaController? = null

    override fun onListenerConnected() {
        try {
            val m = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            sessions = m
            m.addOnActiveSessionsChangedListener(sessionsChanged, ComponentName(this, NotifListener::class.java))
        } catch (e: Exception) { }
        readIcons(); readMedia(null)
    }

    override fun onListenerDisconnected() {
        try { sessions?.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (e: Exception) { }
        try { watched?.unregisterCallback(callback) } catch (e: Exception) { }
        watched = null; NotifBridge.controller = null
        NotifBridge.icons = emptyList(); NotifBridge.media = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { readIcons() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { readIcons() }

    private fun readIcons() {
        try {
            val seen = LinkedHashSet<String>(); val out = ArrayList<NotifIcon>()
            for (n in activeNotifications ?: emptyArray()) {
                if (n.packageName == packageName || n.isOngoing || (n.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0) continue
                if (!seen.add(n.packageName)) continue
                out.add(NotifIcon(n.packageName, iconOf(n)))
                if (out.size >= 6) break
            }
            NotifBridge.icons = out
        } catch (e: Exception) { }
    }

    private fun iconOf(n: StatusBarNotification): Bitmap? = try {
        val d = n.notification.smallIcon?.loadDrawable(this)
        if (d == null) null else {
            val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 48, 48); d.draw(Canvas(bmp)); bmp
        }
    } catch (e: Exception) { null }

    private fun readMedia(list: List<MediaController>?) {
        try {
            val all = list ?: sessions?.getActiveSessions(ComponentName(this, NotifListener::class.java)) ?: emptyList()
            val c = all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: all.firstOrNull()
            if (c?.sessionToken != watched?.sessionToken) {
                try { watched?.unregisterCallback(callback) } catch (e: Exception) { }
                watched = c; c?.registerCallback(callback)
            }
            NotifBridge.controller = c
            val md = c?.metadata
            NotifBridge.media = if (c == null || md == null) null else MediaInfo(md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "", md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "", c.playbackState?.state == PlaybackState.STATE_PLAYING)
        } catch (e: Exception) { }
    }
}
