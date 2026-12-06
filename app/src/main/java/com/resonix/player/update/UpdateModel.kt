package com.resonix.player.update

/** One file attached to a GitHub release. */
data class ReleaseAsset(val name: String, val url: String, val size: Long)

/** A published release, as far as the updater needs it. */
data class ReleaseInfo(
    /** The tag, e.g. "v0.2.0". */
    val tag: String,
    /** The tag without a leading "v": what is compared with the installed version name. */
    val versionName: String,
    val title: String,
    /** The release notes (GitHub markdown, shown as plain text). */
    val notes: String,
    /** The release's page, for "open in the browser". */
    val pageUrl: String,
    val assets: List<ReleaseAsset>,
)

/**
 * What the updater decides, with no Android in it: reading GitHub's release JSON, comparing versions, and choosing which
 * of a release's APKs is for this phone.
 */
object UpdateLogic {

    /** The release described by GitHub's `releases/latest` answer; null if it is not a usable release (a draft, no tag). */
    fun parseRelease(json: String): ReleaseInfo? {
        val root = MiniJson.parse(json) as? Map<*, *> ?: return null
        if (root["draft"] == true) return null
        val tag = (root["tag_name"] as? String)?.trim().orEmpty()
        if (tag.isEmpty()) return null
        val assets = ArrayList<ReleaseAsset>()
        for (item in (root["assets"] as? List<*>).orEmpty()) {
            val m = item as? Map<*, *> ?: continue
            val name = m["name"] as? String ?: continue
            val url = m["browser_download_url"] as? String ?: continue
            assets.add(ReleaseAsset(name, url, (m["size"] as? Number)?.toLong() ?: 0L))
        }
        return ReleaseInfo(
            tag = tag,
            versionName = tag.removePrefix("v").removePrefix("V"),
            title = (root["name"] as? String).orEmpty(),
            notes = (root["body"] as? String).orEmpty().replace("\r\n", "\n").trim(),
            pageUrl = (root["html_url"] as? String).orEmpty(),
            assets = assets,
        )
    }

    /** True when [candidate] is a later version than [current]. `1.10.0` is later than `1.9.0`; `1.0.0` is later than `1.0.0-beta1`. */
    fun isNewer(candidate: String, current: String): Boolean = compareVersions(candidate, current) > 0

    fun compareVersions(a: String, b: String): Int {
        val (na, pa) = splitVersion(a)
        val (nb, pb) = splitVersion(b)
        for (i in 0 until maxOf(na.size, nb.size)) {
            val x = na.getOrElse(i) { 0L }
            val y = nb.getOrElse(i) { 0L }
            if (x != y) return x.compareTo(y)
        }
        return when {
            pa.isEmpty() && pb.isEmpty() -> 0
            pa.isEmpty() -> 1        // a release is later than its own pre-releases
            pb.isEmpty() -> -1
            else -> naturalCompare(pa, pb)
        }
    }

    private fun splitVersion(v: String): Pair<List<Long>, String> {
        val core = v.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val numeric = core.substringBefore('-')
        val pre = if (core.contains('-')) core.substringAfter('-') else ""
        val numbers = numeric.split('.').map { part -> part.filter { it.isDigit() }.toLongOrNull() ?: 0L }
        return numbers to pre
    }

    /** "beta2" < "beta10": digit runs are compared as numbers, the rest as text. */
    private fun naturalCompare(a: String, b: String): Int {
        fun chunks(s: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < s.length) {
                val digit = s[i].isDigit()
                var j = i
                while (j < s.length && s[j].isDigit() == digit) j++
                out.add(s.substring(i, j))
                i = j
            }
            return out
        }
        val ca = chunks(a)
        val cb = chunks(b)
        for (i in 0 until minOf(ca.size, cb.size)) {
            val x = ca[i]
            val y = cb[i]
            val r = if (x[0].isDigit() && y[0].isDigit()) {
                (x.toLongOrNull() ?: 0L).compareTo(y.toLongOrNull() ?: 0L)
            } else {
                x.compareTo(y)
            }
            if (r != 0) return r
        }
        return ca.size.compareTo(cb.size)
    }

    /**
     * Which APK of a release is for this phone. A release made by Resonix's workflow has one per architecture
     * (`Resonix-0.2.0-arm64-v8a.apk`, `…-armeabi-v7a.apk`, `…-x86_64.apk`) and a universal one. The phone's own
     * architectures are tried in the order it prefers them; then the universal APK; then, for a release with a single
     * APK of any name, that one.
     */
    fun pickAsset(assets: List<ReleaseAsset>, supportedAbis: List<String>): ReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        for (abi in supportedAbis) {
            apks.firstOrNull { it.name.endsWith("-$abi.apk", ignoreCase = true) }?.let { return it }
        }
        apks.firstOrNull { it.name.endsWith("-universal.apk", ignoreCase = true) }?.let { return it }
        return if (apks.size == 1) apks[0] else null
    }

    /** The checksum file that goes with [apk] (`<name>.sha256`), if the release has one. */
    fun checksumFor(assets: List<ReleaseAsset>, apk: ReleaseAsset): ReleaseAsset? =
        assets.firstOrNull { it.name.equals(apk.name + ".sha256", ignoreCase = true) }

    /** The hash in a `sha256sum` line (`<64 hex digits>  <file name>`), lower case; null if the text is not one. */
    fun parseChecksum(text: String): String? {
        val first = text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase() ?: return null
        return if (first.length == 64 && first.all { it in '0'..'9' || it in 'a'..'f' }) first else null
    }
}

/** A small JSON reader: objects become maps, arrays lists, numbers [Double], and the rest are String, Boolean and null. */
internal object MiniJson {

    fun parse(text: String): Any? = try {
        val p = Parser(text)
        p.skipSpace()
        val value = p.value()
        p.skipSpace()
        if (p.atEnd()) value else null
    } catch (e: IllegalStateException) {
        null
    }

    private class Parser(val s: String) {
        var i = 0

        fun atEnd() = i >= s.length

        fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            skipSpace()
            if (atEnd()) error("end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("unexpected $c")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) error("literal")
            i += word.length
            return v
        }

        private fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: error("number")
        }

        private fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) error("string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) error("escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) error("unicode")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: error("unicode"))
                                i += 4
                            }
                            else -> error("escape $e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            i++ // [
            val out = ArrayList<Any?>()
            skipSpace()
            if (!atEnd() && s[i] == ']') { i++; return out }
            while (true) {
                out.add(value())
                skipSpace()
                if (atEnd()) error("array")
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> error("array")
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            i++ // {
            val out = LinkedHashMap<String, Any?>()
            skipSpace()
            if (!atEnd() && s[i] == '}') { i++; return out }
            while (true) {
                skipSpace()
                if (atEnd() || s[i] != '"') error("key")
                val key = str()
                skipSpace()
                if (atEnd() || s[i++] != ':') error("colon")
                out[key] = value()
                skipSpace()
                if (atEnd()) error("object")
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> error("object")
                }
            }
        }
    }
}
