package com.pebble.battery

import java.time.ZoneId
import kotlin.math.abs

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }
private fun near(name: String, got: Double, want: Double, tol: Double) = check(name, abs(got - want) <= tol, "got $got want $want ±$tol")

private const val MIN = 60_000L
private const val T0 = 1_700_000_000_000L

/** A reading. up/real advance by [dt] while the screen is on and mostly stand still while it is off (deep sleep). */
private fun sm(t: Long, level: Int, mA: Int = -300, plug: Int = PLUG_NONE, status: Int = STATUS_DISCHARGING, screen: Boolean = false, up: Long = t, real: Long = t, uah: Long = level * 50_000L, t10: Int = 310, mV: Int = 4000) =
    Sample(t, level, mA, mV, t10, plug, uah, screen, up, real, status)

/** A 5000 mAh phone charging from [from] to [to] percent at one point per minute. The last reading reports FULL when [to] is 100. */
private fun chargeRun(start: Long, from: Int, to: Int, mA: Int = 2000, plug: Int = PLUG_AC): List<Sample> =
    (from..to).mapIndexed { i, l -> sm(start + i * MIN, l, mA, plug, if (l == 100) STATUS_FULL else STATUS_CHARGING, up = start + i * MIN, real = start + i * MIN) }

fun main() {
    // ---------------------------------------------------------------- sessions
    run {
        val tr = SessionTracker(); var closed: Session? = null
        for (s in chargeRun(T0, 20, 100)) tr.feed(s).let { if (it != null) closed = it }
        val c = closed
        check("charge to full closes with full=true", c != null && c.full && c.isCharge && c.startLevel == 20 && c.endLevel == 100, "$c")
        near("charge mAh from counter", (c?.mAh ?: 0).toDouble(), 4000.0, 5.0)
        near("capacity estimate", (c?.capEst ?: 0).toDouble(), 5000.0, 60.0)
        check("score is 0..100", (c?.score ?: -1) in 1..100, "${c?.score}")
        check("nothing running after full", tr.running(T0 + 99 * MIN) == null)
    }
    run {
        val tr = SessionTracker(); var closed: Session? = null; var second: Session? = null
        for (s in chargeRun(T0, 40, 60)) tr.feed(s)
        val e = T0 + 21 * MIN
        for (i in 0..9) tr.feed(sm(e + i * MIN, 60, -300, PLUG_NONE, STATUS_DISCHARGING)).let { if (it != null) closed = it }
        check("early unplug closes the charge after the hold", closed != null && closed!!.isCharge && !closed!!.full && closed!!.endLevel == 60, "$closed")
        second = tr.running(e + 10 * MIN)
        check("a discharge session starts at unplug", second != null && !second!!.isCharge && second!!.open)
    }
    run {
        val tr = SessionTracker(); var closed: Session? = null
        for (s in chargeRun(T0, 30, 40)) tr.feed(s)
        val e = T0 + 11 * MIN
        tr.feed(sm(e, 41, -300, PLUG_NONE, STATUS_DISCHARGING)); tr.feed(sm(e + MIN, 41, -300, PLUG_NONE, STATUS_DISCHARGING))
        for (s in chargeRun(e + 2 * MIN, 42, 50)) tr.feed(s).let { if (it != null) closed = it }
        val r = tr.running(e + 12 * MIN)
        check("cable flicker under 5 minutes does not split", closed == null && r != null && r.isCharge && r.startLevel == 30, "$r")
    }
    run {
        val tr = SessionTracker(); var closed: Session? = null; var any = false
        tr.feed(sm(T0, 50, 800, PLUG_AC, STATUS_CHARGING)); tr.feed(sm(T0 + 2 * MIN, 50, 800, PLUG_AC, STATUS_CHARGING))
        for (i in 0..9) tr.feed(sm(T0 + (3 + i) * MIN, 50)).let { if (it != null) { closed = it; any = true } }
        check("2 minute charge with no change is dropped", !any, "$closed")
    }
    run {
        val tr = SessionTracker(); var closed: Session? = null
        // 30 minutes of discharge: first 10 screen on (clock runs with uptime), then 20 off (real runs, uptime barely moves = deep sleep)
        var up = T0; var real = T0
        for (i in 0..30) {
            val on = i < 10
            tr.feed(sm(T0 + i * MIN, 80 - i / 3, if (on) -700 else -60, screen = on, up = up, real = real, uah = 4_000_000L - i * 20_000L))
            real += MIN; up += if (on) MIN else 6_000
        }
        for (i in 31..40) tr.feed(sm(T0 + i * MIN, 70, 1500, PLUG_AC, STATUS_CHARGING, up = up, real = real)).let { if (it != null) closed = it }
        val c = closed
        check("discharge session closed by plugging in", c != null && !c.isCharge, "$c")
        near("screen on time", (c?.onMs ?: 0) / MIN.toDouble(), 10.0, 1.0)
        check("deep sleep is most of the screen-off time", c != null && c.deepMs > c.awakeMs * 4, "deep=${c?.deepMs} awake=${c?.awakeMs}")
        near("discharge mAh from counter", (c?.mAh ?: 0).toDouble(), 600.0, 5.0)
    }
    run {
        val tr = SessionTracker(); var any = false
        for (i in 0..20) tr.feed(sm(T0 + i * MIN, 90, 0, PLUG_AC, STATUS_NOT_CHARGING)).let { if (it != null) any = true }
        check("plugged but not charging is idle: no session", !any && tr.running(T0 + 21 * MIN) == null)
    }
    run {
        val all = chargeRun(T0, 10, 70) + (0..9).map { sm(T0 + (61 + it) * MIN, 70, -200) } + (0..39).map { sm(T0 + (71 + it) * MIN, 70 - it / 4, -250, screen = it % 5 == 0) }
        val a = SessionTracker(); val b: SessionTracker
        val outA = ArrayList<Session>(); val outB = ArrayList<Session>()
        val half = 35
        for (i in 0 until half) a.feed(all[i])?.let { outA.add(it) }
        b = SessionTracker.restore(a.encode())
        for (i in half until all.size) { a.feed(all[i])?.let { outA.add(it) }; b.feed(all[i])?.let { outB.add(it) } }
        val ra = a.running(T0 + 200 * MIN); val rb = b.running(T0 + 200 * MIN)
        check("encode/restore mid-session gives identical results", ra == rb && outB == outA.drop(outA.size - outB.size), "$ra vs $rb")
        check("garbage restores to a fresh tracker", SessionTracker.restore("junk|1|2").running(T0) == null && SessionTracker.restore(null).running(T0) == null)
    }
    run {
        val tr = SessionTracker(); var closed: Session? = null
        for (s in chargeRun(T0, 40, 50)) tr.feed(s)
        for (i in 0..9) tr.feed(sm(T0 + (12 + i) * MIN, 50)).let { if (it != null) closed = it }
        check("capEst needs 20 readings", closed != null && closed!!.capEst == 0 && closed!!.mAh > 0, "$closed")
    }
    run {
        val tr = SessionTracker(); var closed: Session? = null
        for (i in 0..5) tr.feed(sm(T0 + i * MIN, 60 - i))
        tr.feed(sm(T0 + 60 * MIN, 50))?.let { closed = it }
        check("a 55 minute gap does not end a discharge that is still a discharge", closed == null && tr.running(T0 + 60 * MIN)?.startLevel == 60 && tr.running(T0 + 60 * MIN)?.endLevel == 50, "$closed")
        val tr2 = SessionTracker(); var closed2: Session? = null
        for (i in 0..5) tr2.feed(sm(T0 + i * MIN, 60 - i))
        tr2.feed(sm(T0 + 60 * MIN, 70))?.let { closed2 = it }
        check("a gap after which the level is higher ends the session", closed2 != null && closed2!!.endLevel == 55 && tr2.running(T0 + 60 * MIN)?.startLevel == 70, "$closed2")
    }

    // ---------------------------------------------------------------- alarms
    val cfg = AlarmCfg()
    run {
        val e = AlarmEngine(); val kinds = ArrayList<AlarmKind>()
        for (l in 70..100) e.check(sm(T0, l, 1000, PLUG_AC, STATUS_CHARGING), cfg, null, 12).forEach { kinds.add(it.kind) }
        for (l in 99..100) e.check(sm(T0, l, 100, PLUG_AC, STATUS_FULL), cfg, null, 12).forEach { kinds.add(it.kind) }
        check("charge alarms fire once each", kinds.count { it == AlarmKind.Full } == 1 && kinds.count { it == AlarmKind.Level } == 1, "$kinds")
        check("a 99/100 wobble at full does not repeat the alarm", (0..5).flatMap { e.check(sm(T0, if (it % 2 == 0) 99 else 100, 50, PLUG_AC, STATUS_FULL), cfg, null, 12) }.isEmpty())
        val fresh = AlarmEngine()
        check("plugging in an already-full phone stays quiet", fresh.check(sm(T0, 100, 0, PLUG_AC, STATUS_FULL), cfg, null, 12).isEmpty())
        e.check(sm(T0, 60, -100), cfg, null, 12)
        val again = (60..100 step 5).flatMap { e.check(sm(T0, it, 1000, PLUG_AC, STATUS_CHARGING), cfg, null, 12) }.map { it.kind }
        check("they fire again on the next charge", AlarmKind.Full in again && AlarmKind.Level in again, "$again")
    }
    run {
        val e = AlarmEngine()
        val a = e.check(sm(T0, 20), cfg, null, 12).map { it.kind }
        val b = e.check(sm(T0, 19), cfg, null, 12).map { it.kind }
        val c = e.check(sm(T0, 10), cfg, null, 12).map { it.kind }
        check("low fires once at the threshold", a == listOf(AlarmKind.Low) && b.isEmpty(), "$a $b")
        check("critical fires separately", c == listOf(AlarmKind.Critical), "$c")
        val f = AlarmEngine().check(sm(T0, 8), cfg, null, 12).map { it.kind }
        check("first seen at 8%: only critical", f == listOf(AlarmKind.Critical), "$f")
        val g = AlarmEngine(); g.check(sm(T0, 20), cfg, null, 12)
        check("no re-arm until 3 points above", g.check(sm(T0, 22), cfg, null, 12).isEmpty() && g.check(sm(T0, 21), cfg, null, 12).isEmpty() && g.check(sm(T0, 23), cfg, null, 12).isEmpty() && g.check(sm(T0, 20), cfg, null, 12).size == 1)
    }
    run {
        val q = AlarmCfg(quietOn = true, qFrom = 22, qTo = 7)
        check("quiet hours wrap midnight", listOf(22, 23, 0, 3, 6).all { inQuiet(q, it) } && listOf(7, 8, 12, 21).none { inQuiet(q, it) })
        check("same-day window", inQuiet(AlarmCfg(qFrom = 1, qTo = 5), 3) && !inQuiet(AlarmCfg(qFrom = 1, qTo = 5), 5) && !inQuiet(AlarmCfg(quietOn = false), 3) && !inQuiet(AlarmCfg(qFrom = 4, qTo = 4), 4))
        val night = AlarmEngine().check(sm(T0, 20), q, null, 23)
        check("alarm inside quiet hours is silent", night.size == 1 && night[0].silent)
        val hot = AlarmEngine().check(sm(T0, 50, 1000, PLUG_AC, STATUS_CHARGING, t10 = 430), q, null, 23)
        check("heat alarm is never silenced", hot.size == 1 && hot[0].kind == AlarmKind.Hot && !hot[0].silent)
    }
    run {
        val e = AlarmEngine(); val c = cfg.copy(heatOn = true, heatC = 42)
        val n1 = e.check(sm(T0, 50, t10 = 420), c, null, 12).size; val n2 = e.check(sm(T0, 50, t10 = 430), c, null, 12).size
        e.check(sm(T0, 50, t10 = 399), c, null, 12)
        val n3 = e.check(sm(T0, 50, t10 = 421), c, null, 12).size
        check("heat fires once, re-arms below threshold-2", n1 == 1 && n2 == 0 && n3 == 1, "$n1 $n2 $n3")
        val d = AlarmEngine(); val dc = cfg.copy(drainOn = true, drainPctH = 3.0)
        check("fast drain", d.check(sm(T0, 50), dc, 2.0, 12).isEmpty() && d.check(sm(T0, 50), dc, 3.5, 12).size == 1 && d.check(sm(T0, 50), dc, 4.0, 12).isEmpty())
        val r = AlarmEngine.restore(d.encode())
        check("alarm state survives encode/restore", r.encode() == d.encode() && AlarmEngine.restore("zz").encode() == AlarmEngine().encode())
        check("alarm text mentions the value", alarmText(AlarmEvent(AlarmKind.Hot, 43.0, false), false).second.contains("43") && alarmText(AlarmEvent(AlarmKind.Hot, 43.0, false), true).second.contains("109"))
    }

    // ---------------------------------------------------------------- codec, compactor, csv
    run {
        val s = Sample(T0, 57, -1234, 3876, 351, PLUG_NONE, 5_123_456_789L, true, 123456789L, 987654321L, STATUS_DISCHARGING)
        check("sample round trip", Codec.sample(Codec.sampleLine(s)) == s)
        check("bad sample lines are null", Codec.sample("") == null && Codec.sample("1,2,3") == null && Codec.sample("a,b,c,d,e,f,g,h,i,j") == null)
        val x = Session(KIND_CHARGE, T0, T0 + 3_600_000, 20, 80, 3000, 2800, 11.25, 405, 372, PLUG_AC, 1000, 2000, 3000, 77, 4900, true)
        check("session round trip", Codec.session(Codec.sessionLine(x)) == x)
        check("bad session lines are null", Codec.session("x") == null)
    }
    run {
        val now = T0 + 20L * 86_400_000
        val all = (0 until 20 * 1440).map { sm(T0 + it * MIN, 50, up = 0, real = 0) } + sm(now - 3 * 365L * 86_400_000, 50)
        val out = Compactor.compact(all, now)
        val raw = out.count { now - it.t <= 48 * 3_600_000L }
        check("compactor keeps every raw reading for 48 h", raw in 2879..2881, "$raw")
        check("compactor thins older readings to 5 minute buckets", out.size in 8000..8100, "${out.size}")
        check("compactor output is ascending and unique", out.zipWithNext().all { it.first.t < it.second.t })
        check("compactor drops readings older than 2 years", out.none { it.t < now - 731L * 86_400_000 })
        check("compactor keeps the newest reading", out.last().t == all.filter { it.t <= now }.maxOf { it.t })
        val hourly = Compactor.compact((0 until 100 * 288).map { sm(T0 + it * 5 * MIN, 50) }, T0 + 100L * 86_400_000)
        val old = hourly.filter { (T0 + 100L * 86_400_000) - it.t > 61L * 86_400_000 }
        check("readings older than 60 days become hourly", old.size in 900..960, "${old.size}")
    }
    run {
        val z = ZoneId.of("UTC")
        val csv = Csv.samples(listOf(sm(T0, 50), sm(T0 + MIN, 51)), z).trim().lines()
        check("csv has a header and a row per sample", csv.size == 3 && csv[0].startsWith("time,level_pct") && csv[1].startsWith("2023-11-14 22:13:20,50,"), csv.joinToString(" | "))
        val sc = Csv.sessions(listOf(Session(KIND_DISCHARGE, T0, T0 + 3_600_000, 80, 70, 500, 400, 1.5, 350, 330, 0, 0, 0, 0, 0, 0)), z).trim().lines()
        check("session csv", sc.size == 2 && sc[1].startsWith("discharge,2023-11-14 22:13:20,"), sc.joinToString(" | "))
    }

    // ---------------------------------------------------------------- bundle
    run {
        val ss = listOf(sm(T0, 50, 700, PLUG_AC, STATUS_CHARGING), sm(T0 + MIN, 51, 650, PLUG_AC, STATUS_CHARGING))
        val se = listOf(Session(KIND_CHARGE, T0, T0 + 3_600_000, 20, 80, 3000, 2800, 11.25, 405, 372, PLUG_AC, 1000, 2000, 3000, 77, 4900, true))
        val st = mapOf("theme" to BundleFormat.typed("Dark")!!, "interval" to BundleFormat.typed(60)!!, "glow" to BundleFormat.typed(true)!!, "custom" to BundleFormat.typed(4283787055L)!!, "a_drain" to BundleFormat.typed(3.5f)!!)
        val d = BundleFormat.decode(BundleFormat.encode(ss, se, st))
        check("bundle round trip", d != null && d.samples == ss && d.sessions == se && d.settings == st)
        check("bundle settings come back typed", BundleFormat.untyped("i:60") == 60 && BundleFormat.untyped("l:5") == 5L && BundleFormat.untyped("b:true") == true && BundleFormat.untyped("f:3.5") == 3.5f && BundleFormat.untyped("s:Dark") == "Dark" && BundleFormat.untyped("x:1") == null && BundleFormat.untyped("i:abc") == null && BundleFormat.typed(listOf(1)) == null)
        check("bundle rejects other text", BundleFormat.decode("hello".toByteArray()) == null && BundleFormat.decode(ByteArray(0)) == null && BundleFormat.decode("PEBBLE-BUNDLE 1\n".toByteArray()) == null)
        check("bundle skips bad lines", BundleFormat.decode("PEBBLE-BUNDLE 1\n[samples]\nbad\n${Codec.sampleLine(ss[0])}\n[sessions]\nx\n[settings]\nnoequals\n".toByteArray())?.samples?.size == 1)
    }

    // ---------------------------------------------------------------- crypto
    run {
        val data = "samples\n1,2,3\nsettings\ntheme=Dark\n".repeat(50).toByteArray()
        val pw = "correct horse".toCharArray()
        val blob = BackupCrypto.seal(data, pw)
        check("crypto round trip", BackupCrypto.open(blob, pw)?.contentEquals(data) == true)
        check("wrong passphrase gives null", BackupCrypto.open(blob, "wrong".toCharArray()) == null)
        val bad = blob.copyOf(); bad[blob.size / 2] = (bad[blob.size / 2].toInt() xor 1).toByte()
        check("a changed byte gives null", BackupCrypto.open(bad, pw) == null)
        val hdr = blob.copyOf(); hdr[0] = 'X'.code.toByte()
        check("a changed header gives null", BackupCrypto.open(hdr, pw) == null)
        check("garbage and short input give null", BackupCrypto.open(ByteArray(100) { it.toByte() }, pw) == null && BackupCrypto.open(ByteArray(3), pw) == null)
        check("two seals of the same data differ", !BackupCrypto.seal(data, pw).contentEquals(blob))
        check("empty data works", BackupCrypto.open(BackupCrypto.seal(ByteArray(0), pw), pw)?.size == 0)
        check("the data is compressed", blob.size < data.size / 3, "${blob.size} vs ${data.size}")
    }

    // ---------------------------------------------------------------- wakelock parser
    run {
        val a = """
            All partial wake locks:
            Wake lock u0a56 GCM_CONN_ALARM: 1m 20s 4ms (12 times) max=5000 actual=80004 realtime
            Wake lock 1000 *alarm*: 5m 30s (35 times) realtime
            Wake lock u0a171 AudioIn: 2s 500ms (1 times) realtime

            Wi-Fi network: 12
        """.trimIndent()
        val r = WakeParse.parse(a)
        check("wakelock section format", r.size == 3 && r[0].owner == "1000" && r[0].tag == "*alarm*" && r[0].ms == 330_000L && r[0].count == 35 && r[1].tag == "GCM_CONN_ALARM" && r[1].ms == 80_004L, "$r")
        val b = """
              u0a123:
                Wake lock WakefulPush: 10s 123ms (3 times) max=2000 actual=10123 realtime
                Wake lock SyncLoop: 1h 2m 3s (7 times) background partial
              u0a124:
                Wake lock Other: 5s (1 times) realtime
        """.trimIndent()
        val rb = WakeParse.parse(b)
        check("per-uid format takes the owner from the block", rb.size == 3 && rb[0].tag == "SyncLoop" && rb[0].owner == "u0a123" && rb[0].ms == 3_723_000L && rb[2].owner == "u0a124", "$rb")
        val c = """
              Uid u0a165:
                Wake lock *job*/com.example/.SyncService: 3m (2 times) realtime
                Wake lock *job*/com.example/.SyncService: 1m (1 times) realtime
        """.trimIndent()
        val rc = WakeParse.parse(c)
        check("same lock twice is merged", rc.size == 1 && rc[0].ms == 240_000L && rc[0].count == 3 && rc[0].owner == "u0a165", "$rc")
        check("section is used alone so nothing is counted twice", WakeParse.parse(a + "\n  u0a56:\n    Wake lock GCM_CONN_ALARM: 1m 20s 4ms (12 times) realtime").size == 3)
        check("durations and uids", WakeParse.durationMs("1d 2h 3m 4s 5ms") == 93_784_005L && WakeParse.uidOf("u0a123") == 10_123 && WakeParse.uidOf("1000") == 1000 && WakeParse.uidOf("u10a5") == 1_010_005)
        check("empty or unrelated text gives nothing", WakeParse.parse("").isEmpty() && WakeParse.parse("hello\nworld").isEmpty())
    }

    // ---------------------------------------------------------------- report
    run {
        val s = ArrayList<Sample>()
        for (i in 0..600) s.add(sm(T0 + i * MIN, 100 - i / 12, -300, screen = i % 4 == 0, up = T0 + i * MIN, real = T0 + i * MIN))   // 10 h at 5 %/h
        s.addAll(chargeRun(T0 + 601 * MIN, 50, 90))
        val sess = listOf(Session(KIND_CHARGE, T0, T0 + 1, 50, 90, 2000, 2000, 8.0, 360, 330, PLUG_AC, 0, 0, 0, 55, 5000), Session(KIND_CHARGE, T0, T0 + 2, 20, 80, 3000, 2500, 10.0, 360, 330, PLUG_AC, 0, 0, 0, 82, 5000))
        val r = ReportMath.build(s, sess, emptyList(), Health(), T0, T0 + 700 * MIN, 100)
        near("report average drain", r.avgDrainPctH, 5.0, 0.3)
        check("report charged points", r.chargedPct in 39..40, "${r.chargedPct}")
        check("report downsamples for the chart", r.levels.size <= 101 && r.levels.last().t == s.last().t, "${r.levels.size}")
        check("report picks the best charge by score", r.bestCharge?.score == 82)
        check("report temperature", r.temp != null && r.temp!!.max == 31.0)
    }

    // ---------------------------------------------------------------- formatting
    check("fmtDur", fmtDur(30_000) == "<1m" && fmtDur(45 * MIN) == "45m" && fmtDur(125 * MIN) == "2h 05m" && fmtDur(27 * 60 * MIN) == "1d 3h")
    check("fmtMah fmtW fmtTemp", fmtMah(4820) == "4,820 mAh" && fmtW(12.44) == "12.4 W" && fmtW(0.01) == "<0.1 W" && fmtTemp(334, false) == "33.4°C" && fmtTemp(334, true) == "92.1°F")
    check("fmtDurS shows seconds under an hour", fmtDurS(47 * 60_000L + 52_000) == "47m 52s" && fmtDurS(0) == "0s" && fmtDurS(6 * 3_600_000L + 6 * 60_000) == "6h 06m" && fmtDurS(9_000) == "9s" && fmtDurS(27 * 3_600_000L) == "1d 3h")
    run {
        // the notification details: percent and time lost with the screen on and off since a start time
        fun smp(t: Long, lvl: Int, screen: Boolean, up: Long, real: Long) = Sample(t, lvl, -500, 3800, 300, PLUG_NONE, 0, screen, up, real, STATUS_DISCHARGING)
        val sp = UsageMath.split(listOf(smp(0, 50, true, 0, 0), smp(5 * MIN, 48, false, 5 * MIN, 5 * MIN), smp(40 * MIN, 47, false, 10 * MIN, 40 * MIN)), 0, 40 * MIN)
        check("split: time on and off", sp.onMs == 5 * MIN && sp.offMs == 35 * MIN && sp.deepMs == 30 * MIN && sp.awakeMs == 5 * MIN, "${sp.onMs} ${sp.offMs} ${sp.deepMs} ${sp.awakeMs}")
        check("split: percent lost on and off", Math.abs(sp.onPct - 2.0) < 1e-9 && Math.abs(sp.offPct - 1.0) < 1e-9)
        val none = UsageMath.split(emptyList(), 0, 1000)
        check("split: nothing is zero", none.onMs == 0L && none.onPct == 0.0 && none.offPct == 0.0)
        // a unit choice that gives an impossible number is ignored
        val cal = CurrentCal()
        check("mA chosen but the phone reports micro-amps", cal.toMa(-556_000, Calib(unitMode = 1)) == -556 && cal.toMa(-387, Calib(unitMode = 1)) == -387)
        check("micro-amps chosen but the phone reports milli-amps", cal.toMa(387, Calib(unitMode = 2)) == 387 && cal.toMa(556_000, Calib(unitMode = 2)) == 556)
        check("20 000 or more is never milli-amps, even before anything was learned", CurrentCal().toMa(-387_000, Calib()) == -387)
    }
    check("fmtMa is signed", fmtMa(1240) == "+1,240 mA" && fmtMa(-312) == "-312 mA" && fmtPct1(3.24) == "3.2%")

    // ---------------------------------------------------------------- estimators already in CoreEstimate.kt
    run {
        val micro = CurrentCal(); repeat(20) { micro.observe(1_500_000, STATUS_CHARGING, PLUG_AC) }
        val milli = CurrentCal(); repeat(20) { milli.observe(1500, STATUS_CHARGING, PLUG_AC) }
        check("current unit detection", micro.isMicro(Calib()) && micro.toMa(1_500_000, Calib()) == 1500 && !milli.isMicro(Calib()) && milli.toMa(1500, Calib()) == 1500)
        val inv = CurrentCal(); repeat(20) { inv.observe(-1_200_000, STATUS_CHARGING, PLUG_AC) }
        check("inverted sign detection", inv.isInverted(Calib()) && inv.toMa(-1_200_000, Calib()) == 1200)
        check("user override wins", milli.isMicro(Calib(unitMode = 2)) && !inv.isInverted(Calib(signMode = 1)) && micro.toMa(1_500_000, Calib(twoCell = true)) == 3000)
        val rs = CurrentCal(); rs.restore(micro.state()); check("calibration state round trip", rs.state() == micro.state())
        // a phone that reports milli-amps and is only ever on battery used to be read as micro-amps (0 mA)
        val onBat = CurrentCal(); repeat(5) { onBat.observe(-387, STATUS_DISCHARGING, PLUG_NONE) }
        check("milli-amp phone on battery", !onBat.isMicro(Calib()) && onBat.toMa(-387, Calib()) == -387 && onBat.toMa(-540, Calib()) == -540)
        val onBatU = CurrentCal(); repeat(5) { onBatU.observe(-387_000, STATUS_DISCHARGING, PLUG_NONE) }
        check("micro-amp phone on battery", onBatU.isMicro(Calib()) && onBatU.toMa(-387_000, Calib()) == -387)
        val mixed = CurrentCal(); repeat(40) { mixed.observe(-300_000, STATUS_DISCHARGING, PLUG_NONE) }; mixed.observe(-1_200, STATUS_DISCHARGING, PLUG_NONE)
        check("one tiny idle reading does not flip a micro-amp phone", mixed.isMicro(Calib()))
    }
    run {
        check("normMv: milli-volts stay", normMv(3850) == 3850 && normMv(4380) == 4380 && normMv(8700) == 8700)
        check("normMv: micro-volts", normMv(3_850_000) == 3850 && normMv(4_123_456) == 4123)
        check("normMv: whole volts and nonsense", normMv(4) == 4000 && normMv(0) == 0 && normMv(-5) == 0 && normMv(38) == 0 && normMv(500) == 0)
        val micro = Sample(0, 40, -540, normMv(3_850_000), 328, PLUG_NONE, 0, true, 0, 0, STATUS_DISCHARGING)
        check("power is right with micro-volt phones", Math.abs(micro.watts - 2.079) < 0.01)
        check("normUah: micro-amp-hours stay", normUah(1_600_000, 40, 4000) == 1_600_000L && normUah(2_900_000, 80, 3600) == 2_900_000L)
        check("normUah: milli-amp-hours", normUah(1600, 40, 4000) == 1_600_000L)
        check("normUah: too big by 1000", normUah(1_600_000_000, 40, 4000) == 1_600_000L)
        check("normUah: unknown design capacity or low level leaves it alone", normUah(1600, 40, 0) == 1600L && normUah(100, 5, 4000) == 100L && normUah(0, 50, 4000) == 0L)
        // what an earlier build saved
        val old = Codec.sample("1000,40,-540,3850000,328,0,1600000,1,5000,6000,3")
        check("stored micro-volt readings are repaired on load", old != null && old.mV == 3850 && Math.abs(old.watts - 2.079) < 0.01)
        val clamped = Codec.sample("1000,40,-30000,3765060,329,0,1600000,1,5000,6000,3")
        check("a clamped current from the wrong unit is dropped on load", clamped != null && clamped.mA == 0 && clamped.mV == 3765 && clamped.watts == 0.0)
        val ses = Codec.session("2,0,3600000,80,60,800,540,2097.300,330,320,0,1000,2000,3000,0,0,0")
        check("stored watt averages that are 1000 times too big are repaired", ses != null && Math.abs(ses.avgW - 2.0973) < 0.001)
        val ok = Codec.session("1,0,3600000,20,60,1600,1500,9.800,330,320,2,1000,2000,3000,70,4000,0")
        check("a normal watt average is untouched", ok != null && ok.avgW == 9.8)
    }
    run {
        check("speed labels", speedLabel(1.0, PLUG_USB) == "Slow charging" && speedLabel(10.0, PLUG_AC) == "Fast charging" && speedLabel(25.0, PLUG_AC) == "Super fast charging" && speedLabel(0.0, PLUG_NONE) == "Not charging")
        val fast = ChargeScore.compute(20.0, 20.0, 350, 2000.0, 100.0); val hot = ChargeScore.compute(20.0, 20.0, 460, 2000.0, 100.0); val slow = ChargeScore.compute(3.0, 20.0, 350, 600.0, 50.0)
        check("score: cool and fast beats hot beats slow", fast > hot && fast > slow && fast >= 90, "$fast $hot $slow")
    }
    run {
        val s = (0..100).map { sm(T0 + it * MIN, 80, -300, screen = it < 50, uah = 4_000_000L - it * 10_000L, up = T0 + it * MIN, real = T0 + it * MIN) }
        val sp = UsageMath.split(s, T0, T0 + 200 * MIN)
        check("split: on and off minutes", abs(sp.onMs / MIN - 50) <= 1 && abs(sp.offMs / MIN - 50) <= 1, "${sp.onMs / MIN}/${sp.offMs / MIN}")
        near("split: mAh shared by screen state", sp.onMah + sp.offMah, 1000.0, 5.0)
        val loads = (0..60).map { sm(T0 + it * MIN, 80, if (it % 2 == 0) -800 else -150, screen = it % 2 == 0) }
        check("screen load is learned from on/off currents", UsageMath.screenLoadMa(loads) in 640..660 && UsageMath.screenLoadMa(loads.take(5)) == 350)
    }
    run {
        val sessions = (0 until 6).map { i -> Session(KIND_CHARGE, T0 + i * 86_400_000L, T0 + i * 86_400_000L + 3_600_000, 20, 80, 2400, 2000, 8.0, 350, 330, PLUG_AC, 0, 0, 0, 70, 4200) }
        val h = HealthEst.estimate(sessions, 5000, T0 + 6 * 86_400_000L)
        check("health from sessions", h.capMah == 4200 && h.percent == 84 && h.confidence == Confidence.High && h.sessions == 6, "$h")
        check("health without sessions", HealthEst.estimate(emptyList(), 5000, T0).confidence == Confidence.None)
        near("cycles", HealthEst.cycles(sessions, 5000), 2.88, 0.01)
        near("wear per cycle", HealthEst.wearPerCycle(5000, 4200, 100), 8.0, 0.001)
    }
    run {
        val s = ArrayList<Sample>(); var t = T0
        for (l in 30..90) { repeat(3) { s.add(sm(t, l, 2000, PLUG_AC, STATUS_CHARGING)); t += MIN } }     // 3 minutes per percent, 3 readings each
        val c = CurveLearn.learn(s)
        check("curve learns 3 minutes per percent", abs(c.minPerPct[50] - 3.0) < 0.2 && c.seen[50] >= 1, "${c.minPerPct[50]} seen ${c.seen[50]}")
        val none = Ttfmath.timeToFull(50, 5000, 2000, null, 350)
        check("time to full from the taper model", none != null && none.offMin in 100..220 && none.onMin != null && none.onMin!! >= none.offMin, "$none")
        val tapered = Ttfmath.timeToFull(90, 5000, 800, null, 350)
        check("above 80% is slower per percent", tapered != null && tapered.offMin > 10 * 5000 / 100 * 60 / 800 / 2, "$tapered")
        check("no estimate when full or idle", Ttfmath.timeToFull(100, 5000, 2000, null, 350) == null && Ttfmath.timeToFull(50, 5000, 10, null, 350) == null)
    }
    run {
        val now = T0 + 600 * MIN
        val s = (0..600).map { sm(T0 + it * MIN, 100 - it / 12, -300, screen = it % 4 == 0) }
        val d = DrainEst.estimate(s, now, 50)
        check("drain estimate is about 5 %/h", d != null && abs(d.pctPerH - 5.0) < 0.8 && d.minLeft != null && abs(d.minLeft!! - 600) < 150, "$d")
        check("no drain estimate with no data", DrainEst.estimate(emptyList(), now, 50) == null)
        val night = (0..480).map { sm(T0 + it * MIN, 90 - it / 60, -50, up = T0 + it * 6_000L, real = T0 + it * MIN) }
        val o = DrainEst.overnight(night, T0 + 480 * MIN)
        check("overnight window found", o != null && o.hours in 7.9..8.1 && o.startLevel - o.endLevel == 8 && o.deepShare > 0.8, "$o")
        near("overnight pct per hour", o?.pctPerH ?: 0.0, 1.0, 0.05)
    }
    run {
        val apps = listOf(AppUse("a", "Maps", 30 * MIN), AppUse("b", "Chat", 60 * MIN), AppUse("c", "Mail", 10 * MIN))
        val r = AppMath.allocate(apps, 600.0, 200.0, 2)
        check("app allocation ranks by use and adds system", r.first().label == "Chat" && r.any { it.pkg == "system" } && r.any { it.pkg == "other" }, "$r")
        check("app shares add up to the measured on-screen mAh", abs(r.filter { it.pkg != "system" }.sumOf { it.mAh } - 600) <= 2)
    }

    run {
        // hourly bins: 10 readings an hour, 5 points lost in the first hour, plugged in during the second
        val off = 0L; val h = 3_600_000L; val base = (T0 / h) * h
        val l = ArrayList<Sample>()
        for (i in 0..11) l.add(sm(base + i * 5 * MIN, 80 - (i * 5) / 12, screen = i < 6))
        for (i in 12..23) l.add(sm(base + i * 5 * MIN, 75 + i - 12, mA = 2000, plug = PLUG_AC, status = STATUS_CHARGING))
        val b = HourMath.bins(l, base, base + 2 * h - 1, offsetMs = off)
        check("hour bins: two bins aligned to the hour", b.size == 2 && b[0].start == base && b[1].start == base + h, "$b")
        check("hour bins: unplugged drop counted, charging not", b[0].usedPct in 4.0..5.0 && b[1].usedPct == 0.0, "$b")
        check("hour bins: screen time stops at the bin edge", b[0].onMs in 25 * MIN..31 * MIN && b[1].onMs == 0L, "$b")
        check("hour bins: empty and reversed windows", HourMath.bins(l, base, base).isEmpty() && HourMath.bins(emptyList(), base, base + h, offsetMs = 0).size == 1)
        check("health words", healthWord(0) == "Unknown" && healthWord(95) == "Excellent" && healthWord(85) == "Good" && healthWord(72) == "Fair" && healthWord(50) == "Worn")
    }

    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
