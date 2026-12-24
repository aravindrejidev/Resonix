package com.resonix.player.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.resonix.player.audio.TrackProber
import com.resonix.player.util.AppMessages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val TAG = "FolderScanner"

/** How many songs are written to the database in one go while a scan is reading new files. */
private const val WRITE_BATCH_SIZE = 100

/** A scan that is reading files shows its first songs at least this often, even if a batch is not full. */
private const val WRITE_BATCH_MAX_WAIT_MS = 1_500L

/** SQLite takes at most 999 values in one statement. */
private const val DELETE_CHUNK_SIZE = 400

/** Why a folder is being scanned — what is read again and what is said about it. */
enum class ScanMode {
    /** The user asked (Rescan, a folder just added): reads what is new or changed, then says what it found. */
    MANUAL,

    /** The app came to the front: the same, but silent when nothing changed. */
    AUTO,

    /** Reads every file again, changed or not (an update that reads more tags than before). */
    FORCE,
}

/** What a scan found. [readable] is false when the folder could not be listed — then nothing was changed. */
data class ScanResult(
    val readable: Boolean,
    val songs: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val removed: Int = 0,
    val unreadable: Int = 0,
) {
    val changed: Boolean get() = added > 0 || updated > 0 || removed > 0
}

class FolderScanner(private val context: Context) {

    /**
     * Scans every audio file under [treeUri] (from ActivityResultContracts.OpenDocumentTree —
     * takePersistableUriPermission() must have been called on it so this survives app restarts)
     * and brings Room up to date with it.
     *
     * Two phases, so that looking for changes is cheap:
     *  1. List the files — one DocumentsContract query per folder, which also gives each file's
     *     size and date — and compare them with what Room already holds. No file is opened.
     *  2. Read (through an open file descriptor, see [TrackMetadata]) only the files that are new or
     *     whose size or date changed, and write them to Room in batches; delete the songs whose
     *     file is gone. In [ScanMode.FORCE] every file is read again.
     *
     * A folder that cannot be listed (a memory card that is out, a permission that was taken away)
     * is left exactly as it was, and songs under a subfolder that could not be listed are kept:
     * nothing is deleted on the strength of a listing that failed.
     *
     * [onReading] is called once, when phase 2 is about to start work — the caller shows its
     * "scanning" state from then on, so a check that finds nothing new never flashes it.
     */
    suspend fun scanFolder(
        treeUri: Uri,
        mode: ScanMode = ScanMode.MANUAL,
        onReading: () -> Unit = {},
    ): ScanResult = withContext(Dispatchers.IO) {
        val manual = mode == ScanMode.MANUAL
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDoc == null || !rootDoc.isDirectory) {
            Log.w(TAG, "$treeUri is not a usable directory")
            if (manual) AppMessages.post("That folder can't be read")
            return@withContext ScanResult(readable = false)
        }

        val db = AppDatabase.getInstance(context)
        val dao = db.trackDao()
        val folderDao = db.scannedFolderDao()
        val rootUriString = treeUri.toString()
        val rootName = rootDoc.name ?: "Folder"
        val folderRecord = folderDao.getFoldersOnce().firstOrNull { it.rootUri == rootUriString }
        if (folderRecord == null) {
            // Register the folder right away (not only when the scan ends) so it appears on
            // Home while its songs are still coming in, and survives an interrupted scan.
            // Only for a scan the user asked for: the others run over folders already in the library,
            // and one that is missing by now was removed — it must not come back.
            if (mode != ScanMode.MANUAL) return@withContext ScanResult(readable = false)
            folderDao.upsert(ScannedFolder(rootUri = rootUriString, displayName = rootName, lastScannedAtSec = 0L))
        }

        // Phase 1: what is in the folder now.
        val listing = ArrayList<Listed>()
        val unlisted = ArrayList<String>()  // subfolders (relative paths) that could not be listed
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootChildren = listChildren(treeUri, rootId)
        if (rootChildren == null) {
            if (manual) AppMessages.post("That folder can't be read")
            return@withContext ScanResult(readable = false)
        }
        collect(treeUri, rootChildren, rootName, "", listing, unlisted)

        // What Room has for it.
        val stamps = HashMap<String, TrackStamp>()
        for (stamp in dao.getStampsUnderRoot(rootUriString)) stamps[stamp.contentUri] = stamp

        val toRead = ArrayList<Listed>()
        val seen = HashSet<String>(listing.size * 2)
        for (item in listing) {
            val uriString = DocumentsContract.buildDocumentUriUsingTree(treeUri, item.documentId).toString()
            item.uriString = uriString
            seen.add(uriString)
            val known = stamps[uriString]
            if (mode == ScanMode.FORCE || known == null || !known.matches(item, mode)) toRead.add(item)
        }
        val gone = stamps.values
            .filter { stamp -> stamp.contentUri !in seen && unlisted.none { stamp.folderPath.isInside(it) } }
            .map { it.contentUri }

        // An empty listing of a folder that had songs is more likely a hiccup of the storage
        // (a card that was ejected) than a user who emptied it: an automatic check does not act on it.
        if (mode == ScanMode.AUTO && listing.isEmpty() && stamps.isNotEmpty()) {
            Log.w(TAG, "$rootUriString lists nothing but has ${stamps.size} songs — not deleting them automatically")
            return@withContext ScanResult(readable = false)
        }

        val nothingToDo = toRead.isEmpty() && gone.isEmpty()
        if (!nothingToDo) onReading()

        // Phase 2: read what changed.
        var added = 0
        var updated = 0
        var unreadable = 0
        val nowSec = System.currentTimeMillis() / 1000
        val prober = TrackProber()
        try {
            val batch = ArrayList<Track>(WRITE_BATCH_SIZE)
            var lastWrite = System.currentTimeMillis()
            for (item in toRead) {
                currentCoroutineContext().ensureActive()  // let a cancelled scan stop promptly
                val uri = Uri.parse(item.uriString)
                val info = TrackMetadata.probe(context, prober, uri)
                if (info == null || info.durationMs <= 0L) unreadable++

                val known = stamps[item.uriString]
                if (known == null) added++ else updated++
                batch.add(
                    Track(
                        contentUri = item.uriString,
                        title = info?.title?.takeIf { it.isNotBlank() }
                            ?: fileNameWithoutExtension(item.name),
                        artist = info?.artist?.takeIf { it.isNotBlank() } ?: "Unknown artist",
                        album = info?.album?.takeIf { it.isNotBlank() } ?: "Unknown album",
                        albumArtUri = "",
                        durationMs = info?.durationMs ?: 0L,
                        sampleRateHz = info?.sampleRateHz ?: 0,
                        bitDepth = info?.bitDepth ?: 0,
                        bitrateBps = info?.bitrateBps ?: 0L,
                        format = info?.format ?: "",
                        year = info?.year ?: 0,
                        dateAddedSec = item.lastModifiedMs / 1000,
                        rootFolderUri = rootUriString,
                        folderPath = item.relativePath,
                        folderName = item.dirName,
                        trackNumber = info?.trackNumber ?: 0,
                        discNumber = info?.discNumber ?: 0,
                        fileName = item.name,
                        filePath = if (item.relativePath.isEmpty()) item.name else "${item.relativePath}/${item.name}",
                        // When Resonix first saw the file stays put across rescans.
                        addedToLibrarySec = known?.addedToLibrarySec?.takeIf { it > 0L } ?: nowSec,
                        fileSize = item.size.coerceAtLeast(0L),
                    )
                )
                val now = System.currentTimeMillis()
                if (batch.size >= WRITE_BATCH_SIZE || now - lastWrite >= WRITE_BATCH_MAX_WAIT_MS) {
                    dao.upsertAll(ArrayList(batch))
                    batch.clear()
                    lastWrite = now
                }
            }
            if (batch.isNotEmpty()) dao.upsertAll(batch)
        } finally {
            prober.release()
        }

        for (chunk in gone.chunked(DELETE_CHUNK_SIZE)) {
            dao.deleteByContentUris(chunk)
        }

        // The folder may have been removed while this scan ran; do not bring its record back.
        if (folderDao.getFoldersOnce().any { it.rootUri == rootUriString }) {
            folderDao.upsert(
                ScannedFolder(
                    rootUri = rootUriString,
                    displayName = rootName,
                    lastScannedAtSec = System.currentTimeMillis() / 1000,
                )
            )
        }

        val result = ScanResult(
            readable = true,
            songs = listing.size,
            added = added,
            updated = updated,
            removed = gone.size,
            unreadable = unreadable,
        )
        report(mode, rootName, result)
        result
    }

    /** Does a song Room already has still describe the file that is in the folder? */
    private fun TrackStamp.matches(item: Listed, mode: ScanMode): Boolean {
        // A song that could not be read is tried again when the user asks — not on every return to
        // the app, which would show a scan and a message each time for a file that stays broken.
        if (durationMs <= 0L && mode != ScanMode.AUTO) return false
        // A provider that gives neither a date nor a size can't say whether a file changed. An
        // automatic check takes it as unchanged; a Rescan reads it again.
        if (item.lastModifiedMs <= 0L && item.size < 0L) return mode == ScanMode.AUTO
        if (item.lastModifiedMs > 0L && dateAddedSec != item.lastModifiedMs / 1000) return false
        if (item.size >= 0L && fileSize != item.size) return false
        return true
    }

    private fun String.isInside(folder: String): Boolean = this == folder || startsWith("$folder/")

    private fun report(mode: ScanMode, rootName: String, r: ScanResult) {
        when (mode) {
            ScanMode.MANUAL, ScanMode.FORCE -> when {
                r.songs == 0 -> AppMessages.post("No songs found in “$rootName”")
                r.unreadable > 0 -> AppMessages.post(
                    "${r.songs} songs found in “$rootName” — ${r.unreadable} could not be read fully"
                )
                else -> AppMessages.post("${r.songs} songs found in “$rootName”")
            }
            ScanMode.AUTO -> if (r.changed) {
                val parts = ArrayList<String>(3)
                if (r.added > 0) parts.add(if (r.added == 1) "1 new song" else "${r.added} new songs")
                if (r.updated > 0) parts.add(if (r.updated == 1) "1 song updated" else "${r.updated} songs updated")
                if (r.removed > 0) parts.add(if (r.removed == 1) "1 song removed" else "${r.removed} songs removed")
                AppMessages.post("“$rootName” changed · ${parts.joinToString(", ")}")
            }
        }
    }

    /** One audio file found by the listing, with what the listing says about it. */
    private class Listed(
        val documentId: String,
        val name: String,
        val lastModifiedMs: Long,
        /** Bytes; -1 when the provider does not say. */
        val size: Long,
        val relativePath: String,
        val dirName: String,
    ) {
        var uriString: String = ""
    }

    private class Child(
        val documentId: String,
        val name: String,
        val mimeType: String?,
        val lastModifiedMs: Long,
        val size: Long,
    ) {
        val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    }

    /**
     * Walks a folder's entries (and its subfolders), adding every audio file to [out] and the
     * relative path of every subfolder that could not be listed to [unlisted].
     */
    private suspend fun collect(
        treeUri: Uri,
        children: List<Child>,
        dirName: String,
        relativePath: String,
        out: MutableList<Listed>,
        unlisted: MutableList<String>,
    ) {
        for (child in children) {
            currentCoroutineContext().ensureActive()  // let a cancelled scan stop promptly

            if (child.isDirectory) {
                if (child.name.startsWith(".")) continue  // .thumbnails, .trash …
                val childPath = if (relativePath.isEmpty()) child.name else "$relativePath/${child.name}"
                val inside = listChildren(treeUri, child.documentId)
                if (inside == null) {
                    unlisted.add(childPath)
                } else {
                    collect(treeUri, inside, child.name, childPath, out, unlisted)
                }
            } else if (TrackMetadata.isAudioFile(child.name, child.mimeType)) {
                out.add(
                    Listed(
                        documentId = child.documentId,
                        name = child.name,
                        lastModifiedMs = child.lastModifiedMs,
                        size = child.size,
                        relativePath = relativePath,
                        dirName = dirName,
                    )
                )
            }
        }
    }

    /** The entries of one folder, or `null` if the provider could not list it (as opposed to an empty folder). */
    private fun listChildren(treeUri: Uri, parentDocumentId: String): List<Child>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val result = ArrayList<Child>()
        try {
            val cursor = context.contentResolver.query(childrenUri, projection, null, null, null) ?: return null
            cursor.use {
                while (it.moveToNext()) {
                    val documentId = it.getString(0) ?: continue
                    result.add(
                        Child(
                            documentId = documentId,
                            name = it.getString(1) ?: "",
                            mimeType = it.getString(2),
                            lastModifiedMs = if (it.isNull(3)) 0L else it.getLong(3),
                            size = if (it.isNull(4)) -1L else it.getLong(4),
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't list $childrenUri", e)
            return null
        }
        return result
    }

    private fun fileNameWithoutExtension(name: String?): String {
        if (name.isNullOrEmpty()) return "Unknown title"
        val dotIndex = name.lastIndexOf('.')
        return if (dotIndex > 0) name.substring(0, dotIndex) else name
    }
}
