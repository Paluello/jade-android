package me.paluello.jade.downloads

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.data.Download
import me.paluello.jade.data.Library
import me.paluello.jade.data.Track
import okhttp3.Call
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps songs on the device for offline listening.
 *
 * The database is the queue: what is asked for survives a relaunch. A WorkManager job brings the files down
 * with the app closed or the phone locked, waits for the network when it is gone, and picks up where it stopped.
 * Away from home the songs come through Jade-Server's bridge, open in this same process (see [route]).
 */
class DownloadManager(private val context: Context) {
    /** Download state per song ("queued", "done", "failed"), for badges and buttons. */
    var states by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    /** Songs currently transferring, with their progress (0..1). */
    var progress by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    var downloadedBytes by mutableStateOf(0L)
        private set
    /** Songs finished in the current batch (since the queue was last empty). */
    private var batchDone by mutableStateOf(0)

    val activeCount: Int get() = states.values.count { it == Download.QUEUED }
    val doneCount: Int get() = states.values.count { it == Download.DONE }
    val failedCount: Int get() = states.values.count { it == Download.FAILED }

    /** Share of the current batch that is done, counting partial songs. */
    val overallProgress: Double
        get() {
            val active = activeCount
            if (active == 0) return 1.0
            return ((batchDone + progress.values.sum()) / (batchDone + active)).coerceAtMost(1.0)
        }

    /** Songs were asked for: their covers must be on the device too. */
    var onDownload: () -> Unit = {}

    internal var library: Library? = null
        private set
    /** Where to download from right now; null when Jellyfin can't be reached any way: the queue waits. */
    @Volatile
    internal var session: JellyfinSession? = null
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observers: List<Job> = emptyList()
    private var files: Map<String, String> = emptyMap()
    internal val calls = ConcurrentHashMap<String, Call>()

    val folder: File get() = File(context.filesDir, "downloads").apply { mkdirs() }

    /** Called once signed in. */
    fun start(library: Library, session: JellyfinSession) {
        this.library = library
        // Signed in from away: nothing to download from until the bridge is open (see `route`).
        this.session = session.takeIf { !it.homeIsUnknown }
        observers.forEach { it.cancel() }
        observers = listOf(
            scope.launch {
                library.dao.observeDownloadStates().collect { rows ->
                    val map = rows.associate { it.trackId to it.state }
                    if (map.values.none { it == Download.QUEUED }) batchDone = 0
                    states = map
                }
            },
            scope.launch { library.dao.observeDownloadedBytes().collect { downloadedBytes = it } },
            scope.launch { library.dao.observeDownloadedFiles().collect { list -> files = list.associate { it.trackId to it.fileName } } },
        )
        kick()
    }

    /**
     * The way to Jellyfin: the home session, or the one through Jade-Server's bridge. When it changes, what is
     * coming down the old way starts again on the new one, without waiting for the job's next retry.
     */
    fun route(session: JellyfinSession?) {
        if (library == null || this.session == session) return
        this.session = session
        restart()
    }

    /** The finished file of a song, or null. */
    suspend fun localFile(trackId: String): File? {
        val name = files[trackId] ?: library?.dao?.downloadedFileName(trackId) ?: return null
        val file = File(folder, name)
        return if (withContext(Dispatchers.IO) { file.exists() }) file else null
    }

    enum class CollectionState { NONE, DOWNLOADING, DONE }

    fun state(tracks: List<Track>): CollectionState {
        if (tracks.isEmpty()) return CollectionState.NONE
        val values = tracks.map { states[it.id] }
        if (values.all { it == Download.DONE }) return CollectionState.DONE
        if (values.any { it == Download.QUEUED }) return CollectionState.DOWNLOADING
        return CollectionState.NONE
    }

    fun download(tracks: List<Track>) {
        val library = library ?: return
        val ids = tracks.map { it.id }
        scope.launch {
            runCatching { library.enqueueDownloads(ids) }
            onDownload()
            kick()
        }
    }

    fun remove(tracks: List<Track>) {
        val library = library ?: return
        val ids = tracks.map { it.id }
        ids.forEach { calls.remove(it)?.cancel() }
        scope.launch {
            val names = runCatching { library.removeDownloads(ids) }.getOrDefault(emptyList())
            deleteFiles(names)
        }
    }

    suspend fun removeAll() {
        val library = library ?: return
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        calls.values.forEach { it.cancel() }
        calls.clear()
        runCatching { library.removeAllDownloads() }
        // Gigabytes of files: delete them off the main thread so the app never freezes.
        withContext(Dispatchers.IO) { folder.deleteRecursively(); folder.mkdirs() }
    }

    fun retryFailed() {
        val library = library ?: return
        scope.launch {
            runCatching { library.dao.retryFailedDownloads() }
            kick()
        }
    }

    /** Signing out: stop everything and delete the files (they belong to that account). */
    suspend fun reset() {
        observers.forEach { it.cancel() }
        removeAll()
        states = emptyMap()
        progress = emptyMap()
        downloadedBytes = 0
        library = null
        session = null
    }

    private val prefs = context.getSharedPreferences("jade.settings", Context.MODE_PRIVATE)

    /** "Scarica solo con Wi-Fi": downloads wait for a network that isn't mobile data. */
    var wifiOnly: Boolean
        get() = prefs.getBoolean(WIFI_ONLY_KEY, false)
        set(value) {
            prefs.edit().putBoolean(WIFI_ONLY_KEY, value).apply()
            if (library != null) restart()
        }

    /** Makes sure the download job runs if anything is queued. */
    fun kick() {
        if (library != null) enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun restart() {
        enqueue(ExistingWorkPolicy.REPLACE)
        // The job being replaced may be waiting on the network: let go of its transfers.
        calls.values.forEach { it.cancel() }
    }

    private fun enqueue(policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
    }

    private fun deleteFiles(names: List<String>) {
        scope.launch(Dispatchers.IO) { names.forEach { File(folder, it).delete() } }
    }

    // region Worker callbacks

    internal fun didProgress(trackId: String, fraction: Double) {
        scope.launch { progress = progress + (trackId to fraction) }
    }

    internal fun didFinish(trackId: String, success: Boolean) {
        scope.launch {
            progress = progress - trackId
            if (success) batchDone = if (activeCount == 0) 0 else batchDone + 1
        }
    }

    // endregion

    companion object {
        const val WORK_NAME = "jade.downloads"
        const val WIFI_ONLY_KEY = "jade.downloads.wifiOnly"
    }
}
