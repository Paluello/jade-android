package me.paluello.jade.covers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.paluello.jade.core.covers.CoverLoader
import me.paluello.jade.core.covers.CoverRef
import me.paluello.jade.core.covers.CoverSize
import me.paluello.jade.core.covers.CoverStore
import me.paluello.jade.core.http.OkHttpTransport
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.data.Library
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The covers on this phone ([CoverStore]), for the screens, the lock screen and the guests of a Jam.
 *
 * The small ones come down for the whole library, on Wi-Fi, after it has been read. The large ones come with
 * the downloaded albums, or the first time a page shows them.
 *
 * [session] is the way to Jellyfin right now, null when signed out or offline. [mayFill] says whether covers
 * nobody is looking at may come down now (Wi-Fi).
 */
class CoverLibrary(
    context: Context,
    private val scope: CoroutineScope,
    private val session: () -> JellyfinSession?,
    private val mayFill: () -> Boolean,
) {
    val store = CoverStore(File(context.noBackupFilesDir, "covers"))
    private val loader = CoverLoader(store, OkHttpTransport())
    private var fillJob: Job? = null

    init {
        // Reads what is there before a screen needs it.
        scope.launch(Dispatchers.IO) { store.bytes }
    }

    /** What is on the device now, even if smaller or older than asked. */
    fun closest(ref: CoverRef, pixels: Int): File? = store.closestFile(ref, CoverSize.of(pixels))

    /** The right cover: from the device, else from Jellyfin (and then it stays on the device). */
    suspend fun file(ref: CoverRef, pixels: Int): File? {
        val size = CoverSize.of(pixels)
        store.file(ref, size)?.let { return it }
        val way = session() ?: return null
        return try {
            loader.file(ref, size, way)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** The best there is when Jellyfin can't be reached. */
    suspend fun best(ref: CoverRef, pixels: Int): File? = file(ref, pixels) ?: closest(ref, pixels)

    /** The best cover as a JPEG no wider than [pixels]: small enough for a guest's lock screen. */
    suspend fun jpeg(ref: CoverRef, pixels: Int): ByteArray? {
        val file = best(ref, pixels) ?: return null
        return withContext(Dispatchers.IO) {
            val image = BitmapFactory.decodeFile(file.path) ?: return@withContext null
            val scale = pixels.toFloat() / maxOf(image.width, image.height)
            val small = if (scale >= 1) image
            else Bitmap.createScaledBitmap(image, (image.width * scale).toInt().coerceAtLeast(1), (image.height * scale).toInt().coerceAtLeast(1), true)
            ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
    }

    // region Keeping them on the device

    /**
     * Brings down what is missing: small covers for the library, large ones for the downloaded albums.
     * [synced]: the library was just read to the end, so covers of what is no longer in it can go.
     */
    fun fill(library: Library, synced: Boolean) {
        if (fillJob?.isActive == true) return
        val way = suspend { withContext(Dispatchers.Main) { if (mayFill()) session() else null } }
        fillJob = launchQuietly {
            val refs = library.dao.albumCovers() + library.dao.playlistCovers() + library.dao.artistCovers()
            if (synced) store.prune(refs)
            loader.keep(library.dao.downloadedCovers(), CoverSize.LARGE, way)
            loader.keep(refs, CoverSize.SMALL, way)
        }
    }

    /** Songs were just asked for: their covers come along at once, both sizes. [allowed] is the downloads' own rule. */
    fun keepDownloaded(library: Library, allowed: () -> Boolean) {
        val way = suspend { withContext(Dispatchers.Main) { if (allowed()) session() else null } }
        launchQuietly {
            val refs = library.dao.downloadedCovers()
            loader.keep(refs, CoverSize.LARGE, way)
            loader.keep(refs, CoverSize.SMALL, way)
        }
    }

    /** Covers are never worth a crash: what goes wrong is tried again after the next sync. */
    private fun launchQuietly(work: suspend () -> Unit): Job = scope.launch(Dispatchers.IO) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    // endregion

    /** Signing out. */
    suspend fun reset() {
        fillJob?.cancelAndJoin()
        withContext(Dispatchers.IO) { loader.reset() }
    }
}
