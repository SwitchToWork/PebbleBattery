package com.pebble.battery

/**
 * The backup file's plain content, before encryption: the samples, the sessions and the settings as text.
 * Settings values carry a type letter ("i:60", "b:true", "s:Dark") so they go back into SharedPreferences as the same type.
 */
object BundleFormat {
    private const val HEAD = "PEBBLE-BUNDLE 1"

    class Decoded(val samples: List<Sample>, val sessions: List<Session>, val settings: Map<String, String>)

    fun encode(samples: List<Sample>, sessions: List<Session>, settings: Map<String, String>): ByteArray {
        val sb = StringBuilder(HEAD).append('\n').append("[samples]\n")
        for (s in samples) sb.append(Codec.sampleLine(s)).append('\n')
        sb.append("[sessions]\n")
        for (s in sessions) sb.append(Codec.sessionLine(s)).append('\n')
        sb.append("[settings]\n")
        for ((k, v) in settings) sb.append(k.replace('=', '_').replace('\n', ' ')).append('=').append(v.replace('\n', ' ')).append('\n')
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(b: ByteArray): Decoded? {
        val lines = try { String(b, Charsets.UTF_8).lines() } catch (e: Exception) { return null }
        if (lines.firstOrNull()?.trim() != HEAD) return null
        val samples = ArrayList<Sample>(); val sessions = ArrayList<Session>(); val settings = LinkedHashMap<String, String>()
        var sec = ""
        for (raw in lines.drop(1)) {
            val l = raw.trimEnd()
            if (l.isEmpty()) continue
            if (l.startsWith("[") && l.endsWith("]")) { sec = l; continue }
            when (sec) {
                "[samples]" -> Codec.sample(l)?.let { samples.add(it) }
                "[sessions]" -> Codec.session(l)?.let { sessions.add(it) }
                "[settings]" -> { val i = l.indexOf('='); if (i > 0) settings[l.substring(0, i)] = l.substring(i + 1) }
            }
        }
        if (sec.isEmpty()) return null
        return Decoded(samples.sortedBy { it.t }, sessions.sortedBy { it.start }, settings)
    }

    /** SharedPreferences value to a typed string and back. [Any] is what SharedPreferences.getAll() returns. */
    fun typed(v: Any?): String? = when (v) {
        is Int -> "i:$v"; is Long -> "l:$v"; is Boolean -> "b:$v"; is Float -> "f:$v"; is String -> "s:$v"; else -> null
    }

    fun untyped(s: String): Any? {
        if (s.length < 2 || s[1] != ':') return null
        val body = s.substring(2)
        return try { when (s[0]) { 'i' -> body.toInt(); 'l' -> body.toLong(); 'b' -> body.toBooleanStrict(); 'f' -> body.toFloat(); 's' -> body; else -> null } } catch (e: Exception) { null }
    }
}
