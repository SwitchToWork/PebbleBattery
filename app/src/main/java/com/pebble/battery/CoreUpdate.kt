package com.pebble.battery

/**
 * Version numbers and GitHub release parsing for the in-app updater. Pure Kotlin, tested on a plain JVM.
 * Release tags look like "v1.2.3" or "1.2.3-beta.1". A release with a pre-release part is older than the same number without one.
 */
class Version private constructor(private val nums: List<Int>, private val pre: List<String>) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (i in 0 until maxOf(nums.size, other.nums.size)) {
            val c = (nums.getOrElse(i) { 0 }).compareTo(other.nums.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        if (pre.isEmpty() && other.pre.isEmpty()) return 0
        if (pre.isEmpty()) return 1
        if (other.pre.isEmpty()) return -1
        for (i in 0 until maxOf(pre.size, other.pre.size)) {
            if (i >= pre.size) return -1
            if (i >= other.pre.size) return 1
            val a = pre[i]; val b = other.pre[i]
            val an = a.toIntOrNull(); val bn = b.toIntOrNull()
            val c = when { an != null && bn != null -> an.compareTo(bn); an != null -> -1; bn != null -> 1; else -> a.compareTo(b) }
            if (c != 0) return c
        }
        return 0
    }
    override fun equals(other: Any?) = other is Version && compareTo(other) == 0
    override fun hashCode() = nums.dropLastWhile { it == 0 }.hashCode() * 31 + pre.hashCode()
    val isPre get() = pre.isNotEmpty()
    override fun toString() = nums.joinToString(".") + if (pre.isEmpty()) "" else "-" + pre.joinToString(".")

    companion object {
        fun parse(text: String): Version? {
            var t = text.trim().removePrefix("v").removePrefix("V")
            t = t.substringBefore('+')
            val core = t.substringBefore('-'); val pre = if (t.contains('-')) t.substringAfter('-') else ""
            if (core.isEmpty()) return null
            val nums = core.split('.').map { it.toIntOrNull() ?: return null }
            if (nums.any { it < 0 }) return null
            return Version(nums, if (pre.isEmpty()) emptyList() else pre.split('.'))
        }
    }
}

/** null when either side is not a version number. */
fun compareVersions(a: String, b: String): Int? {
    val x = Version.parse(a) ?: return null; val y = Version.parse(b) ?: return null
    return x.compareTo(y)
}

data class AssetInfo(val name: String, val url: String, val size: Long, val sha256: String?, val shaUrl: String? = null)

data class ReleaseInfo(
    val tag: String, val name: String, val notes: String, val page: String, val published: String, val pre: Boolean,
    val asset: AssetInfo?,
) { val title get() = name.ifBlank { tag } }

object UpdateMath {
    private val hex64 = Regex("""(?<![0-9a-fA-F])[0-9a-fA-F]{64}(?![0-9a-fA-F])""")

    fun parseSha(text: String?): String? = text?.let { hex64.find(it)?.value?.lowercase() }

    /** One release object from the GitHub API. Null for drafts and for anything that is not a release. */
    fun release(o: Map<String, Any?>): ReleaseInfo? {
        if (Json.bool(o, "draft")) return null
        val tag = Json.str(o, "tag_name")?.trim().orEmpty(); if (tag.isEmpty()) return null
        val assets = Json.arr(o["assets"])?.mapNotNull { a ->
            val m = Json.obj(a) ?: return@mapNotNull null
            val n = Json.str(m, "name") ?: return@mapNotNull null; val u = Json.str(m, "browser_download_url") ?: return@mapNotNull null
            AssetInfo(n, u, Json.long(m, "size"), parseSha(Json.str(m, "digest")?.removePrefix("sha256:")))
        }.orEmpty()
        return ReleaseInfo(tag, Json.str(o, "name").orEmpty(), Json.str(o, "body").orEmpty(), Json.str(o, "html_url").orEmpty(), Json.str(o, "published_at").orEmpty(),
            Json.bool(o, "prerelease"), pickAsset(assets, emptyList()))
    }

    /** The response of /releases: an array of releases. Anything unreadable gives an empty list. */
    fun releases(json: String, abis: List<String> = emptyList()): List<ReleaseInfo> {
        val arr = Json.arr(Json.tryParse(json)) ?: return emptyList()
        return arr.mapNotNull { x ->
            val m = Json.obj(x) ?: return@mapNotNull null
            val r = release(m) ?: return@mapNotNull null
            val assets = Json.arr(m["assets"])?.mapNotNull { a -> Json.obj(a)?.let { b -> Json.str(b, "name")?.let { n -> Json.str(b, "browser_download_url")?.let { u -> AssetInfo(n, u, Json.long(b, "size"), parseSha(Json.str(b, "digest")?.removePrefix("sha256:"))) } } } }.orEmpty()
            r.copy(asset = pickAsset(assets, abis))
        }
    }

    /**
     * The APK to download. With several (one per CPU type) prefer the one named for this phone's CPU, then a "universal" one, then the first.
     * A "<apk name>.sha256" file next to the APK supplies a checksum when GitHub did not give one.
     */
    fun pickAsset(assets: List<AssetInfo>, abis: List<String>): AssetInfo? {
        val apks = assets.filter { it.name.endsWith(".apk", true) }
        if (apks.isEmpty()) return null
        val withoutDebug = apks.filter { !it.name.contains("debug", true) }.ifEmpty { apks }
        val pick = abis.firstNotNullOfOrNull { abi -> withoutDebug.firstOrNull { it.name.contains(abi, true) } }
            ?: withoutDebug.firstOrNull { it.name.contains("universal", true) } ?: withoutDebug.first()
        val sha = assets.firstOrNull { it.name.equals(pick.name + ".sha256", true) }
        return pick.copy(shaUrl = sha?.url)
    }

    /** The highest version among published releases (drafts are already gone). Pre-releases only when asked for. */
    fun newest(list: List<ReleaseInfo>, includePre: Boolean): ReleaseInfo? =
        list.filter { (includePre || !it.pre) && Version.parse(it.tag)?.let { v -> includePre || !v.isPre } == true }
            .maxWithOrNull(compareBy<ReleaseInfo> { Version.parse(it.tag)!! })

    fun isNewer(tag: String, installed: String): Boolean = (compareVersions(tag, installed) ?: 0) > 0

    /** Release notes are Markdown; show them as plain text. */
    fun plainNotes(md: String, maxChars: Int = 1200): String {
        var t = md.replace("\r\n", "\n").replace("\r", "\n")
        t = t.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        t = t.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), "")
        t = t.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        t = t.replace(Regex("<[^>\\n]+>"), "")
        val lines = t.lines().map { l0 ->
            var l = l0.trimEnd()
            if (l.trimStart().startsWith("```")) return@map ""
            l = l.replace(Regex("^\\s{0,3}#{1,6}\\s*"), "")
            l = l.replace(Regex("^(\\s*)[-*+]\\s+"), "$1• ")
            l = l.replace("**", "").replace("__", "").replace("`", "")
            l.replace(Regex("(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])"), "$1")
        }
        val out = ArrayList<String>(); var blank = 0
        for (l in lines) { if (l.isBlank()) { blank++; if (blank <= 1 && out.isNotEmpty()) out.add("") } else { blank = 0; out.add(l) } }
        var s = out.joinToString("\n").trim()
        if (s.length > maxChars) { val cut = s.lastIndexOf('\n', maxChars).let { if (it < maxChars / 2) maxChars else it }; s = s.substring(0, cut).trimEnd() + "\n…" }
        return s
    }

    /** "2026-12-05T10:20:30Z" to "5 Dec 2026". Empty when it does not parse. */
    fun niceDate(iso: String): String {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(iso) ?: return ""
        val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val mo = m.groupValues[2].toInt(); if (mo !in 1..12) return ""
        return "${m.groupValues[3].toInt()} ${months[mo - 1]} ${m.groupValues[1]}"
    }
}
