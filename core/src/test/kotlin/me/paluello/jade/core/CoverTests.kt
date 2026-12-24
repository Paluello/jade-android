package me.paluello.jade.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import me.paluello.jade.core.covers.CoverLoader
import me.paluello.jade.core.covers.CoverRef
import me.paluello.jade.core.covers.CoverSize
import me.paluello.jade.core.covers.CoverStore
import me.paluello.jade.core.http.HttpRequest
import me.paluello.jade.core.http.HttpResponse
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.http.TransportException
import me.paluello.jade.core.jellyfin.JellyfinSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

private class ImageTransport(val answer: (String) -> Pair<Int, ByteArray> = { 200 to "jpg".encodeToByteArray() }) : HttpTransport {
    val urls = CopyOnWriteArrayList<String>()
    override suspend fun send(request: HttpRequest): HttpResponse {
        urls += request.url
        delay(20)
        val (status, body) = answer(request.url)
        return HttpResponse(status, body)
    }
}

class CoverTests {
    @get:Rule val temporary = TemporaryFolder()
    private val folder: File get() = File(temporary.root, "covers")
    private val files: List<String> get() = folder.list().orEmpty().sorted()

    private fun session(address: String) = JellyfinSession(address, "s", "u", "n", "t")
    private fun ref(id: String, tag: String? = "x") = CoverRef(id, tag)
    private val one = byteArrayOf(1)

    @Test fun sizesRoundUp() {
        assertEquals(CoverSize.SMALL, CoverSize.of(120))
        assertEquals(CoverSize.SMALL, CoverSize.of(400))
        assertEquals(CoverSize.LARGE, CoverSize.of(600))
        assertEquals(CoverSize.LARGE, CoverSize.of(5000))
    }

    /** The bug: a cover seen at home was downloaded again (or missing offline) once the address changed. */
    @Test fun coverIsFoundWhenJellyfinsAddressChanges() = runBlocking {
        val transport = ImageTransport()
        CoverLoader(CoverStore(folder), transport).file(ref("a1"), CoverSize.SMALL, session("http://192.168.1.10:8096"))
        // Next launch, through the bridge.
        val file = CoverLoader(CoverStore(folder), transport).file(ref("a1"), CoverSize.SMALL, session("http://127.0.0.1:50123"))
        assertEquals("jpg", file.readText())
        assertEquals(1, transport.urls.size)
    }

    @Test fun rowsWithoutTagUseTheAlbumsCover() {
        val store = CoverStore(folder)
        store.save(one, ref("a1"), CoverSize.SMALL)
        assertNotNull(store.file(ref("a1", null), CoverSize.SMALL))
        assertNull(store.file(ref("a2", null), CoverSize.SMALL))
    }

    @Test fun changedCoverReplacesTheOldOne() {
        val store = CoverStore(folder)
        store.save(one, ref("a1", "old"), CoverSize.SMALL)
        assertNull(store.file(ref("a1", "new"), CoverSize.SMALL))
        assertNotNull("the old one shows until the new one is here", store.closestFile(ref("a1", "new"), CoverSize.SMALL))
        store.save(byteArrayOf(2, 3), ref("a1", "new"), CoverSize.SMALL)
        assertEquals(listOf("a1_400_new"), files)
        assertEquals(2L, store.bytes)
    }

    @Test fun closestFilePrefersTheCurrentCoverThenALargerSize() {
        val store = CoverStore(folder)
        store.save(one, ref("a1"), CoverSize.SMALL)
        assertEquals("a1_400_x", store.closestFile(ref("a1"), CoverSize.LARGE)?.name)
        store.save(one, ref("a1", "old"), CoverSize.LARGE)
        assertEquals("a1_400_x", store.closestFile(ref("a1"), CoverSize.LARGE)?.name)
        store.save(one, ref("a1"), CoverSize.LARGE)
        assertEquals("a1_1200_x", store.closestFile(ref("a1"), CoverSize.LARGE)?.name)
    }

    @Test fun pruneAndRemoveAll() {
        val store = CoverStore(folder)
        for (id in listOf("a1", "a2")) store.save(one, ref(id), CoverSize.SMALL)
        store.prune(listOf(ref("a2", "y")))
        assertEquals(listOf("a2_400_x"), files)
        store.removeAll()
        assertEquals(emptyList<String>(), files)
        assertEquals(0L, store.bytes)
    }

    @Test fun halfWrittenFilesAreThrownAway() {
        folder.mkdirs()
        File(folder, "a1_400_x.part").writeBytes(one)
        File(folder, "a2_400_x").writeBytes(one)
        val store = CoverStore(folder)
        assertNull(store.closestFile(ref("a1"), CoverSize.SMALL))
        assertNotNull(store.file(ref("a2"), CoverSize.SMALL))
        assertEquals(listOf("a2_400_x"), files)
    }

    @Test fun manyViewsAskOnce() = runBlocking {
        val transport = ImageTransport()
        val loader = CoverLoader(CoverStore(folder), transport)
        (1..10).map { async(Dispatchers.Default) { loader.file(ref("a1"), CoverSize.SMALL, session("http://h")) } }.awaitAll()
        assertEquals(1, transport.urls.size)
    }

    @Test fun anotherWayDoesNotWaitForTheOneThatHangs() = runBlocking {
        val transport = ImageTransport()
        val loader = CoverLoader(CoverStore(folder), transport)
        listOf("http://home", "http://bridge").map { async { loader.file(ref("a1"), CoverSize.SMALL, session(it)) } }.awaitAll()
        assertEquals(setOf("home", "bridge"), transport.urls.map { URI(it).host }.toSet())
        assertEquals(listOf("a1_400_x"), files)
    }

    @Test fun errorPagesAreNotKept() = runBlocking {
        val loader = CoverLoader(CoverStore(folder), ImageTransport { 404 to "no".encodeToByteArray() })
        assertTrue(runCatching { loader.file(ref("a1"), CoverSize.SMALL, session("http://h")) }.isFailure)
        assertEquals(emptyList<String>(), files)
    }

    @Test fun keepDownloadsOnlyWhatIsMissingAndGoesPastMissingImages() = runBlocking {
        val transport = ImageTransport { if ("a3" in it) 404 to ByteArray(0) else 200 to one }
        val store = CoverStore(folder)
        store.save(one, ref("a1"), CoverSize.SMALL)
        CoverLoader(store, transport).keep((1..8).map { ref("a$it") }, CoverSize.SMALL) { session("http://h") }
        assertEquals(7, transport.urls.size)
        assertEquals(7, files.size)
    }

    @Test fun keepGivesUpWhenJellyfinIsGone() = runBlocking {
        val transport = ImageTransport { throw TransportException("refused") }
        CoverLoader(CoverStore(folder), transport).keep((1..100).map { ref("a$it") }, CoverSize.SMALL) { session("http://h") }
        assertTrue("${transport.urls.size}", transport.urls.size < 10)
    }

    @Test fun keepStopsWithoutASession() = runBlocking {
        val transport = ImageTransport()
        CoverLoader(CoverStore(folder), transport).keep(listOf(ref("a1")), CoverSize.SMALL) { null }
        assertEquals(0, transport.urls.size)
    }

    @Test fun resetLeavesNothingBehind() = runBlocking {
        val transport = ImageTransport()
        val loader = CoverLoader(CoverStore(folder), transport)
        val pending = async { runCatching { loader.file(ref("a1"), CoverSize.SMALL, session("http://h")) } }
        while (transport.urls.isEmpty()) yield()
        loader.reset()
        assertTrue("whoever was waiting gets an error, not a cancellation of its own", pending.await().isFailure)
        assertEquals(emptyList<String>(), files)
    }
}
