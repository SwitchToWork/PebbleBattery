package com.pebble.battery

private var fails = 0
private var count = 0
private fun check(name: String, ok: Boolean, detail: String = "") { count++; if (!ok) { fails++; println("FAIL  $name  $detail") } else println("PASS  $name") }

private val RELEASES = """
[
  {"url":"https://api.github.com/repos/SwitchToWork/PebbleBattery/releases/3","tag_name":"v1.3.0-beta.1","name":"1.3 beta","draft":false,"prerelease":true,"published_at":"2026-12-04T09:00:00Z","html_url":"https://github.com/SwitchToWork/PebbleBattery/releases/tag/v1.3.0-beta.1","body":"beta","assets":[{"name":"PebbleBattery-1.3.0-beta.1.apk","size":12000000,"browser_download_url":"https://github.com/SwitchToWork/PebbleBattery/releases/download/v1.3.0-beta.1/PebbleBattery-1.3.0-beta.1.apk"}]},
  {"tag_name":"v1.2.0","name":"Faster charts","draft":false,"prerelease":false,"published_at":"2026-12-01T10:20:30Z","html_url":"https://github.com/SwitchToWork/PebbleBattery/releases/tag/v1.2.0",
   "body":"## What's new\r\n- **Faster** charts\r\n- Fixes the `Health` ring, see [the issue](https://x.y/1)\r\n\r\n\r\n\r\n![shot](https://x.y/a.png)\r\nFull Changelog: https://github.com/a/b/compare/v1.1.0...v1.2.0",
   "assets":[
     {"name":"PebbleBattery-1.2.0-arm64-v8a.apk","size":9000000,"browser_download_url":"https://github.com/x/arm64.apk","digest":"sha256:${"ab".repeat(32)}"},
     {"name":"PebbleBattery-1.2.0-universal.apk","size":15000000,"browser_download_url":"https://github.com/x/universal.apk"},
     {"name":"PebbleBattery-1.2.0-universal.apk.sha256","size":90,"browser_download_url":"https://github.com/x/universal.apk.sha256"}]},
  {"tag_name":"v1.9.9","name":"draft","draft":true,"prerelease":false,"assets":[]},
  {"tag_name":"v1.1.0","name":"","draft":false,"prerelease":false,"assets":[]},
  {"tag_name":"nightly","draft":false,"prerelease":false,"assets":[]}
]
""".trimIndent()

fun main() {
    // json
    check("json: nested values", Json.parse("""{"a":[1,2.5,{"b":null}],"c":"x\nyé\"","d":true,"e":-3e2}""").let { v -> val o = Json.obj(v)!!; (o["a"] as List<*>)[1] == 2.5 && o["c"] == "x\nyé\"" && o["d"] == true && o["e"] == -300.0 && Json.obj((o["a"] as List<*>)[2])!!["b"] == null })
    check("json: empty containers", Json.parse("[]") == emptyList<Any?>() && Json.parse("{ }") == emptyMap<String, Any?>())
    check("json: errors give null from tryParse", listOf("", "{", "[1,", "{\"a\"}", "tru", "[1] x", "\"abc", "{\"a\":1,}").all { Json.tryParse(it) == null })
    check("json: depth limit", Json.tryParse("[".repeat(100) + "]".repeat(100)) == null)
    // versions
    fun cmp(a: String, b: String) = compareVersions(a, b)
    check("version: v prefix and padding", cmp("v1.2", "1.2.0") == 0 && cmp("v1.10.0", "1.9.9")!! > 0 && cmp("1.0.0", "1.0.1")!! < 0)
    check("version: pre-release is older than release", cmp("1.0.0-beta.1", "1.0.0")!! < 0 && cmp("1.0.0", "1.0.0-rc.1")!! > 0)
    check("version: pre-release ordering", cmp("1.0.0-beta.2", "1.0.0-beta.11")!! < 0 && cmp("1.0.0-alpha", "1.0.0-beta")!! < 0 && cmp("1.0.0-1", "1.0.0-alpha")!! < 0)
    check("version: build metadata ignored", cmp("1.0.0+5", "1.0.0") == 0)
    check("version: junk is null", cmp("nightly", "1.0.0") == null && cmp("", "1") == null && cmp("1.x", "1.0") == null && cmp("1..2", "1") == null)
    check("isNewer", UpdateMath.isNewer("v1.2.0", "1.0.0") && !UpdateMath.isNewer("v1.0.0", "1.0.0") && !UpdateMath.isNewer("v0.9", "1.0.0") && !UpdateMath.isNewer("nightly", "1.0.0") && UpdateMath.isNewer("1.0.1", "1.0.0-beta"))
    // releases
    val abis = listOf("arm64-v8a", "armeabi-v7a")
    val list = UpdateMath.releases(RELEASES, abis)
    check("drafts are dropped", list.size == 4 && list.none { it.tag == "v1.9.9" }, list.map { it.tag }.toString())
    val stable = UpdateMath.newest(list, false); val withPre = UpdateMath.newest(list, true)
    check("newest stable ignores pre-releases and non-version tags", stable?.tag == "v1.2.0", "${stable?.tag}")
    check("newest with pre-releases", withPre?.tag == "v1.3.0-beta.1", "${withPre?.tag}")
    check("asset: prefers this phone's CPU", stable?.asset?.name == "PebbleBattery-1.2.0-arm64-v8a.apk" && stable.asset.sha256 == "ab".repeat(32) && stable.asset.size == 9_000_000L, "${stable?.asset}")
    val uni = UpdateMath.releases(RELEASES, listOf("x86_64")).first { it.tag == "v1.2.0" }
    check("asset: falls back to universal and finds its .sha256 file", uni.asset?.name?.endsWith("universal.apk") == true && uni.asset.shaUrl == "https://github.com/x/universal.apk.sha256" && uni.asset.sha256 == null, "${uni.asset}")
    check("release without an apk has no asset", list.first { it.tag == "v1.1.0" }.asset == null)
    check("pickAsset skips debug builds when it can", UpdateMath.pickAsset(listOf(AssetInfo("app-debug.apk", "u1", 1, null), AssetInfo("app-release.apk", "u2", 1, null)), emptyList())?.url == "u2" && UpdateMath.pickAsset(listOf(AssetInfo("app-debug.apk", "u1", 1, null)), emptyList())?.url == "u1" && UpdateMath.pickAsset(listOf(AssetInfo("notes.txt", "u", 1, null)), emptyList()) == null)
    check("bad json gives an empty list", UpdateMath.releases("not json").isEmpty() && UpdateMath.releases("{\"message\":\"Not Found\"}").isEmpty() && UpdateMath.releases("[]").isEmpty())
    check("sha parsing", UpdateMath.parseSha("${"AB".repeat(32)}  PebbleBattery.apk\n") == "ab".repeat(32) && UpdateMath.parseSha("abc") == null && UpdateMath.parseSha(null) == null && UpdateMath.parseSha("a".repeat(65)) == null)
    // notes
    val notes = UpdateMath.plainNotes(stable!!.notes)
    check("notes: markdown becomes plain text", notes.startsWith("What's new\n• Faster charts\n• Fixes the Health ring, see the issue") && !notes.contains("**") && !notes.contains("![") && !notes.contains("](") && !notes.contains("\n\n\n"), notes)
    check("notes: long text is cut at a line", UpdateMath.plainNotes((1..300).joinToString("\n") { "line $it" }, 100).let { it.length <= 102 && it.endsWith("…") && it.lines().dropLast(1).last().startsWith("line") })
    check("notes: empty", UpdateMath.plainNotes("") == "")
    check("dates", UpdateMath.niceDate("2026-12-05T10:20:30Z") == "5 Dec 2026" && UpdateMath.niceDate("") == "" && UpdateMath.niceDate("2026-13-01") == "")
    println("\n$count checks, $fails failed")
    if (fails > 0) System.exit(1)
}
