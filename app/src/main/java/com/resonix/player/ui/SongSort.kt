package com.resonix.player.ui

import com.resonix.player.data.Track
import java.net.URLDecoder
import java.util.Locale

/**
 * The one place that decides the order of songs: Home sorts the list it shows with it, and
 * PlaybackQueueManager sorts the queue it makes from a folder with it, so what is played is in the
 * order of the list on screen. No Android types in here.
 *
 * Rules:
 *  * Text is compared without regard to case and "naturally": `2` comes before `10`, so
 *    `Track 2` sorts before `Track 10` and `01 - …` before `02 - …`.
 *  * Descending reverses the order of the chosen key only. What is sorted *inside* a key stays in its
 *    natural order (the tracks of an album are still 1, 2, 3 when the albums run Z to A), songs that
 *    have no value for the key (no track number, no year) always go last, in both directions, and
 *    songs that still tie are in title order.
 */
fun sortTracks(tracks: List<Track>, key: SortKey, ascending: Boolean): List<Track> {
    if (tracks.size < 2) return tracks
    val rows = tracks.map { SortRow.of(it, key) }
    val comparator = Comparator<SortRow> { a, b ->
        if (a.missing != b.missing) return@Comparator if (a.missing) 1 else -1
        val primary = a.compareKey(b)
        if (primary != 0) return@Comparator if (ascending) primary else -primary
        a.compareWithin(b)
    }
    return rows.sortedWith(comparator).map { it.track }
}

/** What one song is sorted by, worked out once per sort instead of once per comparison. */
private class SortRow(
    val track: Track,
    /** The song has nothing to sort by under this key. */
    val missing: Boolean,
    // The key itself (reversed by "descending"): a number, a text, a second number.
    val n1: Long,
    val s1: String,
    val n2: Long,
    // What orders the songs that share a key (never reversed): a text, then disc, then track.
    val subText: String,
    val subDisc: Long,
    val subTrack: Long,
    val title: String,
    val file: String,
) {
    fun compareKey(o: SortRow): Int {
        val c1 = n1.compareTo(o.n1)
        if (c1 != 0) return c1
        val c2 = naturalCompare(s1, o.s1)
        if (c2 != 0) return c2
        return n2.compareTo(o.n2)
    }

    fun compareWithin(o: SortRow): Int {
        val c1 = naturalCompare(subText, o.subText)
        if (c1 != 0) return c1
        val c2 = subDisc.compareTo(o.subDisc)
        if (c2 != 0) return c2
        val c3 = subTrack.compareTo(o.subTrack)
        if (c3 != 0) return c3
        val t = naturalCompare(title, o.title)
        if (t != 0) return t
        val f = naturalCompare(file, o.file)
        if (f != 0) return f
        return track.contentUri.compareTo(o.track.contentUri)
    }

    companion object {
        fun of(t: Track, key: SortKey): SortRow {
            val title = t.title.lowercase(Locale.ROOT)
            val fileName = fileNameOf(t)
            val file = fileName.lowercase(Locale.ROOT)
            val album = t.album.lowercase(Locale.ROOT)
            val disc = maxOf(t.discNumber, 1).toLong()
            val number = t.trackNumber.toLong()
            // An album's songs in play order — what songs of one artist / album / year are put in inside the key.
            fun row(
                missing: Boolean = false,
                n1: Long = 0L,
                s1: String = "",
                n2: Long = 0L,
                within: Boolean = false,
                withinAlbum: Boolean = true,
            ) = SortRow(
                track = t, missing = missing, n1 = n1, s1 = s1, n2 = n2,
                subText = if (within && withinAlbum) album else "",
                subDisc = if (within) disc else 0L,
                subTrack = if (within) number else 0L,
                title = title, file = file,
            )

            return when (key) {
                SortKey.TITLE -> row(s1 = title)
                SortKey.FILE_NAME -> row(s1 = file)
                SortKey.PATH -> row(s1 = pathOf(t, fileName).lowercase(Locale.ROOT))
                SortKey.ARTIST -> row(s1 = t.artist.lowercase(Locale.ROOT), within = true)
                SortKey.ALBUM -> row(s1 = album, within = true, withinAlbum = false)
                SortKey.TRACK_NUMBER -> row(missing = number <= 0L, n1 = number)
                SortKey.DISC_TRACK -> row(missing = number <= 0L, n1 = disc, n2 = number)
                SortKey.YEAR -> row(missing = t.year <= 0, n1 = t.year.toLong())
                SortKey.YEAR_ALBUM -> row(missing = t.year <= 0, n1 = t.year.toLong(), within = true)
                SortKey.ADDED_TO_LIBRARY ->
                    row(n1 = if (t.addedToLibrarySec > 0L) t.addedToLibrarySec else t.dateAddedSec)
                SortKey.DATE_ADDED -> row(n1 = t.dateAddedSec)
                SortKey.DURATION -> row(n1 = t.durationMs)
            }
        }
    }
}

/**
 * Compares two strings so that runs of digits count by value: "track 2" < "track 10", and
 * "a01" == "a1" up to the leading zero. Everything else is compared character by character.
 */
internal fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca in '0'..'9' && cb in '0'..'9') {
            var si = i
            while (si < a.length && a[si] == '0') si++
            var sj = j
            while (sj < b.length && b[sj] == '0') sj++
            var ei = si
            while (ei < a.length && a[ei] in '0'..'9') ei++
            var ej = sj
            while (ej < b.length && b[ej] in '0'..'9') ej++
            val la = ei - si
            val lb = ej - sj
            if (la != lb) return la.compareTo(lb)
            for (k in 0 until la) {
                val d = a[si + k].compareTo(b[sj + k])
                if (d != 0) return d
            }
            i = ei
            j = ej
        } else {
            if (ca != cb) return ca.compareTo(cb)
            i++
            j++
        }
    }
    return (a.length - i).compareTo(b.length - j)
}

/**
 * The file's name. Rows scanned before database version 5 have none saved yet; for those it is read
 * from the last part of the document address (…%2F01%20Song.flac → "01 Song.flac"), and a plain
 * number (a media-library row) falls back to the title.
 */
internal fun fileNameOf(t: Track): String {
    if (t.fileName.isNotBlank()) return t.fileName
    val last = t.contentUri.substringAfterLast('/')
    val decoded = try {
        URLDecoder.decode(last.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        last
    }
    val name = decoded.substringAfterLast('/').substringAfterLast(':')
    return if (name.isBlank() || name.all { it in '0'..'9' }) t.title else name
}

/** Folder and file name, as one string to sort by ("Rock/Metal/01 Song.flac"). */
internal fun pathOf(t: Track, fileName: String = fileNameOf(t)): String {
    if (t.filePath.isNotBlank()) return t.filePath
    return if (t.folderPath.isEmpty()) fileName else t.folderPath + "/" + fileName
}
