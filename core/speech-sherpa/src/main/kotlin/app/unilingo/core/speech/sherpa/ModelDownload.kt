package app.unilingo.core.speech.sherpa

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.Log
import app.unilingo.core.domain.VoicePackFailure
import app.unilingo.core.domain.VoicePackStatus
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Fetches the files of one [model] from [baseUrl] and keeps them in the folder [name].
 *
 * The address contains the version (a commit), so the files cannot change under us. Android's DownloadManager
 * fetches them, so a download resumes after a lost connection and goes on while the app is closed.
 */
internal class ModelDownload(
    private val context: Context,
    private val scope: CoroutineScope,
    private val baseUrl: String,
    private val model: ModelFiles,
    name: String,
    temporaryName: String
) {
    // DownloadManager can only write to the app's folder on shared storage, which other apps cannot
    // open. The files stay there: moving 650 MB elsewhere would need the space twice.
    private val storage: File? by lazy { context.getExternalFilesDir("voice") }

    /** Where the model is once [status] is Installed. */
    val directory by lazy { File(storage ?: context.noBackupFilesDir, name) }
    private val downloads by lazy { File(storage ?: context.noBackupFilesDir, temporaryName) }

    private val manager = context.getSystemService(DownloadManager::class.java)
    private val current = MutableStateFlow<VoicePackStatus?>(null)
    private val mutex = Mutex()
    private var work: Job? = null

    val status: Flow<VoicePackStatus> = current.filterNotNull()

    init {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                if (directory.isDirectory && !model.haveRightSize(directory)) directory.deleteRecursively()
                when {
                    directory.isDirectory -> current.value = VoicePackStatus.Installed
                    rows().isNotEmpty() -> follow()
                    else -> current.value = VoicePackStatus.NotInstalled
                }
            }
        }
    }

    suspend fun download(allowMetered: Boolean) = change {
        if (directory.isDirectory) {
            current.value = VoicePackStatus.Installed
            return@change
        }
        clear()
        if (storage == null) {
            current.value = VoicePackStatus.Failed(VoicePackFailure.Storage)
            return@change
        }
        try {
            model.files.forEach { file ->
                manager.enqueue(
                    DownloadManager.Request(Uri.parse(baseUrl + file.name))
                        .setTitle(context.getString(R.string.voice_download_title))
                        .setDestinationUri(Uri.fromFile(File(downloads, file.name)))
                        .setAllowedOverMetered(allowMetered)
                        .setAllowedOverRoaming(false)
                )
            }
            current.value = VoicePackStatus.Downloading(0, waiting = false)
            follow()
        } catch (e: RuntimeException) {
            // The system's download service is switched off, or cannot write there.
            Log.w(TAG, "not started: $e")
            clear()
            current.value = VoicePackStatus.Failed(VoicePackFailure.Download)
        }
    }

    suspend fun cancel() = change {
        clear()
        current.value = if (directory.isDirectory) VoicePackStatus.Installed else VoicePackStatus.NotInstalled
    }

    suspend fun remove() = change {
        clear()
        directory.deleteRecursively()
        current.value = VoicePackStatus.NotInstalled
    }

    /** One change at a time, never alongside a running installation, and not cut short when a screen closes. */
    private suspend fun change(block: suspend () -> Unit) = scope.launch(Dispatchers.IO) {
        mutex.withLock {
            work?.cancelAndJoin()
            block()
        }
    }.join()

    private fun follow() {
        work = scope.launch(Dispatchers.IO) {
            while (true) {
                val rows = rows()
                val failed = rows.firstOrNull { it.status == DownloadManager.STATUS_FAILED }
                when {
                    rows.size < model.files.size -> {
                        // Cancelled from the system's notification or download list.
                        clear()
                        current.value = VoicePackStatus.NotInstalled
                        return@launch
                    }
                    failed != null -> {
                        Log.w(TAG, "download failed, reason ${failed.reason}")
                        clear()
                        val full = failed.reason == DownloadManager.ERROR_INSUFFICIENT_SPACE
                        current.value = VoicePackStatus.Failed(if (full) VoicePackFailure.Storage else VoicePackFailure.Download)
                        return@launch
                    }
                    rows.all { it.status == DownloadManager.STATUS_SUCCESSFUL } -> return@launch install { ensureActive() }
                    else -> current.value = VoicePackStatus.Downloading(
                        rows.sumOf { it.bytes },
                        waiting = rows.none { it.status == DownloadManager.STATUS_RUNNING } && rows.any { it.status == DownloadManager.STATUS_PAUSED }
                    )
                }
                delay(POLL_MS)
            }
        }
    }

    private fun install(checkActive: () -> Unit) {
        current.value = VoicePackStatus.Checking
        val installed = try {
            model.install(downloads, directory, checkActive)
        } catch (e: IOException) {
            Log.w(TAG, "not installed: $e")
            false
        }
        clear()
        current.value = if (installed) VoicePackStatus.Installed else VoicePackStatus.Failed(VoicePackFailure.Damaged)
    }

    /** Removes the downloads, finished or not. */
    private fun clear() {
        rows().forEach { manager.remove(it.id) }
        downloads.deleteRecursively()
    }

    private class Row(val id: Long, val status: Int, val reason: Int, val bytes: Long)

    /** ML Kit downloads its models through the same service, so rows are told apart by address. */
    private fun rows(): List<Row> = manager.query(DownloadManager.Query())?.use { c ->
        buildList {
            while (c.moveToNext()) {
                if (!c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)).startsWith(baseUrl)) continue
                add(
                    Row(
                        id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)),
                        status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                        reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                        bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0)
                    )
                )
            }
        }
    }.orEmpty()

    private companion object {
        const val TAG = "VoicePack"
        const val POLL_MS = 1_000L
    }
}
