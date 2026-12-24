package me.paluello.jade.core.covers

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import me.paluello.jade.core.http.HttpRequest
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.core.jellyfin.JellyfinUrls
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Jellyfin answered, but it has no such image. */
class CoverNotAvailable : IOException("no cover")

/** Gets covers from Jellyfin into the [CoverStore], asking once for each even when many views want it. */
class CoverLoader(val store: CoverStore, private val transport: HttpTransport) {
    /** The address counts too: asking again another way must not wait for one that doesn't answer. */
    private data class Job(val ref: CoverRef, val size: CoverSize, val server: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = mutableMapOf<Job, Deferred<File>>()

    /** The cover on the device, downloaded first if it is not there. Goes on even if who asked has left. */
    suspend fun file(ref: CoverRef, size: CoverSize, session: JellyfinSession): File {
        store.file(ref, size)?.let { return it }
        val job = Job(ref, size, session.baseUrl)
        val task = synchronized(running) {
            running[job]?.takeIf { it.isActive } ?: scope.async { download(ref, size, session) }.also { running[job] = it }
        }
        try {
            return task.await()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            // Not who asked: the download was stopped by [reset].
            throw IOException("stopped", e)
        } finally {
            synchronized(running) { if (running[job] === task && !task.isActive) running.remove(job) }
        }
    }

    private suspend fun download(ref: CoverRef, size: CoverSize, session: JellyfinSession): File {
        val response = transport.send(HttpRequest("GET", JellyfinUrls.image(session, ref.itemId, ref.tag, size.pixels), timeoutSeconds = 30))
        if (response.status != 200 || response.body.isEmpty()) throw CoverNotAvailable()
        currentCoroutineContext().ensureActive()
        return store.save(response.body, ref, size)
    }

    /**
     * Brings down the covers that are missing, a few at a time. [session] is asked again before each one: null stops
     * (signed out, Wi-Fi left), and a new way to Jellyfin is followed. Gives up when Jellyfin stops answering.
     */
    suspend fun keep(refs: List<CoverRef>, size: CoverSize, session: suspend () -> JellyfinSession?) = coroutineScope {
        val missing = refs.filter { store.file(it, size) == null }
        val next = AtomicInteger()
        val failuresInARow = AtomicInteger()
        val stopped = AtomicBoolean()
        repeat(3) {
            launch {
                while (!stopped.get()) {
                    val ref = missing.getOrNull(next.getAndIncrement()) ?: break
                    val way = session()
                    if (way == null) {
                        stopped.set(true)
                        break
                    }
                    try {
                        file(ref, size, way)
                        failuresInARow.set(0)
                    } catch (_: CoverNotAvailable) {
                        // Jellyfin answered: only this image is missing.
                        failuresInARow.set(0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (failuresInARow.incrementAndGet() >= 5) stopped.set(true)
                    }
                }
            }
        }
    }

    /** Signing out: nothing still on its way may land in the store. */
    suspend fun reset() {
        val tasks = synchronized(running) { running.values.toList().also { running.clear() } }
        tasks.forEach { it.cancel() }
        tasks.joinAll()
        store.removeAll()
    }
}
