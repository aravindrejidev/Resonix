package com.resonix.player.lyrics

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

private const val TAG = "LyricsLoader"

/** What the lyrics screen shows for the song that is playing. */
sealed interface LyricsState {
    /** No song, or nothing asked yet. */
    data object None : LyricsState

    /** Looking. */
    data object Loading : LyricsState

    data class Ready(val lyrics: Lyrics) : LyricsState
}

/**
 * Finds the lyrics of a song.
 *
 * 1. **Next to the song**: a file in the same folder with the song's name and one of the extensions `.ttml`, `.elrc`,
 *    `.lrc` (or `.txt` for plain words) — `Song.flac` → `Song.lrc`, also `Song.en.lrc`. Folders the person added to
 *    Resonix are read through the access they granted; nothing else is touched.
 * 2. **Inside the song**: the lyrics in its tags (FLAC, MP3, M4A) — see [EmbeddedLyrics].
 *
 * Whatever is found is read by [LyricsParser]; when several are found the one that knows most about timing wins
 * (word by word, then line by line, then plain), a file next to the song before one inside it.
 */
object LyricsLoader {

    /** Extensions in the order they are tried. */
    private val SIDECAR_EXTENSIONS = listOf("ttml", "elrc", "lrc", "txt")

    /** A lyrics file is never this big; anything larger is not one. */
    private const val MAX_FILE_BYTES = 2 * 1024 * 1024

    suspend fun load(context: Context, contentUri: String): Lyrics? = withContext(Dispatchers.IO) {
        if (contentUri.isBlank()) return@withContext null
        val uri = try {
            Uri.parse(contentUri)
        } catch (e: Exception) {
            return@withContext null
        }
        val app = context.applicationContext
        var best: Lyrics? = null

        fun consider(candidate: Lyrics?) {
            if (candidate != null && (best == null || candidate.quality > best!!.quality)) best = candidate
        }

        // 1 · next to the song
        try {
            val name = displayName(app, uri)
            if (name != null) {
                val base = name.substringBeforeLast('.', name)
                for (sibling in sidecars(app, uri, base)) {
                    val text = readText(app, sibling.uri) ?: continue
                    consider(LyricsParser.parse(text, sibling.name, sibling.name))
                    if ((best?.quality ?: 0) >= 3) break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Looking for a lyrics file failed for $uri", e)
        }
        if ((best?.quality ?: 0) >= 3) return@withContext best

        // 2 · inside the song
        try {
            app.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { input ->
                    val found = EmbeddedLyrics.read(ChannelSource(input.channel))
                    for (f in found) consider(LyricsParser.parse(f.text, "tag ${f.label}"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Reading the lyrics tag failed for $uri", e)
        }
        best
    }

    // ───────────────────────────── files next to the song ─────────────────────────────

    private class Sibling(val name: String, val uri: Uri)

    /** The lyrics files in the song's folder that belong to [base], best format first. */
    private fun sidecars(context: Context, song: Uri, base: String): List<Sibling> {
        val all = siblings(context, song)
        val prefix = base.lowercase()
        return all
            .filter { s ->
                val lower = s.name.lowercase()
                val ext = lower.substringAfterLast('.', "")
                ext in SIDECAR_EXTENSIONS && lower.startsWith("$prefix.")
            }
            .sortedWith(
                compareBy<Sibling> { SIDECAR_EXTENSIONS.indexOf(it.name.substringAfterLast('.').lowercase()) }
                    .thenBy { it.name.length },
            )
    }

    private fun siblings(context: Context, song: Uri): List<Sibling> {
        // A song in a folder the person added: its folder can be listed through the same access.
        try {
            if (DocumentsContract.isDocumentUri(context, song)) {
                val listed = siblingsInTree(context, song)
                if (listed != null) return listed
            }
        } catch (e: Exception) {
            Log.d(TAG, "No folder listing for $song", e)
        }
        // A song from the media library: its path, when Android still hands it out and the folder can be read.
        try {
            if (song.scheme == "content" && song.authority == MediaStore.AUTHORITY) {
                context.contentResolver.query(song, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val path = c.getString(0)
                        if (!path.isNullOrBlank()) {
                            val dir = File(path).parentFile
                            val files = dir?.listFiles()
                            if (files != null) return files.filter { it.isFile }.map { Sibling(it.name, Uri.fromFile(it)) }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "No path for $song", e)
        }
        return emptyList()
    }

    private fun siblingsInTree(context: Context, song: Uri): List<Sibling>? {
        val authority = song.authority ?: return null
        val treeId = try {
            DocumentsContract.getTreeDocumentId(song)
        } catch (e: Exception) {
            return null
        }
        val docId = DocumentsContract.getDocumentId(song)
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, treeId)

        // The folder the song is in: asked of the provider, or worked out from a path-like document id.
        var parentId: String? = try {
            DocumentsContract.findDocumentPath(context.contentResolver, song)?.path?.let { ids ->
                if (ids.size >= 2) ids[ids.size - 2] else null
            }
        } catch (e: Exception) {
            null
        }
        if (parentId == null && docId.contains('/')) parentId = docId.substringBeforeLast('/')
        if (parentId == null) return null

        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val out = ArrayList<Sibling>()
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                out.add(Sibling(name, DocumentsContract.buildDocumentUriUsingTree(treeUri, id)))
            }
        } ?: return null
        return out
    }

    private fun displayName(context: Context, uri: Uri): String? {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "No display name for $uri", e)
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    // ───────────────────────────── reading text ─────────────────────────────

    private fun readText(context: Context, uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            readLimited(input, MAX_FILE_BYTES)?.let { decodeText(it) }
        }
    } catch (e: Exception) {
        Log.d(TAG, "Could not read $uri", e)
        null
    }

    /** All of [input], or null if it is longer than [limit] bytes. */
    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** UTF-8 (with or without a byte order mark) or UTF-16 with one; anything that is not valid UTF-8 is read as Latin-1. */
    internal fun decodeText(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        }
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b))
                .toString()
        } catch (e: CharacterCodingException) {
            String(b, Charsets.ISO_8859_1)
        }
    }
}
