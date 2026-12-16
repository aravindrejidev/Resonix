package com.resonix.player.lyrics

import kotlin.math.roundToLong

/** One word of a word-synced line: it is sung from [startMs] to [endMs]. [text] keeps the space that follows it. */
data class LyricWord(val startMs: Long, val endMs: Long, val text: String)

/**
 * One line of lyrics, sung from [startMs] to [endMs].
 *
 * [words] is empty for a line that is only synced as a whole; otherwise it holds the line word by word
 * (karaoke style). [secondary] holds further lines given for the same moment — a translation or a
 * transliteration — and [voice] is 0 for the main singer, 1 for the second one of a duet (TTML only).
 */
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val secondary: List<String> = emptyList(),
    val voice: Int = 0,
)

enum class LyricsFormat(val label: String) {
    LRC("LRC"),
    ELRC("ELRC"),
    TTML("TTML"),
    PLAIN("Plain text"),
}

/** The lyrics of one song, as read from a file next to it or from its tags. */
class Lyrics(
    val lines: List<LyricLine>,
    val format: LyricsFormat,
    /** Where they came from, for the screen to say: "Song.lrc", "tag LYRICS", … */
    val source: String,
) {
    /** True when the lines know when they are sung (everything but plain text). */
    val synced: Boolean get() = format != LyricsFormat.PLAIN

    /** True when at least one line is timed word by word. */
    val wordSynced: Boolean = lines.any { it.words.isNotEmpty() }

    /** The line being sung at [positionMs]: the last one that has started; -1 before the first one (or if not synced). */
    fun lineIndexAt(positionMs: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** A rank for choosing between candidates: word sync beats line sync beats plain text. */
    val quality: Int get() = when {
        !synced -> 1
        wordSynced -> 3
        else -> 2
    }
}

/**
 * Reads lyrics text in the formats people keep next to their music:
 *
 *  - **LRC**: `[mm:ss.xx]line`, several time tags in front of one line for a line that comes back, header tags
 *    (`[ar:]`, `[ti:]` … and `[offset:±ms]`, which is honoured), the same moment given twice (original and
 *    translation) becomes one line with a [LyricLine.secondary].
 *  - **ELRC** (enhanced LRC): the same with word times inside the line, written `<mm:ss.xx>` — or `[mm:ss.xx]` in
 *    the middle of a line, which some tools use — so a line can be followed word by word.
 *  - **TTML**: `<p begin end>` per line and `<span begin end>` per word (Apple Music's lyrics are this), two
 *    singers (`agent`) and background vocals included.
 *  - plain text, when nothing has times.
 *
 * Everything is forgiving: a line it cannot make sense of is skipped, never the whole file.
 */
object LyricsParser {

    /**
     * Reads [raw]. [source] is only what the result will say it came from; [nameHint] (a file name, if there is one)
     * helps to tell TTML from something else. Returns null when there is nothing in it that can be shown.
     */
    fun parse(raw: String, source: String, nameHint: String = ""): Lyrics? {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        if (text.isBlank()) return null
        val head = text.trimStart()
        val hint = nameHint.lowercase()

        val looksXml = head.startsWith("<") &&
            (head.contains("<tt", ignoreCase = true) || hint.endsWith(".ttml") || hint.endsWith(".dfxp") || hint.endsWith(".xml"))
        if (looksXml) return parseTtml(text, source)

        if (TIME_TAG_ANYWHERE.containsMatchIn(text)) {
            parseLrc(text, source)?.let { return it }
        }
        return parsePlain(text, source)
    }

    // ───────────────────────────── LRC / ELRC ─────────────────────────────

    private val TIME_TAG_ANYWHERE = Regex("""\[\d{1,3}:\d{1,2}(?:[.:,]\d{1,3})?]""")

    /** A word tag inside a line: `<mm:ss.xx>` or `[mm:ss.xx]`. */
    private val WORD_TAG = Regex("""<(\d{1,3}:\d{1,2}(?::\d{1,2})?(?:[.,]\d{1,3})?)>|\[(\d{1,3}:\d{1,2}(?::\d{1,2})?(?:[.,]\d{1,3})?)]""")

    private class Entry(
        val startMs: Long,
        val text: String,
        val words: List<LyricWord>,
        val endHintMs: Long,
        /** The N of a `vN:` label in front of the line, if it had one. */
        val voiceNumber: Int?,
    )

    /** A singer's label in front of a line, as some LRC files write it: `v1:`, `V2:` (also with a full-width colon). */
    private val VOICE_LABEL = Regex("""^\s*[vV](\d{1,4})\s*[:：]\s*""")

    /** Takes the first [count] characters off the front of [words] (a word that is used up goes). */
    private fun dropLeadingChars(words: MutableList<LyricWord>, count: Int) {
        var left = count
        while (left > 0 && words.isNotEmpty()) {
            val w = words[0]
            if (w.text.length <= left) {
                left -= w.text.length
                words.removeAt(0)
            } else {
                words[0] = w.copy(text = w.text.substring(left))
                left = 0
            }
        }
    }

    /**
     * Which side each line is on. `v1:` is the first singer (left), `v2:` the second (right), `v3:` the first again, and
     * so on. A line with no label is the first singer's. If the labels name only one singer there is no duet to show,
     * so everything stays on the left.
     */
    private fun resolveVoices(numbers: List<Int?>): List<Int> {
        fun side(n: Int) = if (n % 2 == 1) 0 else 1
        val sides = numbers.filterNotNull().map { side(it) }.toSet()
        if (sides.size < 2) return numbers.map { 0 }
        return numbers.map { if (it == null) 0 else side(it) }
    }

    private fun parseLrc(text: String, source: String): Lyrics? {
        var offsetMs = 0L
        val entries = ArrayList<Entry>()

        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            // Leading tags: time tags give the line's start(s); the others are header tags.
            val starts = ArrayList<Long>()
            var pos = 0
            while (pos < line.length && line[pos] == '[') {
                val close = line.indexOf(']', pos)
                if (close < 0) break
                val tag = line.substring(pos + 1, close)
                val time = parseLrcTime(tag)
                if (time != null) {
                    starts.add(time)
                    pos = close + 1
                } else if (starts.isEmpty() && tag.contains(':')) {
                    val key = tag.substringBefore(':').trim().lowercase()
                    if (key == "offset") offsetMs = tag.substringAfter(':').trim().toLongOrNull() ?: offsetMs
                    pos = close + 1
                } else {
                    break
                }
            }
            if (starts.isEmpty()) continue
            val rest = line.substring(pos)

            // Word tags inside the line, if any.
            val matches = WORD_TAG.findAll(rest).toList()
            val first = starts[0]
            val words = ArrayList<LyricWord>()
            var plain = rest.trim()
            var endHint = -1L
            if (matches.isNotEmpty()) {
                class Seg(val start: Long, val text: String)
                val segs = ArrayList<Seg>()
                var cursor = 0
                var curStart = first
                for (m in matches) {
                    val between = rest.substring(cursor, m.range.first)
                    if (between.isNotEmpty()) segs.add(Seg(curStart, between))
                    curStart = parseLrcTime(m.groupValues[1].ifEmpty { m.groupValues[2] }) ?: curStart
                    cursor = m.range.last + 1
                }
                val tail = rest.substring(cursor)
                if (tail.isNotEmpty()) segs.add(Seg(curStart, tail)) else endHint = curStart

                // Blank pieces are only spacing: they stay with the word before them.
                val timed = ArrayList<Pair<Long, StringBuilder>>()
                for (seg in segs) {
                    if (seg.text.isBlank() && timed.isNotEmpty()) {
                        timed.last().second.append(seg.text)
                    } else {
                        timed.add(seg.start to StringBuilder(seg.text))
                    }
                }
                for ((i, w) in timed.withIndex()) {
                    val end = if (i + 1 < timed.size) timed[i + 1].first else if (endHint >= 0) endHint else w.first
                    words.add(LyricWord(w.first, maxOf(end, w.first), w.second.toString()))
                }
                plain = words.joinToString("") { it.text }.trim()
            }

            // A "v1:" / "v2:" label in front of the line says who sings it: it is not part of the words.
            var voiceNumber: Int? = null
            if (words.isNotEmpty()) {
                val m = VOICE_LABEL.find(words.joinToString("") { it.text })
                if (m != null) {
                    voiceNumber = m.groupValues[1].toIntOrNull()
                    dropLeadingChars(words, m.range.last + 1)
                    plain = words.joinToString("") { it.text }.trim()
                }
            } else {
                val m = VOICE_LABEL.find(plain)
                if (m != null) {
                    voiceNumber = m.groupValues[1].toIntOrNull()
                    plain = plain.substring(m.range.last + 1).trim()
                }
            }

            for (start in starts) {
                val shift = start - first
                val shifted = if (shift == 0L) words else words.map { it.copy(startMs = it.startMs + shift, endMs = it.endMs + shift) }
                entries.add(Entry(start, plain, shifted, if (endHint >= 0) endHint + shift else -1L, voiceNumber))
            }
        }
        if (entries.isEmpty()) return null

        // In time order; the same moment given twice (original + translation) becomes one line with a second text.
        val sorted = entries.sortedBy { it.startMs }
        val merged = ArrayList<LyricLine>()
        val mergedVoices = ArrayList<Int?>()
        var i = 0
        while (i < sorted.size) {
            val at = sorted[i].startMs
            var j = i
            while (j < sorted.size && sorted[j].startMs == at) j++
            val group = sorted.subList(i, j)
            val main = group.firstOrNull { it.text.isNotEmpty() } ?: group[0]
            val others = group.filter { it !== main && it.text.isNotEmpty() }.map { it.text }
            merged.add(LyricLine(at, at, main.text, main.words, others))
            mergedVoices.add(main.voiceNumber)
            i = j
        }

        // Each line lasts until the next one starts; a last line lasts as long as its words, or a few seconds.
        val voices = resolveVoices(mergedVoices)
        val lines = ArrayList<LyricLine>(merged.size)
        for ((k, line) in merged.withIndex()) {
            val next = merged.getOrNull(k + 1)?.startMs
            val own = line.words.lastOrNull()?.endMs ?: 0L
            val end = next ?: maxOf(own, line.startMs + 5000L)
            lines.add(line.copy(endMs = maxOf(end, line.startMs), voice = voices[k]))
        }

        // The header's [offset:]: positive means the lyrics should come earlier.
        val shifted = if (offsetMs == 0L) lines else lines.map { l ->
            l.copy(
                startMs = (l.startMs - offsetMs).coerceAtLeast(0L),
                endMs = (l.endMs - offsetMs).coerceAtLeast(0L),
                words = l.words.map { it.copy(startMs = (it.startMs - offsetMs).coerceAtLeast(0L), endMs = (it.endMs - offsetMs).coerceAtLeast(0L)) },
            )
        }
        // Blank lines at the very end carry no information.
        val trimmed = shifted.dropLastWhile { it.text.isEmpty() && it.secondary.isEmpty() }
        if (trimmed.none { it.text.isNotEmpty() }) return null

        val format = if (trimmed.any { it.words.isNotEmpty() }) LyricsFormat.ELRC else LyricsFormat.LRC
        return Lyrics(trimmed, format, source)
    }

    /** `mm:ss.xx`, `mm:ss`, `h:mm:ss.xx`, `mm:ss:xx` → milliseconds; null if it is not a time (a header tag, say). */
    internal fun parseLrcTime(tag: String): Long? {
        val t = tag.trim()
        if (t.isEmpty() || !t[0].isDigit()) return null
        val parts = t.split(':')
        if (parts.size !in 2..3) return null

        fun num(s: String): Long? = if (s.isNotEmpty() && s.all { it.isDigit() }) s.toLongOrNull() else null
        fun secWithFraction(s: String): Long? {
            val whole = s.substringBefore('.').substringBefore(',')
            val frac = if (s.contains('.')) s.substringAfter('.') else if (s.contains(',')) s.substringAfter(',') else ""
            val sec = num(whole) ?: return null
            if (frac.isEmpty()) return sec * 1000
            val digits = frac.take(3)
            val f = num(digits) ?: return null
            return sec * 1000 + when (digits.length) { 1 -> f * 100; 2 -> f * 10; else -> f }
        }

        return when (parts.size) {
            2 -> {
                val m = num(parts[0]) ?: return null
                val s = secWithFraction(parts[1]) ?: return null
                m * 60_000 + s
            }
            else -> {
                val a = num(parts[0]) ?: return null
                val b = num(parts[1]) ?: return null
                if (parts[2].contains('.') || parts[2].contains(',')) {
                    // h:mm:ss.xx
                    val s = secWithFraction(parts[2]) ?: return null
                    a * 3_600_000 + b * 60_000 + s
                } else {
                    // mm:ss:xx (old style, the last part is hundredths)
                    val f = num(parts[2]) ?: return null
                    a * 60_000 + b * 1000 + if (parts[2].length == 3) f else f * 10
                }
            }
        }
    }

    // ───────────────────────────── plain text ─────────────────────────────

    private val HEADER_TAG_LINE = Regex("""^\[[A-Za-z#]{1,8}:[^\]]*]$""")

    private fun parsePlain(text: String, source: String): Lyrics? {
        val out = ArrayList<LyricLine>()
        var blankRun = 0
        for (raw in text.split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) {
                blankRun++
                continue
            }
            if (HEADER_TAG_LINE.matches(line)) continue   // [ar:…], [ti:…] and friends are not lyrics
            if (blankRun > 0 && out.isNotEmpty()) out.add(LyricLine(0, 0, ""))
            blankRun = 0
            out.add(LyricLine(0, 0, line))
        }
        if (out.isEmpty()) return null
        return Lyrics(out, LyricsFormat.PLAIN, source)
    }

    // ───────────────────────────── TTML ─────────────────────────────

    private class PLine(val start: Long, val end: Long, val text: String, val words: List<LyricWord>, val agent: String)

    private fun parseTtml(xml: String, source: String): Lyrics? {
        val root = MiniXml.parse(xml) ?: return null
        val paragraphs = ArrayList<XNode>()
        collect(root, "p", paragraphs)
        if (paragraphs.isEmpty()) return null

        val lines = ArrayList<PLine>()
        for (p in paragraphs) {
            val pStart = p.attrs["begin"]?.let { parseTtmlTime(it) }
            val pEnd = p.attrs["end"]?.let { parseTtmlTime(it) }
                ?: if (pStart != null) p.attrs["dur"]?.let { parseTtmlTime(it) }?.plus(pStart) else null

            // Words: every timed <span> that has no <span> inside it, in order; the spaces between them stay.
            class Raw(val begin: Long?, val end: Long?, val dur: Long?, val text: StringBuilder)
            val raws = ArrayList<Raw>()
            val loose = StringBuilder()
            fun walk(node: XNode) {
                for (child in node.children) {
                    when (child) {
                        is String -> when {
                            // Before the first word: the line's own text (a line that is not timed word by word).
                            raws.isEmpty() -> loose.append(child)
                            // Between words: the space that belongs to the word before.
                            child.isBlank() -> if (!raws.last().text.endsWith(" ")) raws.last().text.append(' ')
                            // After a word, outside any span: it goes with that word.
                            else -> raws.last().text.append(child.replace(Regex("\\s+"), " "))
                        }
                        is XNode -> when (child.name) {
                            "br" -> if (raws.isNotEmpty() && !raws.last().text.endsWith(" ")) raws.last().text.append(' ') else loose.append(' ')
                            "span" -> {
                                // Background vocals (Apple's role="x-bg") stand apart from the words before them.
                                if (child.attrs["role"] == "x-bg" && raws.isNotEmpty() && !raws.last().text.endsWith(" ")) {
                                    raws.last().text.append(' ')
                                }
                                if (child.hasDescendant("span")) {
                                    walk(child)
                                } else {
                                    val b = child.attrs["begin"]?.let { parseTtmlTime(it) }
                                    val e = child.attrs["end"]?.let { parseTtmlTime(it) }
                                    val d = child.attrs["dur"]?.let { parseTtmlTime(it) }
                                    raws.add(Raw(b, e, d, StringBuilder(child.textContent().replace(Regex("\\s+"), " "))))
                                }
                            }
                            else -> walk(child)
                        }
                    }
                }
            }
            walk(p)

            val timedRaws = raws.filter { it.begin != null }
            // Spans normally use the same clock as the <p>, but some files time them from the start of the <p>.
            val relative = pStart != null && pStart > 0 && timedRaws.isNotEmpty() && timedRaws[0].begin!! < pStart - 50
            val shift = if (relative && pStart != null) pStart else 0L

            val words = ArrayList<LyricWord>()
            for ((i, r) in raws.withIndex()) {
                val b = r.begin?.plus(shift) ?: continue
                val e = (r.end?.plus(shift)) ?: r.dur?.let { b + it }
                    ?: raws.drop(i + 1).firstNotNullOfOrNull { it.begin }?.plus(shift) ?: pEnd ?: b
                words.add(LyricWord(b, maxOf(e, b), r.text.toString()))
            }
            val untimedText = raws.filter { it.begin == null }.joinToString("") { it.text }
            val text = if (words.isNotEmpty()) {
                (words.joinToString("") { it.text } + untimedText).trim()
            } else {
                (loose.toString() + untimedText).replace(Regex("\\s+"), " ").trim()
            }
            val start = pStart ?: words.firstOrNull()?.startMs ?: continue
            val end = pEnd ?: words.lastOrNull()?.endMs ?: start
            lines.add(PLine(start, end, text, words, p.attrs["agent"].orEmpty()))
        }
        if (lines.isEmpty()) return null

        val agents = lines.map { it.agent }.filter { it.isNotEmpty() }.distinct()
        val sorted = lines.sortedBy { it.start }
        val out = ArrayList<LyricLine>(sorted.size)
        for ((i, l) in sorted.withIndex()) {
            val next = sorted.getOrNull(i + 1)?.start
            val end = maxOf(l.end, l.start).let { if (it == l.start && next != null) next else it }
            val voice = if (agents.size >= 2 && l.agent.isNotEmpty() && agents.indexOf(l.agent) > 0) 1 else 0
            out.add(LyricLine(l.start, end, l.text, l.words, emptyList(), voice))
        }
        if (out.none { it.text.isNotEmpty() }) return null
        return Lyrics(out, LyricsFormat.TTML, source)
    }

    private fun collect(node: XNode, name: String, into: MutableList<XNode>) {
        for (child in node.children) {
            if (child is XNode) {
                if (child.name == name) into.add(child) else collect(child, name, into)
            }
        }
    }

    /** TTML times: `0:07.940`, `00:01:02.5`, `12.5s`, `1500ms`, `2m`, or bare seconds. Null when it cannot be read. */
    internal fun parseTtmlTime(value: String): Long? {
        val t = value.trim()
        if (t.isEmpty()) return null
        if (t.contains(':')) {
            val parts = t.split(':')
            fun d(s: String): Double? = s.toDoubleOrNull()
            return when (parts.size) {
                2 -> {
                    val m = d(parts[0]) ?: return null
                    val s = d(parts[1]) ?: return null
                    ((m * 60 + s) * 1000).roundToLong()
                }
                else -> {
                    val h = d(parts[0]) ?: return null
                    val m = d(parts[1]) ?: return null
                    val s = d(parts[2]) ?: return null   // a fourth part would be frames; ignored
                    ((h * 3600 + m * 60 + s) * 1000).roundToLong()
                }
            }
        }
        val m = Regex("""^(\d+(?:\.\d+)?)(h|ms|m|s|f|t)?$""").find(t) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: return null
        return when (m.groupValues[2]) {
            "", "s" -> (n * 1000).roundToLong()
            "ms" -> n.roundToLong()
            "m" -> (n * 60_000).roundToLong()
            "h" -> (n * 3_600_000).roundToLong()
            else -> null
        }
    }
}

// ───────────────────────────── a small XML reader ─────────────────────────────

internal class XNode(val name: String, val attrs: Map<String, String>) {
    val children = ArrayList<Any>()   // XNode or String

    fun hasDescendant(tag: String): Boolean = children.any { it is XNode && (it.name == tag || it.hasDescendant(tag)) }

    fun textContent(): String {
        val sb = StringBuilder()
        for (c in children) {
            when (c) {
                is String -> sb.append(c)
                is XNode -> sb.append(c.textContent())
            }
        }
        return sb.toString()
    }
}

/**
 * Just enough XML for lyrics files, with no platform classes (so it can be tested anywhere): elements, attributes,
 * text, CDATA, comments, the XML declaration and DOCTYPE. Prefixes are dropped (`ttm:agent` → `agent`), the five
 * named entities and numeric ones are decoded, and a broken file yields whatever could be read.
 */
internal object MiniXml {

    fun parse(src: String): XNode? {
        val root = XNode("#root", emptyMap())
        val stack = ArrayList<XNode>()
        stack.add(root)
        var i = 0
        val n = src.length
        while (i < n) {
            val lt = src.indexOf('<', i)
            if (lt < 0) {
                addText(stack.last(), src.substring(i))
                break
            }
            if (lt > i) addText(stack.last(), src.substring(i, lt))
            when {
                src.startsWith("<!--", lt) -> {
                    val e = src.indexOf("-->", lt + 4)
                    i = if (e < 0) n else e + 3
                }
                src.startsWith("<![CDATA[", lt) -> {
                    val e = src.indexOf("]]>", lt + 9)
                    stack.last().children.add(src.substring(lt + 9, if (e < 0) n else e))
                    i = if (e < 0) n else e + 3
                }
                src.startsWith("<?", lt) -> {
                    val e = src.indexOf("?>", lt + 2)
                    i = if (e < 0) n else e + 2
                }
                src.startsWith("<!", lt) -> {
                    val e = src.indexOf('>', lt + 2)
                    i = if (e < 0) n else e + 1
                }
                src.startsWith("</", lt) -> {
                    val e = src.indexOf('>', lt + 2)
                    val name = stripPrefix(src.substring(lt + 2, if (e < 0) n else e).trim())
                    val at = stack.indexOfLast { it.name == name }
                    if (at > 0) {
                        while (stack.size > at) stack.removeAt(stack.size - 1)
                    }
                    i = if (e < 0) n else e + 1
                }
                else -> {
                    // A start tag: the name, then attributes, up to '>' (quotes may hide a '>').
                    var p = lt + 1
                    val nameStart = p
                    while (p < n && !src[p].isWhitespace() && src[p] != '>' && src[p] != '/') p++
                    val name = stripPrefix(src.substring(nameStart, p))
                    val attrs = LinkedHashMap<String, String>()
                    var selfClosing = false
                    while (p < n) {
                        while (p < n && src[p].isWhitespace()) p++
                        if (p >= n) break
                        val c = src[p]
                        if (c == '>') { p++; break }
                        if (c == '/') { selfClosing = true; p++; continue }
                        val keyStart = p
                        while (p < n && !src[p].isWhitespace() && src[p] != '=' && src[p] != '>' && src[p] != '/') p++
                        val key = stripPrefix(src.substring(keyStart, p))
                        while (p < n && src[p].isWhitespace()) p++
                        var value = ""
                        if (p < n && src[p] == '=') {
                            p++
                            while (p < n && src[p].isWhitespace()) p++
                            if (p < n && (src[p] == '"' || src[p] == '\'')) {
                                val q = src[p]
                                val e = src.indexOf(q, p + 1)
                                value = src.substring(p + 1, if (e < 0) n else e)
                                p = if (e < 0) n else e + 1
                            } else {
                                val vs = p
                                while (p < n && !src[p].isWhitespace() && src[p] != '>' && src[p] != '/') p++
                                value = src.substring(vs, p)
                            }
                        }
                        if (key.isNotEmpty()) attrs[key] = decode(value)
                    }
                    val node = XNode(name, attrs)
                    stack.last().children.add(node)
                    if (!selfClosing) stack.add(node)
                    i = p
                }
            }
        }
        return root
    }

    private fun addText(into: XNode, raw: String) {
        if (raw.isNotEmpty()) into.children.add(decode(raw))
    }

    private fun stripPrefix(name: String): String = name.substringAfter(':')

    private fun decode(s: String): String {
        if (!s.contains('&')) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val e = s.indexOf(';', i + 1)
                if (e in (i + 2)..(i + 10)) {
                    val ent = s.substring(i + 1, e)
                    val rep: String? = when {
                        ent == "amp" -> "&"
                        ent == "lt" -> "<"
                        ent == "gt" -> ">"
                        ent == "quot" -> "\""
                        ent == "apos" -> "'"
                        ent.startsWith("#x") || ent.startsWith("#X") -> ent.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                        ent.startsWith("#") -> ent.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                        else -> null
                    }
                    if (rep != null) {
                        sb.append(rep)
                        i = e + 1
                        continue
                    }
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}
