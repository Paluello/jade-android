package me.paluello.jade.core

import kotlinx.coroutines.test.runTest
import me.paluello.jade.core.http.HttpResponse
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.jellyfin.ClientIdentity
import me.paluello.jade.core.jellyfin.ItemKind
import me.paluello.jade.core.jellyfin.JellyfinClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.time.Instant

class ItemsTests {
    private val urls = mutableListOf<String>()
    private val client = JellyfinClient("https://casa.it", ClientIdentity("test", "d", "1"), HttpTransport {
        urls += URLDecoder.decode(it.url, "UTF-8")
        HttpResponse(200, """{"Items":[],"TotalRecordCount":0,"StartIndex":0}""".encodeToByteArray(), emptyMap())
    }, "tok")

    /** Jellyfin 10.9 and 10.10 answer 500 to `MinDateLastSaved`: the sync has to use the other name. */
    @Test fun changesAreAskedWithTheDateFilterThatWorksEverywhere() = runTest {
        for (kind in listOf(ItemKind.ARTIST, ItemKind.ALBUM, ItemKind.TRACK)) {
            client.items("u1", kind, 0, 500, Instant.ofEpochSecond(1_700_000_000))
        }
        assertEquals(3, urls.size)
        for (url in urls) {
            assertTrue(url, url.contains("MinDateLastSavedForUser=2023-11-14T22:13:20"))
            assertFalse(url, url.contains("MinDateLastSaved="))
        }
    }

    @Test fun aFullReadHasNoDateFilter() = runTest {
        client.items("u1", ItemKind.ALBUM, 0, 500, null)
        assertFalse(urls.single(), urls.single().contains("MinDateLastSaved"))
    }
}
