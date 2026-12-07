package com.pebble.battery

/**
 * Reads wakelock lines out of `dumpsys batterystats` text. The exact layout differs between Android versions, so this accepts the common shapes:
 *   "Wake lock u0a123 TAG: 1m 2s 3ms (4 times) max=... realtime"       (owner in the line, "All partial wake locks:" section)
 *   "Wake lock TAG: 10s 123ms (3 times) ..."                            (inside a per-uid block, owner from the block header "u0a123:")
 * When an "All partial wake locks:" section exists only that section is used, so the same lock is never counted twice.
 */
object WakeParse {
    private val uidRe = Regex("""^(u\d+[as]\d+\w*|\d+)$""")
    private val headerRe = Regex("""^\s*(?:Uid\s+)?(u\d+[as]\d+\w*|\d{3,6}):(?:\s.*)?$""")
    private val lineRe = Regex("""^\s*Wake lock\s+(.+?):\s+((?:\d+d\s*)?(?:\d+h\s*)?(?:\d+m\s*)?(?:\d+s\s*)?(?:\d+ms)?)\s*\((\d+)\s+times?\)""")
    private val partRe = Regex("""(\d+)(ms|d|h|m|s)""")

    fun durationMs(text: String): Long {
        var t = 0L
        for (m in partRe.findAll(text)) {
            val n = m.groupValues[1].toLong()
            t += when (m.groupValues[2]) { "d" -> n * 86_400_000; "h" -> n * 3_600_000; "m" -> n * 60_000; "s" -> n * 1000; else -> n }
        }
        return t
    }

    /** "u0a123" -> 10123, "u10a5" -> 1010005, "1000" -> 1000. Null when it is not a uid label. */
    fun uidOf(owner: String): Int? {
        Regex("""^u(\d+)a(\d+)""").find(owner)?.let { return it.groupValues[1].toInt() * 100_000 + 10_000 + it.groupValues[2].toInt() }
        Regex("""^u(\d+)s(\d+)""").find(owner)?.let { return it.groupValues[1].toInt() * 100_000 + 99_000 + it.groupValues[2].toInt() }
        return owner.toIntOrNull()
    }

    fun parse(dump: String, top: Int = 15): List<WakeLock> {
        val lines = dump.lines()
        val sec = lines.indexOfFirst { it.trim().startsWith("All partial wake locks") }
        val scan = if (sec >= 0) {
            val body = ArrayList<String>()
            for (i in sec + 1 until lines.size) { if (lines[i].isBlank() || !lines[i].trim().startsWith("Wake lock")) break; body.add(lines[i]) }
            body
        } else lines
        val acc = LinkedHashMap<String, WakeLock>()
        var uid = "?"
        for (ln in scan) {
            headerRe.matchEntire(ln)?.let { uid = it.groupValues[1]; return@let }
            val m = lineRe.find(ln) ?: continue
            val left = m.groupValues[1].trim()
            val ms = durationMs(m.groupValues[2]); if (ms <= 0) continue
            val cnt = m.groupValues[3].toInt()
            val sp = left.indexOf(' ')
            val first = if (sp > 0) left.substring(0, sp) else left
            val (owner, tag) = if (sp > 0 && uidRe.matches(first)) first to left.substring(sp + 1).trim() else uid to left
            val k = "$owner|$tag"
            val old = acc[k]
            acc[k] = if (old == null) WakeLock(owner, tag, ms, cnt) else WakeLock(owner, tag, old.ms + ms, old.count + cnt)
        }
        return acc.values.sortedByDescending { it.ms }.take(top)
    }
}
