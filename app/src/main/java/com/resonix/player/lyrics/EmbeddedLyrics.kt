package com.resonix.player.lyrics

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset

/** Random access to the bytes of a file, so only the tag at its start (or the `moov` box of an MP4) is read. */
internal interface ByteSource {
    val size: Long

    /** Up to [length] bytes from [position]; fewer (or none) at the end of the file. */
    fun read(position: Long, length: Int): ByteArray
}

internal class ArraySource(private val bytes: ByteArray) : ByteSource {
    override val size: Long get() = bytes.size.toLong()

    override fun read(position: Long, length: Int): ByteArray {
        if (position < 0 || position >= bytes.size || length <= 0) return ByteArray(0)
        val end = minOf(bytes.size.toLong(), position + length).toInt()
        return bytes.copyOfRange(position.toInt(), end)
    }
}

internal class ChannelSource(private val channel: FileChannel) : ByteSource {
    override val size: Long get() = channel.size()

    override fun read(position: Long, length: Int): ByteArray {
        if (position < 0 || length <= 0) return ByteArray(0)
        val buffer = ByteBuffer.allocate(length)
        var at = position
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer, at)
            if (n <= 0) break
            at += n
        }
        buffer.flip()
        return ByteArray(buffer.remaining()).also { buffer.get(it) }
    }
}

/**
 * Lyrics kept inside the audio file's own tags:
 *
 *  - **FLAC**: the Vorbis comment block — LYRICS, UNSYNCEDLYRICS, SYNCEDLYRICS (any key with "LYRIC" in it);
 *  - **MP3** (and anything else that begins with an ID3v2 tag): USLT, SYLT (timed in milliseconds, turned into LRC
 *    text) and TXXX frames called like the keys above;
 *  - **MP4 / M4A / ALAC**: the `©lyr` item.
 *
 * Each is returned as text for [LyricsParser]; a tag often holds LRC or TTML text, not only plain words. Nothing
 * here throws: a file that cannot be read gives an empty list.
 */
internal object EmbeddedLyrics {

    /** What was found: a label ("LYRICS", "USLT", …) and the text. */
    class Found(val label: String, val text: String)

    private const val MAX_TAG_BYTES = 16 * 1024 * 1024

    fun read(src: ByteSource): List<Found> = try {
        val head = src.read(0, 12)
        when {
            head.size >= 4 && head.ascii(0, 4) == "fLaC" -> readFlac(src, 4)
            head.size >= 10 && head.ascii(0, 3) == "ID3" -> {
                val tagEnd = 10L + synchsafe(head, 6)
                val found = ArrayList<Found>(readId3(src))
                // A FLAC file can start with an ID3 tag too; its Vorbis comments come after it.
                val after = src.read(tagEnd, 4)
                if (after.size == 4 && after.ascii(0, 4) == "fLaC") found.addAll(readFlac(src, tagEnd + 4))
                found
            }
            head.size >= 8 && head.ascii(4, 8) == "ftyp" -> readMp4(src)
            else -> emptyList()
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ───────────────────────────── FLAC ─────────────────────────────

    private fun readFlac(src: ByteSource, firstBlock: Long): List<Found> {
        val out = ArrayList<Found>()
        var pos = firstBlock
        while (true) {
            val h = src.read(pos, 4)
            if (h.size < 4) break
            val last = (h[0].toInt() and 0x80) != 0
            val type = h[0].toInt() and 0x7F
            val length = ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
            if (type == 4 && length in 8..MAX_TAG_BYTES) {
                out.addAll(parseVorbisComments(src.read(pos + 4, length)))
            }
            if (last || type == 255) break
            pos += 4L + length
        }
        return out
    }

    private fun parseVorbisComments(b: ByteArray): List<Found> {
        val out = ArrayList<Found>()
        var p = 0
        fun u32(): Int? {
            if (p + 4 > b.size) return null
            val v = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
                ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)
            p += 4
            return v
        }
        val vendor = u32() ?: return out
        if (vendor < 0 || p + vendor > b.size) return out
        p += vendor
        val count = u32() ?: return out
        var i = 0
        while (i < count && i < 10_000) {
            val len = u32() ?: break
            if (len < 0 || p + len > b.size) break
            val entry = String(b, p, len, Charsets.UTF_8)
            p += len
            i++
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            val key = entry.substring(0, eq)
            if (isLyricsKey(key)) {
                val value = entry.substring(eq + 1)
                if (value.isNotBlank()) out.add(Found(key.uppercase(), value))
            }
        }
        return out
    }

    private fun isLyricsKey(key: String): Boolean = key.uppercase().contains("LYRIC")

    // ───────────────────────────── ID3v2 ─────────────────────────────

    private fun readId3(src: ByteSource): List<Found> {
        val head = src.read(0, 10)
        if (head.size < 10) return emptyList()
        val major = head[3].toInt() and 0xFF
        val flags = head[5].toInt() and 0xFF
        val size = synchsafe(head, 6)
        if (major !in 2..4 || size <= 0 || size > MAX_TAG_BYTES) return emptyList()

        var body = src.read(10, size)
        if (major == 3 && (flags and 0x80) != 0) body = removeUnsync(body)   // the tag as a whole was unsynchronised

        var p = 0
        if ((flags and 0x40) != 0 && major >= 3 && body.size >= 4) {
            // Extended header: skip it.
            p = if (major == 4) synchsafe(body, 0) else 4 + be32(body, 0)
        }

        val out = ArrayList<Found>()
        val idLen = if (major == 2) 3 else 4
        val headerLen = if (major == 2) 6 else 10
        while (p + headerLen <= body.size) {
            if (body[p].toInt() == 0) break   // padding
            val id = body.ascii(p, p + idLen)
            val frameSize = when (major) {
                2 -> ((body[p + 3].toInt() and 0xFF) shl 16) or ((body[p + 4].toInt() and 0xFF) shl 8) or (body[p + 5].toInt() and 0xFF)
                3 -> be32(body, p + 4)
                else -> synchsafe(body, p + 4)
            }
            val f2 = if (major >= 3) body[p + 9].toInt() and 0xFF else 0
            p += headerLen
            if (frameSize < 0 || p + frameSize > body.size) break
            var data = body.copyOfRange(p, p + frameSize)
            p += frameSize

            var skip = false
            when (major) {
                3 -> {
                    if ((f2 and 0xC0) != 0) skip = true                     // compressed or encrypted
                    if (!skip && (f2 and 0x20) != 0 && data.isNotEmpty()) data = data.copyOfRange(1, data.size)   // grouping byte
                }
                4 -> {
                    if ((f2 and 0x0C) != 0) skip = true                     // compressed or encrypted
                    if (!skip && (f2 and 0x40) != 0 && data.isNotEmpty()) data = data.copyOfRange(1, data.size)   // grouping byte
                    if (!skip && (f2 and 0x01) != 0 && data.size >= 4) data = data.copyOfRange(4, data.size)      // data length indicator
                    if (!skip && (f2 and 0x02) != 0) data = removeUnsync(data)
                }
            }
            if (skip) continue

            when (id) {
                "USLT", "ULT" -> parseUslt(data)?.let { out.add(Found("USLT", it)) }
                "SYLT", "SLT" -> parseSylt(data)?.let { out.add(Found("SYLT", it)) }
                "TXXX", "TXX" -> parseTxxx(data)?.let { out.add(it) }
            }
        }
        return out
    }

    private fun parseUslt(d: ByteArray): String? {
        if (d.size < 5) return null
        val enc = d[0].toInt() and 0xFF
        var p = 4   // encoding byte + 3 language bytes
        val end = terminatorAt(d, p, enc)
        p = if (end < 0) return null else end + terminatorLength(enc)
        val text = decode(d, p, d.size, enc).trim('\u0000')
        return text.ifBlank { null }
    }

    private fun parseTxxx(d: ByteArray): Found? {
        if (d.size < 2) return null
        val enc = d[0].toInt() and 0xFF
        val end = terminatorAt(d, 1, enc)
        if (end < 0) return null
        val description = decode(d, 1, end, enc)
        if (!isLyricsKey(description.replace(" ", ""))) return null
        val text = decode(d, end + terminatorLength(enc), d.size, enc).trim('\u0000')
        return if (text.isBlank()) null else Found("TXXX:" + description.uppercase(), text)
    }

    /** SYLT with times in milliseconds becomes LRC text, one `[mm:ss.xx]` line per entry. */
    private fun parseSylt(d: ByteArray): String? {
        if (d.size < 7) return null
        val enc = d[0].toInt() and 0xFF
        val format = d[4].toInt() and 0xFF      // 1 = MPEG frames, 2 = milliseconds
        if (format != 2) return null
        val descEnd = terminatorAt(d, 6, enc)
        if (descEnd < 0) return null
        var p = descEnd + terminatorLength(enc)
        val sb = StringBuilder()
        while (p < d.size) {
            val end = terminatorAt(d, p, enc)
            if (end < 0) break
            val text = decode(d, p, end, enc)
            p = end + terminatorLength(enc)
            if (p + 4 > d.size) break
            val ms = be32(d, p).toLong() and 0xFFFFFFFFL
            p += 4
            val line = text.trim('\n', '\r')
            sb.append('[').append(formatLrcTime(ms)).append(']').append(line).append('\n')
        }
        return sb.toString().ifBlank { null }
    }

    private fun formatLrcTime(ms: Long): String {
        val minutes = ms / 60_000
        val seconds = (ms / 1000) % 60
        val hundredths = (ms % 1000) / 10
        return "%02d:%02d.%02d".format(minutes, seconds, hundredths)
    }

    /** Where the end of a string that starts at [from] is: one zero byte (ISO-8859-1, UTF-8) or a zero pair (UTF-16). */
    private fun terminatorAt(d: ByteArray, from: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var i = from
            while (i + 1 < d.size) {
                if (d[i].toInt() == 0 && d[i + 1].toInt() == 0) return i
                i += 2
            }
            return -1
        }
        var i = from
        while (i < d.size) {
            if (d[i].toInt() == 0) return i
            i++
        }
        return -1
    }

    private fun terminatorLength(enc: Int): Int = if (enc == 1 || enc == 2) 2 else 1

    private fun decode(d: ByteArray, from: Int, to: Int, enc: Int): String {
        if (from >= to) return ""
        val charset: Charset = when (enc) {
            0 -> Charsets.ISO_8859_1
            1 -> {
                // UTF-16 with a byte order mark.
                if (to - from >= 2 && (d[from].toInt() and 0xFF) == 0xFE && (d[from + 1].toInt() and 0xFF) == 0xFF) {
                    return String(d, from + 2, to - from - 2, Charsets.UTF_16BE)
                }
                if (to - from >= 2 && (d[from].toInt() and 0xFF) == 0xFF && (d[from + 1].toInt() and 0xFF) == 0xFE) {
                    return String(d, from + 2, to - from - 2, Charsets.UTF_16LE)
                }
                Charsets.UTF_16LE
            }
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(d, from, to - from, charset)
    }

    private fun removeUnsync(d: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(d.size)
        var i = 0
        while (i < d.size) {
            out.write(d[i].toInt())
            if ((d[i].toInt() and 0xFF) == 0xFF && i + 1 < d.size && d[i + 1].toInt() == 0) i++   // FF 00 → FF
            i++
        }
        return out.toByteArray()
    }

    private fun synchsafe(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0x7F) shl 21) or ((b[at + 1].toInt() and 0x7F) shl 14) or
            ((b[at + 2].toInt() and 0x7F) shl 7) or (b[at + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    // ───────────────────────────── MP4 ─────────────────────────────

    private class Box(val type: String, val start: Long, val headerSize: Int, val end: Long) {
        val contentStart: Long get() = start + headerSize
    }

    private fun boxAt(src: ByteSource, pos: Long, limit: Long): Box? {
        if (pos + 8 > limit) return null
        val h = src.read(pos, 16)
        if (h.size < 8) return null
        var size = be32(h, 0).toLong() and 0xFFFFFFFFL
        val type = String(h, 4, 4, Charsets.ISO_8859_1)
        var header = 8
        if (size == 1L) {
            if (h.size < 16) return null
            size = (be32(h, 8).toLong() shl 32) or (be32(h, 12).toLong() and 0xFFFFFFFFL)
            header = 16
        } else if (size == 0L) {
            size = limit - pos
        }
        if (size < header) return null
        return Box(type, pos, header, minOf(pos + size, limit))
    }

    private fun findChild(src: ByteSource, from: Long, to: Long, type: String): Box? {
        var pos = from
        while (pos < to) {
            val box = boxAt(src, pos, to) ?: return null
            if (box.type == type) return box
            if (box.end <= pos) return null
            pos = box.end
        }
        return null
    }

    private fun readMp4(src: ByteSource): List<Found> {
        val size = src.size
        val moov = findChild(src, 0, size, "moov") ?: return emptyList()
        val udta = findChild(src, moov.contentStart, moov.end, "udta") ?: return emptyList()
        val meta = findChild(src, udta.contentStart, udta.end, "meta") ?: return emptyList()
        // `meta` is a full box: four bytes of version and flags come before its children.
        val ilst = findChild(src, meta.contentStart + 4, meta.end, "ilst") ?: return emptyList()
        val lyr = findChild(src, ilst.contentStart, ilst.end, "\u00A9lyr") ?: return emptyList()
        val data = findChild(src, lyr.contentStart, lyr.end, "data") ?: return emptyList()
        val length = (data.end - data.contentStart - 8).toInt()   // 4 bytes type indicator + 4 bytes locale
        if (length <= 0 || length > MAX_TAG_BYTES) return emptyList()
        val text = String(src.read(data.contentStart + 8, length), Charsets.UTF_8).trim('\u0000')
        return if (text.isBlank()) emptyList() else listOf(Found("\u00A9lyr", text))
    }

    private fun ByteArray.ascii(from: Int, to: Int): String = String(this, from, to - from, Charsets.ISO_8859_1)
}
