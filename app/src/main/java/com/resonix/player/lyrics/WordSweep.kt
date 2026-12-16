package com.resonix.player.lyrics

/** One word of a line as the text shows it: characters [start, end) of [WordSweep.textOf], sung from [beginMs] to [endMs]. */
class WordSpan(val start: Int, val end: Int, val beginMs: Long, val endMs: Long)

/**
 * The arithmetic behind the smooth word-by-word fill: which characters belong to which word, and, for a play position,
 * how far through the line the singing has got. Where that is on the screen is the screen's business.
 */
object WordSweep {

    /** The line as one string: its words joined, without the spaces at the two ends. */
    fun textOf(line: LyricLine): String = line.words.joinToString("") { it.text }.trim()

    /**
     * The words of [line] as character ranges of [textOf]. A word's range leaves out the space after it (the fill should
     * not run on across a space by itself), and words that are only spaces have no range.
     */
    fun spans(line: LyricLine): List<WordSpan> {
        val joined = line.words.joinToString("") { it.text }
        val lead = joined.length - joined.trimStart().length
        val textLength = joined.trim().length
        val out = ArrayList<WordSpan>(line.words.size)
        var at = 0
        for (w in line.words) {
            val raw = w.text
            val body = raw.trim()
            if (body.isNotEmpty()) {
                val begin = at + (raw.length - raw.trimStart().length)
                val start = (begin - lead).coerceIn(0, textLength)
                val end = (begin - lead + body.length).coerceIn(start, textLength)
                if (end > start) out.add(WordSpan(start, end, w.startMs, maxOf(w.endMs, w.startMs)))
            }
            at += raw.length
        }
        return out
    }

    /**
     * How far the singing has got, as one number: the index of the word being sung plus how far through it (0 … 1), so
     * 2.5 is half way through the third word, and `spans.size` means the last word is done. It is 0 before the first word.
     * Between two words it stays at the start of the next one, so the number never jumps.
     */
    fun coordinate(spans: List<WordSpan>, positionMs: Long): Float {
        if (spans.isEmpty()) return 0f
        var k = -1
        for (i in spans.indices) {
            if (spans[i].beginMs <= positionMs) k = i else break
        }
        if (k < 0) return 0f
        val w = spans[k]
        val length = (w.endMs - w.beginMs).coerceAtLeast(1L)
        val p = ((positionMs - w.beginMs).toFloat() / length.toFloat()).coerceIn(0f, 1f)
        return k + p
    }
}
