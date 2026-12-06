package com.resonix.player.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.coroutineContext

private const val TAG = "Updates"

/** Where the updater is, for the screens to show. */
sealed interface UpdateState {
    /** Nothing asked yet (or an automatic check that found nothing). */
    data object Idle : UpdateState

    data object Checking : UpdateState

    data class UpToDate(val versionName: String) : UpdateState

    /** A newer release exists. [asset] is the APK for this phone, or null when the release has none for it. */
    data class Available(val release: ReleaseInfo, val asset: ReleaseAsset?) : UpdateState

    data class Downloading(val release: ReleaseInfo, val asset: ReleaseAsset, val bytes: Long, val total: Long) : UpdateState

    /** Downloaded, checked, waiting for the person to install it. */
    data class Ready(val release: ReleaseInfo, val file: File) : UpdateState

    /** Something went wrong. With a [release] and an [asset] the download can be tried again. */
    data class Failed(val message: String, val release: ReleaseInfo?, val asset: ReleaseAsset? = null) : UpdateState
}

/**
 * Finds out whether a newer Resonix has been released on GitHub, downloads the right APK for this phone, checks it, and
 * hands it to Android's installer.
 *
 *  - **Looking**: one request to `api.github.com/repos/<repo>/releases/latest` (what GitHub shows as "Latest"). Nothing
 *    about the person or the phone is sent except the app's name and version in the request header. Done when the
 *    person asks, and by itself at most once a day when the app opens (it can be switched off).
 *  - **Choosing**: a release has one APK per architecture; the one for the phone's own architecture is taken
 *    ([UpdateLogic.pickAsset]).
 *  - **Checking** what was downloaded: its SHA-256 against the release's `.sha256` file, and that it is this app, is
 *    newer and is signed with the same key as the installed one — otherwise Android would refuse it with a message that
 *    says nothing.
 *  - **Installing**: Android's own installer, through a content URI; the person confirms there. The first time Android
 *    asks to allow Resonix to install apps.
 */
object UpdateController {

    /** The repository releases are looked up in. */
    const val REPO = "aravindrejidev/Resonix"

    private const val PREFS = "resonix_updates"
    private const val KEY_AUTO = "auto_check"
    private const val KEY_SKIPPED = "skipped_tag"
    private const val KEY_LAST = "last_check_ms"
    private const val AUTO_INTERVAL_MS = 24L * 60 * 60 * 1000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var app: Context? = null
    private var prefs: SharedPreferences? = null
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Whether the window that offers the update is open. */
    private val _dialogOpen = MutableStateFlow(false)
    val dialogOpen: StateFlow<Boolean> = _dialogOpen.asStateFlow()

    private val _autoCheck = MutableStateFlow(true)
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    /** True after Android was asked to let Resonix install apps and the person has not come back with it allowed yet. */
    private val _waitingForPermission = MutableStateFlow(false)
    val waitingForPermission: StateFlow<Boolean> = _waitingForPermission.asStateFlow()

    /** Call once from the app's first screen; safe to call again. */
    fun attach(context: Context) {
        if (app != null) return
        val c = context.applicationContext
        app = c
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _autoCheck.value = p.getBoolean(KEY_AUTO, true)
        // Whatever an earlier run downloaded is either installed by now or will be downloaded again.
        File(c.cacheDir, "updates").deleteRecursively()
    }

    fun setAutoCheck(on: Boolean) {
        _autoCheck.value = on
        prefs?.edit()?.putBoolean(KEY_AUTO, on)?.apply()
    }

    /** At app start: looks for an update if that is switched on and the last look was more than a day ago. */
    fun maybeAutoCheck() {
        val p = prefs ?: return
        if (!_autoCheck.value) return
        if (System.currentTimeMillis() - p.getLong(KEY_LAST, 0L) < AUTO_INTERVAL_MS) return
        check(manual = false)
    }

    /**
     * Looks for a newer release. A manual look shows its outcome (checking…, up to date, failed) and opens the update
     * window when there is one; an automatic one stays silent unless it finds an update that was not skipped.
     */
    fun check(manual: Boolean) {
        val context = app ?: return
        when (_state.value) {
            is UpdateState.Checking, is UpdateState.Downloading -> return
            else -> Unit
        }
        if (manual) _state.value = UpdateState.Checking
        checkJob?.cancel()
        checkJob = scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetchLatest(context) } }
            prefs?.edit()?.putLong(KEY_LAST, System.currentTimeMillis())?.apply()
            result.onSuccess { release ->
                val current = currentVersionName(context)
                if (!UpdateLogic.isNewer(release.versionName, current)) {
                    _state.value = if (manual) UpdateState.UpToDate(current) else UpdateState.Idle
                } else {
                    val asset = UpdateLogic.pickAsset(release.assets, Build.SUPPORTED_ABIS.toList())
                    _state.value = UpdateState.Available(release, asset)
                    val skipped = prefs?.getString(KEY_SKIPPED, "") == release.tag
                    if (manual || !skipped) _dialogOpen.value = true
                }
            }.onFailure { e ->
                if (e is CancellationException) return@onFailure
                Log.w(TAG, "Update check failed", e)
                _state.value = if (manual) UpdateState.Failed(describe(e), null) else UpdateState.Idle
            }
        }
    }

    /** Downloads the APK of the available release (or tries again after a failure). */
    fun download() {
        val context = app ?: return
        val (release, asset) = when (val s = _state.value) {
            is UpdateState.Available -> s.release to s.asset
            is UpdateState.Failed -> s.release to s.asset
            else -> return
        }
        if (release == null || asset == null) return
        downloadJob?.cancel()
        downloadJob = scope.launch {
            _state.value = UpdateState.Downloading(release, asset, 0L, asset.size)
            val result = withContext(Dispatchers.IO) { runCatching { downloadAndCheck(context, release, asset) } }
            result.onSuccess { file ->
                _state.value = UpdateState.Ready(release, file)
                _dialogOpen.value = true
            }.onFailure { e ->
                if (e is CancellationException || (e is HttpDownloader.DownloadException && e.message == "Cancelled")) {
                    _state.value = UpdateState.Available(release, asset)
                } else {
                    Log.w(TAG, "Update download failed", e)
                    _state.value = UpdateState.Failed(describe(e), release, asset)
                    _dialogOpen.value = true
                }
            }
        }
    }

    /** Stops a download in progress; the update stays on offer. */
    fun cancelDownload() {
        val s = _state.value as? UpdateState.Downloading ?: return
        downloadJob?.cancel()
        _state.value = UpdateState.Available(s.release, s.asset)
    }

    /** Hands the downloaded APK to Android's installer; first asks Android to let Resonix install apps if it has not. */
    fun install() {
        val context = app ?: return
        val ready = _state.value as? UpdateState.Ready ?: return
        if (!context.packageManager.canRequestPackageInstalls()) {
            _waitingForPermission.value = true
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.w(TAG, "No settings page for installing apps", e)
            }
            return
        }
        _waitingForPermission.value = false
        try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", ready.file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not open the installer", e)
            _state.value = UpdateState.Failed("Android's installer could not be opened.", ready.release, null)
        }
    }

    /** Opens the release's page in a browser. */
    fun openReleasePage(pageUrl: String) {
        val context = app ?: return
        val url = pageUrl.ifBlank { "https://github.com/$REPO/releases/latest" }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w(TAG, "No browser", e)
        }
    }

    /** "Not this one": no automatic window for this release again (a manual check still shows it). */
    fun skip() {
        val s = _state.value
        if (s is UpdateState.Available) prefs?.edit()?.putString(KEY_SKIPPED, s.release.tag)?.apply()
        _dialogOpen.value = false
    }

    fun closeDialog() {
        _dialogOpen.value = false
    }

    fun openDialog() {
        _dialogOpen.value = true
    }

    // ───────────────────────────── the work ─────────────────────────────

    private fun downloader(context: Context) =
        HttpDownloader("Resonix/${currentVersionName(context)} (+https://github.com/$REPO)")

    private fun fetchLatest(context: Context): ReleaseInfo {
        val json = downloader(context).getText("https://api.github.com/repos/$REPO/releases/latest")
        return UpdateLogic.parseRelease(json) ?: throw IOException("GitHub's answer has no release in it")
    }

    private suspend fun downloadAndCheck(context: Context, release: ReleaseInfo, asset: ReleaseAsset): File {
        val job = coroutineContext[Job]
        val dir = File(context.cacheDir, "updates")
        dir.deleteRecursively()
        dir.mkdirs()
        val dest = File(dir, asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val http = downloader(context)

        val hash = http.download(
            url = asset.url,
            dest = dest,
            onProgress = { done, total ->
                // (not after the person has cancelled: the download notices that only at its next block)
                if (job?.isActive != false) {
                    _state.value = UpdateState.Downloading(release, asset, done, if (total > 0) total else asset.size)
                }
            },
            isActive = { job?.isActive != false },
        )

        try {
            // The release's own checksum, when it has one.
            val sums = UpdateLogic.checksumFor(release.assets, asset)
            if (sums != null) {
                val expected = UpdateLogic.parseChecksum(http.getText(sums.url, maxBytes = 4096, accept = "text/plain"))
                if (expected != null && expected != hash) throw IOException("The downloaded file does not match its checksum")
            }
            checkPackage(context, dest)
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
        return dest
    }

    /** Is this file a newer Resonix signed with the same key as the installed one? Throws a readable message if not. */
    @Suppress("DEPRECATION")
    private fun checkPackage(context: Context, file: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IOException("The downloaded file is not a valid app")
        if (archive.packageName != context.packageName) throw IOException("The downloaded file is a different app")

        val installed = pm.getPackageInfo(context.packageName, flags)
        val newCode = codeOf(archive)
        val oldCode = codeOf(installed)
        if (newCode <= oldCode) {
            throw IOException("This release is not newer than the installed one (version code $newCode, installed $oldCode)")
        }

        val a = signersOf(archive)
        val b = signersOf(installed)
        if (a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).isEmpty()) {
            throw IOException(
                "This update is signed with a different key than the installed app, so Android would refuse it. " +
                    "Uninstall Resonix and install this version once (the app's settings are lost).",
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun codeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signersOf(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures?.map { it.toCharsString() }?.toSet().orEmpty()
    }

    private fun currentVersionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0"

    private fun describe(e: Throwable): String = when (e) {
        is UnknownHostException -> "Could not reach GitHub. Check the internet connection."
        is SocketTimeoutException -> "GitHub did not answer in time. Try again."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
    }
}
