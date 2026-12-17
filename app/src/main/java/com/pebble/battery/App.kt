package com.pebble.battery

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Hub.init(this)
    }
}

private const val DAY = 86_400_000L

/**
 * The one place the app's state lives. The monitor service, the background worker, the widgets and the screens all talk to this object.
 * Readings arrive through [onSample]; everything is processed on one worker thread (so the session tracker and the alarm engine never see two readings at once),
 * and the results are published as Compose state that the screens read directly.
 */
object Hub {
    private lateinit var appRef: Application
    val ctx: Context get() = appRef

    // ---------------------------------------------------------------- state the screens read
    private var _settings: Settings by mutableStateOf(Settings())
    val settings: Settings get() = _settings          // read-only here: change it with setSettings/update (a public setter would clash with setSettings on the JVM)
    var cur: Sample? by mutableStateOf(null)
        private set
    var samples: List<Sample> by mutableStateOf(emptyList())          // last 7 days
        private set
    var sessions: List<Session> by mutableStateOf(emptyList())
        private set
    var open: Session? by mutableStateOf(null)
    /** What the phone is doing now as a session: [open], except for the five minutes after a plug or unplug, when [open] is still the old one (see [LiveSession]). */
    var liveSession: Session? by mutableStateOf(null)
        private set
    var health: Health by mutableStateOf(Health())
        private set
    var cycles: Int by mutableStateOf(0)
        private set
    var cyclesReported: Boolean by mutableStateOf(false)
        private set
    var ttf: Ttf? by mutableStateOf(null)
        private set
    var drain: Drain? by mutableStateOf(null)
        private set
    var overnight: Overnight? by mutableStateOf(null)
        private set
    var today: Split by mutableStateOf(Split())
        private set
    var last24: Split by mutableStateOf(Split())
    /** Current in mA over the last 10 minutes, one point per reading: every second while the screen is on, so the live chart is full the moment it opens. */
    var live: List<Pair<Long, Float>> by mutableStateOf(emptyList())
    /** Current in mA over the last 6 hours, one point (the mean) per 5 seconds. Kept in a file, so the Electric current chart is the same after the app is reopened. */
    var curSeries: List<Pair<Long, Float>> by mutableStateOf(emptyList())
        private set
    var since: Split by mutableStateOf(Split())       // since the running charge or discharge began (the notification's details)
        private set
    /** Time, battery points and charge used on battery: since the running discharge began ([rates1], null while charging) and over the last 24 hours. Every rate is made from these. */
    var rates1: Rates? by mutableStateOf(null)
        private set
    var rates24: Rates by mutableStateOf(Rates())
        private set
    /** The battery size in mAh the percentages are worked out against (estimated, or the one typed in; 0 when neither is known). */
    var capUsed: Int by mutableStateOf(0)
    /** The charge counter reports about half of the declared size, steadily: a two-cell phone (see [CellCheck]). Only a suggestion; the switch is the reader's. */
    var twoCellSuspect: Boolean by mutableStateOf(false)
        private set
    var screenLoadMa: Int by mutableStateOf(350)
        private set
    var apps: List<AppShare> by mutableStateOf(emptyList())
        private set
    var appsLoading: Boolean by mutableStateOf(false)
        private set
    var usageAccess: Boolean by mutableStateOf(false)
        private set
    var running: Boolean by mutableStateOf(false)
        private set
    var summary: Session? by mutableStateOf(null)
        private set
    var bestW: Double by mutableStateOf(0.0)
        private set
    var alarmLog: List<AlarmLogEntry> by mutableStateOf(emptyList())
        private set
    val bt: List<BtDevice> get() = BtBattery.list

    // ---------------------------------------------------------------- internals
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "pebble-hub").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var all = ArrayList<Sample>()
    private var sess = ArrayList<Session>()
    internal val cal = CurrentCal()
    private var tracker = SessionTracker()
    private var alarmEngine = AlarmEngine()
    private var curve: Curve? = null
    private var initialised = false
    private var lastDerived = 0L
    private val moveTracker = MoveTracker()
    private var lastWidgets = 0L
    private var lastCompact = 0L
    private var lastCurve = 0L
    private var lastHeavy = 0L
    private val liveRing = ArrayList<Pair<Long, Float>>()
    private val curLog = CurrentLog()
    private val curPending = ArrayList<String>()       // finished points not yet written to the file; guarded by liveRing
    private var lastCurFlush = 0L
    @Volatile var onLive: ((Sample) -> Unit)? = null

    private inline fun safe(block: () -> Unit) { try { block() } catch (e: Exception) { } }

    fun init(app: Application) {
        if (initialised) return
        initialised = true
        WorkStats.since = System.currentTimeMillis()
        appRef = app
        _settings = Prefs.read(app)
        Notifier.ensureChannels(app)
        usageAccess = UsageReader.hasAccess(app)
        lastCompact = System.currentTimeMillis()
        scope.launch { load() }
        safe { UpdateSchedule.apply(app, settings) }
        if (settings.setupDone) safe { SampleWorker.schedule(app) }
    }

    /**
     * Once, on the first start of a version that knows how: if no battery size was typed in, take the one the phone declares to Android. Percent figures divide by the
     * battery's size, and without one they fall back to a size worked out from the charge counter at the current level, which can be far off. It never overwrites a
     * typed size and never runs twice, so clearing the size by hand is respected.
     */
    private fun probeDesign() {
        val probe = appRef.getSharedPreferences("pb_probe", Context.MODE_PRIVATE)
        if (settings.designMah > 0 || probe.getBoolean("design", false)) return
        probe.edit().putBoolean("design", true).apply()
        SystemInfo.declaredMah(appRef)?.let { setDesign(it) }
    }

    private fun load() {
        val a = appRef
        val s = Store.loadSamples(a); val ses = Store.loadSessions(a)
        val st = Store.state(a)
        synchronized(lock) { all = s; sess = ses }
        cal.restore(st.getString("cal", "") ?: "")
        probeDesign()
        tracker = SessionTracker.restore(st.getString("tracker", null))
        alarmEngine = AlarmEngine.restore(st.getString("alarm", null))
        bestW = ses.filter { it.isCharge }.maxOfOrNull { it.avgW } ?: 0.0
        alarmLog = Store.loadLog(a)
        restoreCurrent(Store.loadCurrent(a))
        if (s.size > 60_000) compact(System.currentTimeMillis())
        recompute(null)
    }

    // ---------------------------------------------------------------- readings come in here
    fun onSample(s: Sample, event: Boolean = false) {
        cur = s                                    // the screens see every reading at once; storing and the estimates follow on the worker
        synchronized(liveRing) {
            if (liveRing.lastOrNull()?.first != s.t) liveRing.add(s.t to s.mA.toFloat())
            val cut = s.t - 10 * 60_000L
            while (liveRing.isNotEmpty() && liveRing[0].first < cut) liveRing.removeAt(0)
            live = ArrayList(liveRing)
            curLog.add(s.t, s.mA.toFloat())?.let { curPending.add(CurrentLog.encode(it)); curSeries = curLog.snapshot() }
        }
        scope.launch { handle(s, event) }
    }

    /** Takes a reading right now. The service does this every second while the screen is on; the activity does it when no service is running, so the screens are live either way. */
    fun pulse() { try { Sampler.read(appRef, cal, settings.calib, settings.designMah)?.let { onSample(it) } } catch (e: Exception) { } }

    /** Keeps one reading: the list, the file, the sessions and the alarms. */
    private fun store(s: Sample, st: Settings, routine: Boolean) {
        val a = appRef
        WorkStats.stored.incrementAndGet()
        synchronized(lock) { all.add(s) }
        Store.appendSample(a, s)
        tracker.bestW = bestW
        tracker.feed(s)?.let { onClosed(it) }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val off = drain?.offPctPerH?.takeIf { !s.screen && it > 0 }
        for (e in alarmEngine.check(s, st.alarms, off, hour)) fire(e, st)
        if (routine) saveState()
    }

    private fun handle(s: Sample, event: Boolean) {
        val a = appRef; val st = settings
        val prev = synchronized(lock) { all.lastOrNull() }
        val interval = st.intervalSec.coerceIn(10, 3600) * 1000L
        val changed = prev == null || s.level != prev.level || s.plug != prev.plug || s.screen != prev.screen || s.status != prev.status
        val due = prev == null || s.t - prev.t >= interval * 0.8
        // A charge counter that updates in steps (or only every half minute) holds its value in between, and a rate worked out to "now" would slide down until the next update
        // (see Rates). So the reading at which the counter moved is kept too, which tells when it moved (MoveTracker: not twice within 10 s, and the one at the move, not the one
        // that arrives when the 10 s are up). It is stored before the current reading, so the list stays in time order.
        val moved = moveTracker.onRead(s, prev)
        val routine = due || changed || event
        var stored = false
        if (prev == null || s.t > prev.t) {
            if (moved != null && moved !== s && (prev == null || moved.t > prev.t)) store(moved, st, false)
            if (routine || moved === s) { store(s, st, routine); stored = true }
            else if (moved != null && moved !== s) stored = true
        }
        open = tracker.running(s.t)
        // While the screen is on everything is worked out every second, and the notification is built from those fresh numbers (it used to be built first,
        // so it showed the previous round: its figures could differ from the app's). With the screen off nobody is looking, so it stays at the sampling interval.
        if (stored || s.t - lastDerived >= (if (s.screen) 900 else 30_000)) recompute(s, heavy = (stored && routine) || s.t - lastHeavy >= 30_000)
        onLive?.invoke(s)
        safe { Overlay.sync(a) }
        // Widgets: every 10 s while the screen is on; with it off nobody sees them, so only when something real changed or every 5 minutes (they are redrawn the moment the screen turns on)
        if ((stored && changed) || s.t - lastWidgets > (if (s.screen) 10_000L else 300_000L)) { lastWidgets = s.t; safe { Widgets.refreshAll(a) } }
        if (s.t - lastCurFlush >= 30_000 || !s.screen) flushCurrent()
        if (stored && s.t - lastCompact > 6 * 3_600_000L) compact(s.t)
    }

    /** Puts the saved current history back, next to anything that arrived while the file was being read. */
    private fun restoreCurrent(saved: List<Pair<Long, Float>>) {
        val now = System.currentTimeMillis()
        val kept = synchronized(liveRing) {
            curLog.load(saved + curLog.snapshot())
            val snap = curLog.snapshot()
            val merged = (snap.filter { it.first >= now - 10 * 60_000L } + liveRing).sortedBy { it.first }
            liveRing.clear()
            var prev = Long.MIN_VALUE
            for (p in merged) if (p.first > prev) { liveRing.add(p); prev = p.first }
            live = ArrayList(liveRing); curSeries = snap
            snap
        }
        Store.rewriteCurrent(appRef, kept)
    }

    /** Writes the finished current points that are waiting. Called from the worker, and when the service stops. */
    fun flushCurrent() {
        val lines = synchronized(liveRing) { if (curPending.isEmpty()) return; val l = ArrayList(curPending); curPending.clear(); l }
        Store.appendCurrent(appRef, lines); lastCurFlush = System.currentTimeMillis()
    }

    private fun onClosed(c: Session) {
        val a = appRef
        synchronized(lock) { sess.add(c) }
        Store.appendSession(a, c)
        if (c.isCharge && c.avgW > bestW) bestW = c.avgW
        if (c.isCharge && (c.delta != 0 || c.mAh > 0)) {
            summary = c
            if (settings.summaryNote) safe { Notifier.summary(a, c, settings) }
        }
        curve = null
    }

    private fun fire(e: AlarmEvent, st: Settings) {
        safe { Notifier.alarm(appRef, e, st) }
        val (t, b) = alarmText(e, st.tempF)
        alarmLog = (listOf(AlarmLogEntry(System.currentTimeMillis(), t, b)) + alarmLog).take(50)
        Store.saveLog(appRef, alarmLog)
    }

    private fun saveState() {
        Store.state(appRef).edit().putString("tracker", tracker.encode()).putString("alarm", alarmEngine.encode()).putString("cal", cal.state()).apply()
    }

    private fun compact(now: Long) {
        val snap = synchronized(lock) { all.toList() }
        val c = Compactor.compact(snap, now)
        synchronized(lock) { all = ArrayList(c) }
        Store.rewriteSamples(appRef, c)
        Store.rewriteCurrent(appRef, synchronized(liveRing) { curLog.snapshot() })
        lastCompact = now
    }

    private fun tail(cutoff: Long): List<Sample> = synchronized(lock) {
        var i = all.size
        while (i > 0 && all[i - 1].t >= cutoff) i--
        ArrayList(all.subList(i, all.size))
    }

    private fun startOfDay(now: Long): Long = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private fun capacity(c: Sample): Int = when {
        health.capMah > 0 -> health.capMah
        settings.designMah > 0 -> settings.designMah
        c.uah > 0 && c.level >= 15 -> (c.uah / 1000.0 * 100 / c.level).toInt()
        else -> 0
    }

    /**
     * Everything derived from the history. The light figures (time on and off, drain, time left, time to full) are worked out every second while the
     * screen is on, from the last day only. The heavy ones (health, cycles, the week's samples, the charge curve) need the whole week and run with each stored reading.
     * A reading that is not stored yet is counted too, so the times tick up every second instead of jumping at each sampling interval.
     */
    private fun recompute(c0: Sample?, heavy: Boolean = true) {
        val now = System.currentTimeMillis(); lastDerived = now
        val st = settings
        val c = c0 ?: cur
        val o = open
        val week = if (heavy) tail(now - 7 * DAY) else tail(minOf(now - DAY, startOfDay(now), o?.start ?: Long.MAX_VALUE))
        val w = if (c != null && (week.isEmpty() || c.t > week.last().t)) week + c else week
        if (heavy) {
            lastHeavy = now
            val ses = synchronized(lock) { sess.toList() }
            if (week.size != samples.size || week.lastOrNull() !== samples.lastOrNull()) samples = week
            if (ses.size != sessions.size || ses.lastOrNull() != sessions.lastOrNull()) sessions = ses
            health = HealthEst.estimate(ses, st.designMah, now)
            twoCellSuspect = !st.calib.twoCell && CellCheck.suspectsTwoCell(week, st.designMah)
            cyclesReported = Sampler.cycleCount >= 0
            cycles = if (cyclesReported) Sampler.cycleCount else HealthEst.cycles(ses, if (st.designMah > 0) st.designMah else health.capMah).roundToInt()
            screenLoadMa = UsageMath.screenLoadMa(week)
            if (curve == null || now - lastCurve > 10 * 60_000L) { curve = CurveLearn.learn(week); lastCurve = now }
            overnight = DrainEst.overnight(week, now)
        }
        today = UsageMath.split(w, startOfDay(now), now)
        last24 = UsageMath.split(w, now - DAY, now)
        val ls = if (c != null) LiveSession.of(tracker, w, c, now) else o
        liveSession = ls
        since = ls?.let { UsageMath.split(w, it.start, now) } ?: Split()
        if (c != null) {
            val cap = capacity(c)
            capUsed = cap
            val fine = curSeries
            val w24 = RateCalc.window(w, now - DAY, now, fine = fine)
            val w1 = ls?.takeIf { !it.isCharge }?.let { RateCalc.window(w, it.start, now, fine = fine) }
            rates24 = w24; rates1 = w1
            ttf = if (c.charging) Ttfmath.timeToFull(c.level, cap, c.mA, curve, screenLoadMa) else null
            drain = if (!c.plugged) RateCalc.refine(DrainEst.estimate(w, now, c.level), w1, w24, c.level, cap) else null
        }
    }

    // ---------------------------------------------------------------- events from the service
    fun markRunning(b: Boolean) { running = b }

    fun onScreen(on: Boolean) {
        scope.launch {
            if (on) { checkOvernight(); lastWidgets = System.currentTimeMillis(); safe { Widgets.refreshAll(appRef) } }
            safe { Aod.onScreen(appRef, on) }
        }
    }

    fun onPower(plugged: Boolean) {
        scope.launch { safe { Aod.onPower(appRef, plugged) } }
    }

    private fun checkOvernight() {
        if (!settings.overnightNote) return
        val now = System.currentTimeMillis()
        val o = DrainEst.overnight(tail(now - 36 * 3_600_000L), now) ?: return
        val st = Store.state(appRef)
        if (now - o.to < 15 * 60_000L && st.getLong("ovTo", 0L) != o.to) {
            st.edit().putLong("ovTo", o.to).apply()
            safe { Notifier.overnight(appRef, o, settings) }
        }
    }

    // ---------------------------------------------------------------- actions for the screens
    fun setSettings(s: Settings) {
        val old = settings
        _settings = s
        Prefs.write(appRef, s)
        scope.launch {
            if (old.designMah != s.designMah || old.calib != s.calib) recompute(cur)
            if (old.updAuto != s.updAuto) safe { UpdateSchedule.apply(appRef, s) }
            if (old.theme != s.theme || old.accent != s.accent || old.customAccent != s.customAccent) safe { Widgets.refreshAll(appRef) }
            safe { Overlay.sync(appRef) }
            cur?.let { onLive?.invoke(it) }
        }
    }

    fun update(f: (Settings) -> Settings) = setSettings(f(settings))

    fun setDesign(mAh: Int) = update { it.copy(designMah = mAh.coerceIn(0, 30_000)) }

    fun startMonitor() {
        safe { SampleWorker.schedule(appRef) }
        safe { MonitorService.start(appRef) }
    }

    fun stopMonitor() {
        safe { MonitorService.stop(appRef) }
        running = false
    }

    fun refreshUsageAccess() { usageAccess = UsageReader.hasAccess(appRef) }

    fun refreshApps() {
        if (appsLoading) return
        appsLoading = true
        ioScope.launch {
            try {
                usageAccess = UsageReader.hasAccess(appRef)
                if (!usageAccess) apps = emptyList() else {
                    val now = System.currentTimeMillis()
                    apps = AppMath.allocate(UsageReader.foreground(appRef, startOfDay(now), now), today.onMah, today.offMah)
                }
            } catch (e: Exception) { apps = emptyList() } finally { appsLoading = false }
        }
    }

    fun clearSummary() { summary = null }

    /** Recalculates health, time to full and drain from the stored readings (the Recalculate button). */
    fun recalc() { scope.launch { recompute(cur) } }

    fun chargeCurve(): Curve? = curve

    fun report(days: Int): ReportData {
        val now = System.currentTimeMillis()
        return ReportMath.build(tail(now - days * DAY), synchronized(lock) { sess.toList() }, apps, health, now - days * DAY, now)
    }

    fun sessionsOf(kind: Int): List<Session> = sessions.filter { it.kind == kind }

    fun csvSamples(): String = Csv.samples(synchronized(lock) { all.toList() })
    fun csvSessions(): String = Csv.sessions(synchronized(lock) { sess.toList() })

    fun bundle(): ByteArray {
        val (s, ses) = synchronized(lock) { all.toList() to sess.toList() }
        val m = LinkedHashMap<String, String>()
        Prefs.raw(appRef).all.forEach { (k, v) -> BundleFormat.typed(v)?.let { m[k] = it } }
        return BundleFormat.encode(s, ses, m)
    }

    /** Replaces the history and the settings with a backup. False when the bytes are not a backup. */
    fun restore(b: ByteArray): Boolean {
        val d = BundleFormat.decode(b) ?: return false
        if (d.samples.isEmpty() && d.sessions.isEmpty() && d.settings.isEmpty()) return false
        val a = appRef
        synchronized(lock) { all = ArrayList(d.samples); sess = ArrayList(d.sessions) }
        Store.rewriteSamples(a, d.samples); Store.rewriteSessions(a, d.sessions)
        val e = Prefs.raw(a).edit().clear()
        for ((k, v) in d.settings) when (val x = BundleFormat.untyped(v)) {
            is Int -> e.putInt(k, x); is Long -> e.putLong(k, x); is Boolean -> e.putBoolean(k, x); is Float -> e.putFloat(k, x); is String -> e.putString(k, x)
        }
        e.apply()
        _settings = Prefs.read(a)
        scope.launch {
            tracker = SessionTracker(); alarmEngine = AlarmEngine(); saveState()
            bestW = d.sessions.filter { it.isCharge }.maxOfOrNull { it.avgW } ?: 0.0
            curve = null; recompute(cur)
        }
        return true
    }

    fun clearHistory() {
        scope.launch {
            synchronized(lock) { all.clear(); sess.clear() }
            Store.clearAll(appRef)
            tracker = SessionTracker(); alarmEngine = AlarmEngine(); curve = null
            summary = null; alarmLog = emptyList(); bestW = 0.0
            recompute(cur)
        }
    }

    fun testAlarm(kind: AlarmKind) {
        val a = settings.alarms
        val v = when (kind) {
            AlarmKind.Full -> a.fullLevel.toDouble(); AlarmKind.Level -> a.level.toDouble(); AlarmKind.Low -> a.low.toDouble(); AlarmKind.Critical -> a.critical.toDouble()
            AlarmKind.Hot -> a.heatC.toDouble(); AlarmKind.Cold -> a.coldC.toDouble(); AlarmKind.FastDrain -> a.drainPctH
        }
        safe { Notifier.alarm(appRef, AlarmEvent(kind, v, false), settings) }
    }
}
