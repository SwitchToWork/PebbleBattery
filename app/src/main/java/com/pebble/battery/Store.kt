package com.pebble.battery

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/** Files on disk. Samples and sessions are one text line per record (see Codec); every rewrite goes through a temp file so a crash cannot leave half a file. */
object Store {
    private fun f(c: Context, name: String) = File(c.applicationContext.filesDir, name)

    fun state(c: Context): SharedPreferences = c.applicationContext.getSharedPreferences("state", Context.MODE_PRIVATE)

    fun loadSamples(c: Context): ArrayList<Sample> {
        val out = ArrayList<Sample>()
        try { f(c, "samples.csv").takeIf { it.exists() }?.forEachLine { l -> Codec.sample(l)?.let { out.add(it) } } } catch (e: Exception) { }
        out.sortBy { it.t }
        return out
    }

    /** The points behind the Electric current chart (time in ms, mA), written as they are finished so the chart survives a restart. */
    fun loadCurrent(c: Context): List<Pair<Long, Float>> {
        val out = ArrayList<Pair<Long, Float>>()
        try { f(c, "current.csv").takeIf { it.exists() }?.forEachLine { l -> CurrentLog.decode(l)?.let { out.add(it) } } } catch (e: Exception) { }
        return out
    }

    fun appendCurrent(c: Context, lines: List<String>) {
        if (lines.isEmpty()) return
        try { f(c, "current.csv").appendText(lines.joinToString("\n", postfix = "\n")) } catch (e: Exception) { }
    }

    fun rewriteCurrent(c: Context, list: List<Pair<Long, Float>>) = rewrite(f(c, "current.csv")) { w -> list.forEach { w.append(CurrentLog.encode(it)).append('\n') } }

    fun appendSample(c: Context, s: Sample) { try { f(c, "samples.csv").appendText(Codec.sampleLine(s) + "\n") } catch (e: Exception) { } }

    fun rewriteSamples(c: Context, list: List<Sample>) = rewrite(f(c, "samples.csv")) { w -> list.forEach { w.append(Codec.sampleLine(it)).append('\n') } }

    fun loadSessions(c: Context): ArrayList<Session> {
        val out = ArrayList<Session>()
        try { f(c, "sessions.csv").takeIf { it.exists() }?.forEachLine { l -> Codec.session(l)?.let { out.add(it) } } } catch (e: Exception) { }
        out.sortBy { it.start }
        return out
    }

    fun appendSession(c: Context, s: Session) { try { f(c, "sessions.csv").appendText(Codec.sessionLine(s) + "\n") } catch (e: Exception) { } }

    fun rewriteSessions(c: Context, list: List<Session>) = rewrite(f(c, "sessions.csv")) { w -> list.forEach { w.append(Codec.sessionLine(it)).append('\n') } }

    fun loadLog(c: Context): List<AlarmLogEntry> = try {
        f(c, "alarmlog.txt").takeIf { it.exists() }?.readLines()?.mapNotNull { l ->
            val p = l.split('\t'); if (p.size < 3) null else AlarmLogEntry(p[0].toLongOrNull() ?: return@mapNotNull null, p[1], p[2])
        }.orEmpty()
    } catch (e: Exception) { emptyList() }

    fun saveLog(c: Context, list: List<AlarmLogEntry>) = rewrite(f(c, "alarmlog.txt")) { w -> list.forEach { w.append("${it.t}\t${it.title.replace('\t', ' ')}\t${it.body.replace('\t', ' ').replace('\n', ' ')}\n") } }

    fun clearAll(c: Context) {
        listOf("samples.csv", "sessions.csv", "alarmlog.txt", "current.csv").forEach { try { f(c, it).delete() } catch (e: Exception) { } }
        state(c).edit().clear().apply()
    }

    private fun rewrite(target: File, body: (StringBuilder) -> Unit) {
        try {
            val sb = StringBuilder(); body(sb)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(sb.toString())
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        } catch (e: Exception) { }
    }
}
