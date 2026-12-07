package com.pebble.battery

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * In-app updates from GitHub Releases (Settings.updRepo, default SwitchToWork/PebbleBattery).
 *
 *   check     GET https://api.github.com/repos/<repo>/releases  -> newest release by version number (pre-releases only when asked for)
 *   download  the release's .apk into the app's own cache folder, size and SHA-256 checked when the release publishes a checksum
 *   install   hands the file to Android's PackageInstaller. Android shows its own confirmation, and the new APK must be signed with the same key as this app.
 *
 * Nothing is sent to GitHub except the request itself (the app name and version go in the User-Agent, which GitHub requires).
 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState
    data class NoReleases(val checkedAt: Long) : UpdateState
    data class Available(val info: ReleaseInfo) : UpdateState
    data class Downloading(val info: ReleaseInfo, val done: Long, val total: Long) : UpdateState
    data class Ready(val info: ReleaseInfo, val path: String, val verified: Boolean) : UpdateState
    data class Installing(val info: ReleaseInfo) : UpdateState
    data class Failed(val message: String, val info: ReleaseInfo?) : UpdateState
}

object Updater {
    var state: UpdateState by mutableStateOf(UpdateState.Idle)
        private set
    /** The release tag the user chose to skip: no banner and no notification for it. */
    var skipped: String by mutableStateOf("")
        private set
    var lastCheck: Long by mutableStateOf(0L)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checkJob: Job? = null
    private var dlJob: Job? = null
    private var loaded = false
    private var readyBeforeInstall: UpdateState.Ready? = null
    private const val CHANNEL = "updates"
    private val repoRe = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("update", Context.MODE_PRIVATE)

    val hasUpdate: Boolean
        get() = when (val s = state) {
            is UpdateState.Available -> s.info.tag != skipped
            is UpdateState.Downloading, is UpdateState.Ready, is UpdateState.Installing -> true
            else -> false
        }

    val pendingInfo: ReleaseInfo?
        get() = when (val s = state) {
            is UpdateState.Available -> s.info; is UpdateState.Downloading -> s.info; is UpdateState.Ready -> s.info
            is UpdateState.Installing -> s.info; is UpdateState.Failed -> s.info; else -> null
        }

    fun installedVersion(ctx: Context): String = try {
        @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    // ---------------------------------------------------------------- remembering the last result
    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(ctx)
        lastCheck = p.getLong("last", 0L); skipped = p.getString("skip", "") ?: ""
        val tag = p.getString("r_tag", null) ?: return
        if (!UpdateMath.isNewer(tag, installedVersion(ctx))) { p.edit().remove("r_tag").apply(); cleanup(ctx); return }   // we are already on it (or past it)
        val apk = p.getString("r_apk", null)
        val asset = if (apk != null) AssetInfo(apk, p.getString("r_url", "") ?: "", p.getLong("r_size", 0), p.getString("r_sha", null), p.getString("r_shaUrl", null)) else null
        state = UpdateState.Available(ReleaseInfo(tag, p.getString("r_name", "") ?: "", p.getString("r_notes", "") ?: "", p.getString("r_page", "") ?: "", p.getString("r_pub", "") ?: "", p.getBoolean("r_pre", false), asset))
    }

    private fun remember(ctx: Context, info: ReleaseInfo?) {
        val e = prefs(ctx).edit().putLong("last", lastCheck)
        if (info == null) e.remove("r_tag") else {
            e.putString("r_tag", info.tag).putString("r_name", info.name).putString("r_notes", info.notes).putString("r_page", info.page).putString("r_pub", info.published).putBoolean("r_pre", info.pre)
            val a = info.asset
            if (a == null) e.remove("r_apk") else e.putString("r_apk", a.name).putString("r_url", a.url).putLong("r_size", a.size).putString("r_sha", a.sha256).putString("r_shaUrl", a.shaUrl)
        }
        e.apply()
    }

    // ---------------------------------------------------------------- checking
    /** Starts a check in the background. [manual] shows the "Checking" state and reports errors; the automatic check stays silent on errors. */
    fun check(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext
        if (state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing) return
        checkJob = scope.launch { checkNow(app, manual) }
    }

    /** Checks only when it has been a while since the last one and the user left automatic checks on. Used when the app opens. */
    fun autoCheckOnOpen(ctx: Context) {
        ensureLoaded(ctx)
        if (Prefs.read(ctx).updAuto && System.currentTimeMillis() - lastCheck > 6 * 3_600_000L) check(ctx, false)
    }

    suspend fun checkNow(ctx: Context, manual: Boolean): UpdateState {
        ensureLoaded(ctx)
        val before = state
        if (before is UpdateState.Checking || before is UpdateState.Downloading || before is UpdateState.Installing) return before
        if (manual) state = UpdateState.Checking
        val settings = Prefs.read(ctx)
        val now = System.currentTimeMillis()
        val result = withContext(Dispatchers.IO) { fetch(ctx, settings) }
        if (result.error != null) {
            state = if (manual) UpdateState.Failed(result.error, null) else before
            return state
        }
        lastCheck = now
        val newest = UpdateMath.newest(result.list, settings.updPre)
        if (newest == null) { remember(ctx, null); state = UpdateState.NoReleases(now); return state }
        if (!UpdateMath.isNewer(newest.tag, installedVersion(ctx))) { remember(ctx, null); state = UpdateState.UpToDate(now); return state }
        remember(ctx, newest)
        state = if (before is UpdateState.Ready && before.info.tag == newest.tag) before else UpdateState.Available(newest)
        return state
    }

    private class Fetched(val list: List<ReleaseInfo>, val error: String?)

    private fun fetch(ctx: Context, s: Settings): Fetched {
        if (!repoRe.matches(s.updRepo)) return Fetched(emptyList(), "The update source \"${s.updRepo}\" is not a valid owner/name.")
        return try {
            val c = open("https://api.github.com/repos/${s.updRepo}/releases?per_page=30", ctx, "application/vnd.github+json")
            try {
                when (val code = c.responseCode) {
                    200 -> Fetched(UpdateMath.releases(c.inputStream.bufferedReader().use { it.readText().take(4_000_000) }, Build.SUPPORTED_ABIS.toList()), null)
                    404 -> Fetched(emptyList(), "GitHub could not find ${s.updRepo}. The repository may be private or the name may be wrong.")
                    403, 429 -> Fetched(emptyList(), if (c.getHeaderField("X-RateLimit-Remaining") == "0") "GitHub's request limit was reached. Try again in a little while." else "GitHub refused the request (HTTP $code).")
                    else -> Fetched(emptyList(), "GitHub answered with HTTP $code.")
                }
            } finally { c.disconnect() }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Fetched(emptyList(), "Could not reach GitHub. Check your connection and try again.") }
    }

    private fun open(url: String, ctx: Context, accept: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000; c.instanceFollowRedirects = true
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "PebbleBattery/${installedVersion(ctx)} (Android ${Build.VERSION.RELEASE})")
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        return c
    }

    // ---------------------------------------------------------------- downloading
    fun download(ctx: Context) {
        val app = ctx.applicationContext
        val info = (state as? UpdateState.Available)?.info ?: (state as? UpdateState.Failed)?.info ?: return
        val asset = info.asset ?: return
        dlJob = scope.launch { downloadNow(app, info, asset) }
    }

    fun cancel() {
        dlJob?.cancel(); dlJob = null
    }

    private fun trustedHost(u: URL) = u.protocol == "https" && (u.host == "github.com" || u.host.endsWith(".github.com") || u.host.endsWith(".githubusercontent.com"))

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(65536)
        f.inputStream().use { i -> while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fetchSha(ctx: Context, url: String): String? = try {
        val u = URL(url)
        if (!trustedHost(u)) null else {
            val c = open(url, ctx, "application/octet-stream")
            try { if (c.responseCode == 200) UpdateMath.parseSha(c.inputStream.bufferedReader().use { it.readText().take(2000) }) else null } finally { c.disconnect() }
        }
    } catch (e: Exception) { null }

    private suspend fun downloadNow(ctx: Context, info: ReleaseInfo, asset: AssetInfo) {
        state = UpdateState.Downloading(info, 0, asset.size)
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val safe = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(dir, safe); val part = File(dir, "$safe.part")
        try {
            val want = asset.sha256 ?: asset.shaUrl?.let { fetchSha(ctx, it) }
            if (want != null && out.exists() && (asset.size <= 0 || out.length() == asset.size) && sha256(out) == want) { state = UpdateState.Ready(info, out.path, true); return }
            val u = URL(asset.url)
            if (!trustedHost(u)) { state = UpdateState.Failed("The release points at a download address that is not on GitHub, so it was not fetched.", info); return }
            val c = open(asset.url, ctx, "application/octet-stream")
            try {
                if (c.responseCode != 200) { state = UpdateState.Failed("GitHub answered with HTTP ${c.responseCode} for the download.", info); return }
                val total = c.contentLengthLong.takeIf { it > 0 } ?: asset.size
                val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(65536); var done = 0L; var lastT = 0L
                c.inputStream.use { i -> part.outputStream().use { o ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = i.read(buf); if (n < 0) break
                        o.write(buf, 0, n); md.update(buf, 0, n); done += n
                        val t = System.currentTimeMillis()
                        if (t - lastT > 150) { lastT = t; state = UpdateState.Downloading(info, done, total) }
                    }
                } }
                val got = md.digest().joinToString("") { "%02x".format(it) }
                when {
                    asset.size > 0 && part.length() != asset.size -> { part.delete(); state = UpdateState.Failed("The download was cut short. Try again.", info) }
                    want != null && got != want -> { part.delete(); state = UpdateState.Failed("The file did not match the checksum published with the release, so it was thrown away. Try again.", info) }
                    !looksLikeApk(part) -> { part.delete(); state = UpdateState.Failed("The downloaded file is not an APK.", info) }
                    else -> { out.delete(); part.renameTo(out); state = UpdateState.Ready(info, out.path, want != null) }
                }
            } finally { c.disconnect() }
        } catch (e: CancellationException) {
            part.delete(); state = UpdateState.Available(info); throw e
        } catch (e: Exception) {
            part.delete(); state = UpdateState.Failed("The download failed: ${e.message ?: "network error"}", info)
        }
    }

    private fun looksLikeApk(f: File): Boolean = try {
        f.inputStream().use { val b = ByteArray(4); it.read(b) == 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2].toInt() == 3 && b[3].toInt() == 4 }
    } catch (e: Exception) { false }

    // ---------------------------------------------------------------- installing
    fun canInstall(ctx: Context): Boolean = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        try {
            ctx.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { /* no such settings screen on this phone */ }
    }

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val ready = state as? UpdateState.Ready ?: return
        if (!canInstall(app)) { openInstallPermission(app); return }
        readyBeforeInstall = ready
        state = UpdateState.Installing(ready.info)
        scope.launch {
            try {
                val file = File(ready.path); require(file.exists()) { "the downloaded file is gone" }
                val pi = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = pi.createSession(params)
                pi.openSession(id).use { sess ->
                    file.inputStream().use { i -> sess.openWrite("update.apk", 0, file.length()).use { o -> i.copyTo(o); sess.fsync(o) } }
                    val intent = Intent(app, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION).setPackage(app.packageName)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    sess.commit(PendingIntent.getBroadcast(app, id, intent, flags).intentSender)
                }
            } catch (e: Exception) { state = UpdateState.Failed("Could not start the install: ${e.message}", ready.info) }
        }
    }

    /** Called by UpdateReceiver with the system's verdict. On success Android normally restarts the app, so this rarely runs to the end. */
    fun onResult(ctx: Context, status: Int, message: String?) {
        val info = pendingInfo
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> { cleanup(ctx); prefs(ctx).edit().remove("r_tag").apply(); state = UpdateState.Idle }
            PackageInstaller.STATUS_FAILURE_ABORTED -> state = readyBeforeInstall ?: UpdateState.Failed("The install was cancelled.", info)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> state = UpdateState.Failed("Android refused the update because the new file is signed with a different key than the app on this phone. Every release has to be signed with the same key. Until then, uninstall this app once and install the release (settings and history will be lost; export a backup first).", info)
            PackageInstaller.STATUS_FAILURE_STORAGE -> state = UpdateState.Failed("There is not enough storage space to install the update.", info)
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> state = UpdateState.Failed("This release does not work with this phone's Android version or CPU.", info)
            PackageInstaller.STATUS_FAILURE_INVALID -> state = UpdateState.Failed("Android says the downloaded file is not a valid app package.", info)
            else -> state = UpdateState.Failed("The install did not finish${if (message.isNullOrBlank()) "" else ": $message"}.", info)
        }
    }

    private fun cleanup(ctx: Context) {
        try { File(ctx.cacheDir, "updates").listFiles()?.forEach { it.delete() } } catch (e: Exception) { }
    }

    // ---------------------------------------------------------------- skipping and notifying
    fun skip(ctx: Context, tag: String) {
        prefs(ctx).edit().putString("skip", tag).apply(); skipped = tag
    }

    fun unskip(ctx: Context) { prefs(ctx).edit().remove("skip").apply(); skipped = "" }

    /** One notification per release, and none for a skipped one. */
    fun notifyOnce(ctx: Context, info: ReleaseInfo) {
        val p = prefs(ctx)
        if (info.tag == skipped || p.getString("notified", "") == info.tag) return
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(ctx, MainActivity::class.java).putExtra("page", "Updates").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, 41, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(4101, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_notif).setContentTitle("Pebble Battery update")
            .setContentText("${info.tag} is available").setContentIntent(pi).setAutoCancel(true).build())
        p.edit().putString("notified", info.tag).apply()
    }
}

/** Receives the PackageInstaller result. Registered in the manifest, not exported. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { ctx.startActivity(confirm) } catch (e: Exception) { Updater.onResult(ctx, PackageInstaller.STATUS_FAILURE, "Android would not open its install prompt") }
            }
        } else Updater.onResult(ctx, status, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
    companion object { const val ACTION = "com.pebble.battery.INSTALL_RESULT" }
}

/** The once-a-day background check. It only runs while "Check automatically" is on and there is a network. */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!Prefs.read(applicationContext).updAuto) return Result.success()
        val st = Updater.checkNow(applicationContext, manual = false)
        if (st is UpdateState.Available) Updater.notifyOnce(applicationContext, st.info)
        return Result.success()
    }
}

object UpdateSchedule {
    private const val NAME = "pebble-update-check"
    fun apply(ctx: Context, s: Settings) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        Updater.ensureLoaded(ctx)
        if (s.updAuto) wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
        else wm.cancelUniqueWork(NAME)
    }
}
