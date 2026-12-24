package com.resonix.player.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.resonix.player.data.AppDatabase
import com.resonix.player.data.FolderScanner
import com.resonix.player.data.ScanMode
import com.resonix.player.data.PlaylistSummary
import com.resonix.player.data.PlaylistTrack
import com.resonix.player.data.MediaStoreScanner
import com.resonix.player.data.ScannedFolder
import com.resonix.player.data.Track
import com.resonix.player.audio.displayFormatName
import com.resonix.player.lyrics.LyricsLoader
import com.resonix.player.lyrics.LyricsState
import com.resonix.player.playback.AudioRouteMonitor
import com.resonix.player.playback.OutputDevice
import com.resonix.player.playback.OutputRoute
import com.resonix.player.playback.PlaybackController
import com.resonix.player.playback.PlaybackSnapshot
import com.resonix.player.playback.PlaybackStateBus
import com.resonix.player.playback.QueueSnapshot
import com.resonix.player.playback.UsbDirectStatus
import com.resonix.player.playback.SleepTimerBus
import com.resonix.player.playback.SleepTimerState
import com.resonix.player.util.AppMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "PlayerViewModel"

/**
 * Bump this whenever the library scanner learns to read something it used to miss. On the next
 * launch every saved folder is re-scanned once, so songs scanned by an older version (0:00
 * durations, "Unknown artist", no quality badges) are repaired without the user doing anything.
 */
private const val SCANNER_VERSION = 3

/** Coming back to the app twice within this time looks at the folders once. */
private const val FOLDER_CHECK_MIN_GAP_MS = 3_000L

data class NowPlayingUiState(
    val hasTrack: Boolean = false,
    /** contentUri of the track that is loaded (the MediaItem id) — lets lists highlight it. */
    val contentUri: String = "",
    val title: String = "",
    val artist: String = "",
    val albumArtUri: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val format: String = "",
    val channelCount: Int = 0,
    val bitrateKbps: Int = 0,
    /** Where the song comes from (its folder), for the "Playing from …" line. */
    val source: String = "",
    /** What the output stream really is, e.g. "AAudio · Exclusive · 96 kHz" (empty before the first song). */
    val outputInfo: String = ""
)

/**
 * Talks to PlaybackService in two directions, and never touches
 * NativeAudioEngine / PlaybackQueueManager directly:
 *  - commands (play, pause, next, seek, "play this folder") go out through PlaybackController —
 *    plain calls into the service, which lives in the same process and is started on demand;
 *  - what is playing comes back through PlaybackStateBus.
 */
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    /** UI preferences (theme, accent, sort order, Tools values …) — the same store the service reads. */
    val settings = AppSettings.get(application)

    /** Where the music is going (AUX / USB DAC / Bluetooth …) and what that device can do. */
    val outputRoute: StateFlow<OutputRoute> = AudioRouteMonitor.get(application).route

    /** Every output that can be picked right now (the Output button on Now Playing). */
    val outputDevices: StateFlow<List<OutputDevice>> = AudioRouteMonitor.get(application).devices

    /** The output picked there (an AudioDeviceInfo id), or 0 while Android decides. */
    val preferredOutput: StateFlow<Int> = AudioRouteMonitor.get(application).preferredId

    /** The sleep timer runs inside the service, so it survives the screens going away. */
    val sleepTimer: StateFlow<SleepTimerState?> = SleepTimerBus.state

    /** What is queued, in play order, and which song is playing — for the Queue screen. */
    val queue: StateFlow<QueueSnapshot> = PlaybackStateBus.queue

    /** Direct USB output: whether a DAC was found, needs permission, or is ready. */
    val usbDirect: StateFlow<UsbDirectStatus> = PlaybackStateBus.usbDirect

    private val _playlists = MutableStateFlow<List<PlaylistSummary>>(emptyList())

    /** Every playlist, by name, with how many songs it holds. */
    val playlists: StateFlow<List<PlaylistSummary>> = _playlists.asStateFlow()

    private val _uiState = MutableStateFlow(NowPlayingUiState())
    val uiState: StateFlow<NowPlayingUiState> = _uiState.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsState>(LyricsState.None)

    /** The lyrics of the song that is playing; looked for again each time the song changes. */
    val lyrics: StateFlow<LyricsState> = _lyrics.asStateFlow()

    private val _libraryTracks = MutableStateFlow<List<Track>>(emptyList())
    val libraryTracks: StateFlow<List<Track>> = _libraryTracks.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedFolders = MutableStateFlow<List<ScannedFolder>>(emptyList())
    val scannedFolders: StateFlow<List<ScannedFolder>> = _scannedFolders.asStateFlow()

    /** rootUri of whichever folder is currently being (re)scanned, if any. */
    private val _scanningFolderUri = MutableStateFlow<String?>(null)
    val scanningFolderUri: StateFlow<String?> = _scanningFolderUri.asStateFlow()

    /** Scans never overlap — they would fight over the same Room rows. */
    private val scanMutex = Mutex()

    /** The waiting or running scan of each folder, so that removing a folder can stop it. */
    private val folderScans = ConcurrentHashMap<String, Job>()

    // Declared above `init`, which starts the upgrade scan.
    private var upgradeScan: Job? = null
    private var folderCheck: Job? = null
    private var lastFolderCheckMs = -FOLDER_CHECK_MIN_GAP_MS

    init {
        val context = getApplication<Application>()
        viewModelScope.launch {
            _uiState.map { it.contentUri }.distinctUntilChanged().collectLatest { uri ->
                if (uri.isBlank()) {
                    _lyrics.value = LyricsState.None
                } else {
                    _lyrics.value = LyricsState.Loading
                    val found = try {
                        LyricsLoader.load(context, uri)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    _lyrics.value = if (found != null) LyricsState.Ready(found) else LyricsState.None
                }
            }
        }
        viewModelScope.launch {
            AppDatabase.getInstance(context).trackDao().getAllTracks().collect {
                _libraryTracks.value = it
            }
        }
        viewModelScope.launch {
            AppDatabase.getInstance(context).scannedFolderDao().getAllFolders().collect {
                _scannedFolders.value = it
            }
        }
        viewModelScope.launch {
            AppDatabase.getInstance(context).playlistDao().observePlaylists().collect {
                _playlists.value = it
            }
        }

        // What is playing, whether it is playing, and where it is — straight from the service.
        viewModelScope.launch {
            PlaybackStateBus.snapshot.collect { applySnapshot(it) }
        }

        rescanLibraryOnceAfterScannerUpgrade()
    }

    private fun applySnapshot(snapshot: PlaybackSnapshot) {
        val playing = snapshot.playing
        if (playing == null) {
            _uiState.value = NowPlayingUiState(isPlaying = snapshot.isPlaying, outputInfo = snapshot.outputInfo)
            return
        }
        val track = playing.track
        val info = playing.info
        val decoderKnows = info.sampleRateHz > 0
        _uiState.value = NowPlayingUiState(
            hasTrack = true,
            contentUri = track.contentUri,
            title = track.title,
            artist = track.artist,
            albumArtUri = track.albumArtUri,
            isPlaying = snapshot.isPlaying,
            positionMs = snapshot.positionMs,
            durationMs = snapshot.durationMs,
            sampleRateHz = if (decoderKnows) info.sampleRateHz else track.sampleRateHz,
            bitDepth = if (decoderKnows) info.bitDepth else track.bitDepth,
            format = displayFormatName(info.format.ifBlank { track.format }),
            channelCount = if (decoderKnows) info.channelCount else 0,
            bitrateKbps = ((if (decoderKnows && info.bitrateBps > 0L) info.bitrateBps else track.bitrateBps) / 1000L).toInt(),
            source = track.folderName,
            outputInfo = snapshot.outputInfo,
        )
    }

    fun playPause() = PlaybackController.togglePlayPause()

    fun skipNext() = PlaybackController.next()

    fun skipPrevious() = PlaybackController.previous()

    fun seekTo(positionMs: Long) = PlaybackController.seekTo(positionMs)

    /** Sends the sound to the output with this key (see OutputChoice.key); 0 = let Android decide. */
    fun selectOutput(key: Int) = PlaybackController.selectOutput(key)

    /**
     * Plays every track in [track]'s folder as a queue, starting from this one. Note:
     * MediaStore-sourced tracks don't carry folder info (folderPath is blank for them), so
     * tapping one currently queues all MediaStore-sourced tracks together rather than a
     * specific folder — only folder-scanned tracks get true per-folder queues right now.
     */
    fun playTrackFolder(track: Track, shuffle: Boolean = false) {
        playFolder(track.rootFolderUri, track.folderPath, shuffle, startContentUri = track.contentUri)
    }

    /** Plays every track directly inside [folderPath] of a scanned root
     * (folderPath "" means "the root itself", not "MediaStore" —
     * rootFolderUri is what keeps those apart, see TrackDao). */
    fun playFolder(
        rootFolderUri: String,
        folderPath: String,
        shuffle: Boolean = false,
        startContentUri: String? = null,
    ) {
        // Same order as the list the user is looking at.
        val sort = settings.state.value
        PlaybackController.playFolder(
            context = getApplication(),
            rootFolderUri = rootFolderUri,
            folderPath = folderPath,
            shuffle = shuffle,
            startContentUri = startContentUri,
            sortKey = sort.sortKey.name,
            sortAscending = sort.sortAscending,
        )
    }

    // --- Queue ------------------------------------------------------------------------------

    fun playQueueIndex(index: Int) = PlaybackController.playQueueIndex(index)

    fun removeFromQueue(index: Int) = PlaybackController.removeFromQueue(index)

    fun clearUpcoming() = PlaybackController.clearUpcoming()

    fun moveQueueItem(from: Int, to: Int) = PlaybackController.moveQueueItem(from, to)

    fun playNext(track: Track) {
        PlaybackController.enqueueNext(getApplication(), track)
        AppMessages.post("“${track.title}” plays next")
    }

    fun addToQueue(track: Track) {
        PlaybackController.enqueue(getApplication(), track)
        AppMessages.post("Added “${track.title}” to the queue")
    }

    // --- Playlists --------------------------------------------------------------------------

    private val playlistDao get() = AppDatabase.getInstance(getApplication()).playlistDao()

    /** The songs of one playlist, in order, as long as the screen collects it. */
    fun playlistTracks(playlistId: Long): Flow<List<PlaylistTrack>> = playlistDao.observeTracks(playlistId)

    /**
     * Makes a playlist called [name] (an existing one of that name is reused, whatever its case) and
     * puts [tracks] at its end. Returns through [onDone] with the playlist's id.
     */
    fun createPlaylist(name: String, tracks: List<Track> = emptyList(), onDone: (Long) -> Unit = {}) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                val existing = playlistDao.findIdByName(clean)
                val id = if (existing != null) {
                    playlistDao.appendTracks(existing, tracks.map { it.contentUri })
                    existing
                } else {
                    playlistDao.createWithTracks(clean, System.currentTimeMillis() / 1000L, tracks.map { it.contentUri })
                }
                if (tracks.isNotEmpty()) AppMessages.post(addedMessage(tracks, clean))
                onDone(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Creating playlist failed", e)
                AppMessages.post("Couldn't create the playlist")
            }
        }
    }

    fun addToPlaylist(playlistId: Long, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            try {
                playlistDao.appendTracks(playlistId, tracks.map { it.contentUri })
                AppMessages.post(addedMessage(tracks, playlistDao.getName(playlistId) ?: "the playlist"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Adding to playlist failed", e)
                AppMessages.post("Couldn't add to the playlist")
            }
        }
    }

    private fun addedMessage(tracks: List<Track>, playlistName: String): String =
        if (tracks.size == 1) "Added “${tracks[0].title}” to “$playlistName”" else "Added ${tracks.size} songs to “$playlistName”"

    fun removeFromPlaylist(entryId: Long) {
        viewModelScope.launch {
            try {
                playlistDao.deleteEntry(entryId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Removing from playlist failed", e)
            }
        }
    }

    /** The songs of a playlist were dragged into a new order. */
    fun reorderPlaylist(playlistId: Long, entryIdsInOrder: List<Long>) {
        viewModelScope.launch {
            try {
                playlistDao.reorder(playlistId, entryIdsInOrder)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Reordering playlist failed", e)
            }
        }
    }

    fun renamePlaylist(playlistId: Long, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            try {
                val other = playlistDao.findIdByName(clean)
                if (other != null && other != playlistId) {
                    AppMessages.post("There is already a playlist called “$clean”")
                } else {
                    playlistDao.rename(playlistId, clean)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Renaming playlist failed", e)
            }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            try {
                playlistDao.deletePlaylist(playlistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Deleting playlist failed", e)
                AppMessages.post("Couldn't delete the playlist")
            }
        }
    }

    /** Plays a playlist from [startIndex] (-1 = the first song), in order or shuffled. */
    fun playPlaylist(playlistId: Long, shuffle: Boolean, startIndex: Int = -1) {
        viewModelScope.launch {
            try {
                val tracks = playlistDao.getTracks(playlistId)
                if (tracks.isEmpty()) {
                    AppMessages.post("This playlist has no songs yet")
                } else {
                    PlaybackController.playTracks(getApplication(), tracks, shuffle, startIndex)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Playing playlist failed", e)
                AppMessages.post("Couldn't start playback")
            }
        }
    }

    fun scanLibrary() {
        viewModelScope.launch { scanDeviceLibrary(announce = true) }
    }

    /** Call with the Uri from an OpenDocumentTree picker result. Persists
     * access so this folder can be re-scanned later without picking it
     * again, then runs the first scan. */
    fun addFolder(treeUri: Uri) {
        val context = getApplication<Application>()
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            // Scanning still works for this session; it just may not survive a restart.
            Log.w(TAG, "Couldn't persist access to $treeUri", e)
        }
        rescanFolder(treeUri.toString())
    }

    fun rescanFolder(rootUri: String) {
        startFolderScan(rootUri, ScanMode.MANUAL)
    }

    /**
     * Called whenever the app comes to the front (opened, or brought back after being minimised):
     * looks whether the files in the added folders are still the ones in the library — count, names,
     * sizes and dates — and brings the library up to date if not. It only lists the files unless
     * something changed, so it costs little when nothing did.
     */
    fun checkFoldersForChanges() {
        val now = SystemClock.elapsedRealtime()
        if (folderCheck?.isActive == true || now - lastFolderCheckMs < FOLDER_CHECK_MIN_GAP_MS) return
        lastFolderCheckMs = now
        folderCheck = viewModelScope.launch {
            upgradeScan?.join()  // the one-off full scan after an update reads everything anyway
            val folders = AppDatabase.getInstance(getApplication()).scannedFolderDao().getFoldersOnce()
            for (folder in folders) {
                // A scan of this folder that is already waiting or running does the job.
                if (folderScans[folder.rootUri]?.isActive == true) continue
                startFolderScan(folder.rootUri, ScanMode.AUTO).join()
            }
        }
    }

    /**
     * Takes a folder out of the library. Nothing on the phone is deleted: only Resonix's record of
     * the folder and of the songs in it, and its permission to read them. Playlists keep their
     * entries, so the songs show in them again if the folder is added again.
     */
    fun removeFolder(rootUri: String, displayName: String) {
        val context = getApplication<Application>()
        val scan = folderScans.remove(rootUri)
        scan?.cancel()
        viewModelScope.launch {
            try {
                scan?.join()
                scanMutex.withLock {
                    val database = AppDatabase.getInstance(context)
                    database.withTransaction {
                        database.trackDao().deleteTracksUnderRoot(rootUri)
                        database.scannedFolderDao().delete(rootUri)
                    }
                }
                releaseFolderAccess(rootUri)
                AppMessages.post("“$displayName” removed from the library")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Removing $rootUri failed", e)
                AppMessages.post("Couldn't remove that folder")
            }
        }
    }

    private fun releaseFolderAccess(rootUri: String) {
        // The song playing right now may be from this folder: keep the permission then, so the
        // queue that is running does not stop with errors.
        if (PlaybackStateBus.snapshot.value.playing?.track?.rootFolderUri == rootUri) return
        try {
            getApplication<Application>().contentResolver.releasePersistableUriPermission(
                Uri.parse(rootUri), Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "No saved permission to give back for $rootUri", e)
        }
    }

    private fun startFolderScan(rootUri: String, mode: ScanMode): Job {
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) { scanFolderNow(rootUri, mode) }
        // A newer scan of the same folder replaces the older one; it would do the same work again.
        folderScans.put(rootUri, job)?.cancel()
        job.invokeOnCompletion { folderScans.remove(rootUri, job) }
        job.start()
        return job
    }

    private suspend fun scanFolderNow(rootUri: String, mode: ScanMode) {
        scanMutex.withLock {
            // An automatic check stays quiet: the "scanning" banner only shows once there is something to read.
            if (mode != ScanMode.AUTO) _scanningFolderUri.value = rootUri
            try {
                FolderScanner(getApplication()).scanFolder(Uri.parse(rootUri), mode) {
                    _scanningFolderUri.value = rootUri
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scanning $rootUri failed", e)
                if (mode != ScanMode.AUTO) AppMessages.post("Couldn't scan that folder")
            } finally {
                _scanningFolderUri.value = null
            }
        }
    }

    private suspend fun scanDeviceLibrary(announce: Boolean) {
        scanMutex.withLock {
            _isScanning.value = true
            try {
                MediaStoreScanner(getApplication()).scan()
                if (announce) AppMessages.post("Device library scanned")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Scanning the device library failed", e)
                AppMessages.post("Couldn't scan the device library")
            } finally {
                _isScanning.value = false
            }
        }
    }

    /** See [SCANNER_VERSION]. */
    private fun rescanLibraryOnceAfterScannerUpgrade() {
        val context = getApplication<Application>()
        val prefs = context.getSharedPreferences("resonix_library", Context.MODE_PRIVATE)
        if (prefs.getInt("scanner_version", 0) >= SCANNER_VERSION) return

        upgradeScan = viewModelScope.launch {
            val database = AppDatabase.getInstance(context)
            val folders = database.scannedFolderDao().getFoldersOnce()
            for (folder in folders) {
                startFolderScan(folder.rootUri, ScanMode.FORCE).join()
            }
            val hadDeviceLibrary = database.trackDao().getAllTracks().first().any { it.rootFolderUri.isEmpty() }
            if (hadDeviceLibrary && canReadDeviceAudio(context)) {
                scanDeviceLibrary(announce = false)
            }
            prefs.edit().putInt("scanner_version", SCANNER_VERSION).apply()
        }
    }

    private fun canReadDeviceAudio(context: Context): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /** Tracks under one scanned root, newest-folder-structure first —
     * what the Repo screen shows when a folder is opened. */
    fun tracksUnderRoot(rootUri: String) =
        AppDatabase.getInstance(getApplication()).trackDao().getTracksUnderRootFlow(rootUri)

    /** Pauses playback after [minutes]; 0 cancels. The timer itself lives in PlaybackService. */
    fun setSleepTimer(minutes: Int) {
        PlaybackController.setSleepTimer(getApplication(), minutes)
    }
}
