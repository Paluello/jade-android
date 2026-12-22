package me.paluello.jade.downloads

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.paluello.jade.JadeApp
import me.paluello.jade.R
import me.paluello.jade.core.http.OkHttpTransport
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.JellyfinUrls
import me.paluello.jade.core.logic.DownloadNaming
import me.paluello.jade.data.Download
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Brings queued songs down, four at a time, until the queue is empty. Network trouble: try again later. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private class NetworkGone : Exception()

    private val client = OkHttpTransport.sharedClient.newBuilder()
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result {
        val manager = JadeApp.model.downloads
        val library = manager.library ?: return Result.success()
        var announced = false
        while (true) {
            // Read again at every turn: the way to Jellyfin may have changed (home, or through Jade-Server).
            val session = manager.session ?: return Result.success()
            val pending = library.dao.pendingDownloads()
            if (pending.isEmpty()) return Result.success()
            if (!announced) {
                announced = true
                // Long batches keep going with the app closed. Some phones refuse it from the background: then it just runs.
                runCatching { setForeground(foregroundInfo(pending.size)) }
            }
            try {
                for (group in pending.take(16).chunked(4)) {
                    coroutineScope {
                        group.map { row -> async { fetch(row, session, library, manager) } }.awaitAll()
                    }
                }
            } catch (e: NetworkGone) {
                return Result.retry()
            }
        }
    }

    private suspend fun fetch(row: Download, session: me.paluello.jade.core.jellyfin.JellyfinSession,
                              library: me.paluello.jade.data.Library, manager: DownloadManager) {
        val trackId = row.trackId
        val container = library.dao.track(trackId)?.container
        val call = client.newCall(Request.Builder().url(JellyfinUrls.download(session, trackId)).build())
        manager.calls[trackId] = call
        try {
            val result = withContext(Dispatchers.IO) {
                call.execute().use { response ->
                    if (!response.isSuccessful) return@withContext Outcome.Failed(tr("Il server ha risposto %s", response.code))
                    val body = response.body ?: return@withContext Outcome.Failed(tr("Risposta vuota"))
                    val suggested = DownloadNaming.fromContentDisposition(response.header("Content-Disposition"))
                    val name = DownloadNaming.fileName(trackId, suggested, container)
                    val total = body.contentLength()
                    val partial = File(manager.folder, "$name.part")
                    partial.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var written = 0L
                            var lastReport = 0L
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                written += read
                                if (total > 0 && written - lastReport > 256 * 1024) {
                                    lastReport = written
                                    manager.didProgress(trackId, written.toDouble() / total)
                                }
                            }
                        }
                    }
                    if (total > 0 && partial.length() != total) {
                        partial.delete()
                        throw IOException("incomplete")
                    }
                    val destination = File(manager.folder, name)
                    destination.delete()
                    if (!partial.renameTo(destination)) return@withContext Outcome.Failed(tr("Non riesco a salvare il file"))
                    Outcome.Done(name, destination.length())
                }
            }
            when (result) {
                is Outcome.Done -> {
                    // Removed while it was finishing: drop the file.
                    if (library.dao.download(trackId) == null) File(manager.folder, result.name).delete()
                    else library.dao.markDownloaded(trackId, result.name, result.bytes)
                    manager.didFinish(trackId, true)
                }
                is Outcome.Failed -> {
                    library.dao.markDownloadFailed(trackId, result.message)
                    manager.didFinish(trackId, false)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            manager.didFinish(trackId, false)
            // Cancelled from the app (removed): nothing to record. Otherwise the network went away: retry later.
            if (call.isCanceled() || library.dao.download(trackId) == null) return
            throw NetworkGone()
        } finally {
            manager.calls.remove(trackId)
        }
    }

    private sealed interface Outcome {
        data class Done(val name: String, val bytes: Long) : Outcome
        data class Failed(val message: String) : Outcome
    }

    private fun foregroundInfo(count: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, tr("Download"), NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr("Jade sta scaricando"))
            .setContentText(if (count == 1) tr("1 brano") else tr("%s brani", count))
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(1)

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 42
    }
}
