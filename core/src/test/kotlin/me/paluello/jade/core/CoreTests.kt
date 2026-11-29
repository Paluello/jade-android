package me.paluello.jade.core

import kotlinx.coroutines.test.runTest
import me.paluello.jade.core.http.HttpResponse
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.jellyfin.JellyfinError
import me.paluello.jade.core.jellyfin.Lyrics
import me.paluello.jade.core.jellyfin.ServerAddress
import me.paluello.jade.core.logic.DownloadNaming
import me.paluello.jade.core.logic.Format
import me.paluello.jade.core.logic.PlayQueue
import me.paluello.jade.core.logic.PlayRules
import me.paluello.jade.core.logic.SearchFold
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.JadeServerError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ServerAddressTests {
    @Test fun hostWithoutSchemeTriesHttpsThenHttp() =
        assertEquals(listOf("https://music.casa.it", "http://music.casa.it"), ServerAddress.candidates("music.casa.it"))

    @Test fun trailingSlashAndPathAreNormalized() =
        assertEquals(listOf("https://casa.it/jellyfin"), ServerAddress.candidates("https://casa.it/jellyfin/"))

    @Test fun ipWithPortWithoutScheme() =
        assertEquals(listOf("https://192.168.1.5:8096", "http://192.168.1.5:8096"), ServerAddress.candidates("192.168.1.5:8096"))

    @Test fun blankInputThrows() {
        try { ServerAddress.candidates("  "); fail() } catch (e: JellyfinError) { assertEquals(JellyfinError.InvalidAddress, e) }
    }

    @Test fun surroundingWhitespaceIsIgnored() =
        assertEquals(listOf("http://nas.local:8096"), ServerAddress.candidates("  http://nas.local:8096  "))

    @Test fun browserUrlWithWebAndFragment() =
        assertEquals(listOf("http://192.168.1.5:8096"), ServerAddress.candidates("http://192.168.1.5:8096/web/#/home.html"))

    @Test fun browserUrlUnderReverseProxyPath() =
        assertEquals(listOf("https://casa.it/jellyfin"), ServerAddress.candidates("https://casa.it/jellyfin/web/index.html?x=1"))
}

class PlayQueueTests {
    private val q = PlayQueue(listOf("a", "b", "c", "d"), 1)

    @Test fun insertNextGoesRightAfterCurrent() = assertEquals(listOf("a", "b", "x", "c", "d"), q.insertNext(listOf("x")).items)
    @Test fun appendGoesAtTheEnd() = assertEquals(listOf("a", "b", "c", "d", "x"), q.append(listOf("x")).items)
    @Test fun removingBeforeCurrentKeepsTheSong() {
        val r = q.remove(0)
        assertEquals("b", r.current)
        assertEquals(listOf("b", "c", "d"), r.items)
    }
    @Test fun currentCannotBeRemoved() = assertEquals(q, q.remove(1))
    @Test fun moveUpcoming() = assertEquals(listOf("a", "b", "d", "c"), q.moveUpcoming(1, 0).items)
    @Test fun emptyQueueStartsAtFirst() = assertEquals(PlayQueue(listOf("x"), 0), PlayQueue<String>().insertNext(listOf("x")))
}

class RulesTests {
    @Test fun shortListenIsNotCounted() = assertFalse(PlayRules.isCounted(29.0, 60.0))
    @Test fun halfASongCounts() = assertTrue(PlayRules.isCounted(31.0, 60.0))
    @Test fun fourMinutesCountForLongSongs() = assertTrue(PlayRules.isCounted(240.0, 1200.0))
    @Test fun aSongThatEndsIsNotASkip() = assertFalse(PlayRules.isSkip(5.0, endedByUser = false))
    @Test fun movingOnEarlyIsASkip() = assertTrue(PlayRules.isSkip(5.0, endedByUser = true))
    @Test fun foldRemovesAccentsAndCase() = assertEquals("perche l'amore", SearchFold.fold("Perché L’amore"))
    @Test fun duration() = assertEquals("3:05", Format.duration(185.0))
    @Test fun songs() { assertEquals("1 brano", Format.songs(1)); assertEquals("2 brani", Format.songs(2)) }
    @Test fun downloadNameUsesServerExtension() = assertEquals("abc.flac", DownloadNaming.fileName("abc", "Song.FLAC", "mp3"))
    @Test fun downloadNameFallsBackToContainer() = assertEquals("abc.m4a", DownloadNaming.fileName("abc", null, "mov,mp4,m4a"))
    @Test fun contentDisposition() = assertEquals("a b.mp3", DownloadNaming.fromContentDisposition("attachment; filename*=UTF-8''a%20b.mp3"))
}

class LyricsTests {
    private val lyrics = Lyrics(listOf(Lyrics.Line("one", 1.0), Lyrics.Line("two", 5.0), Lyrics.Line("three", 9.0)), isSynced = true)

    @Test fun beforeFirstLine() = assertNull(lyrics.activeLine(0.5))
    @Test fun middleLine() = assertEquals(1, lyrics.activeLine(6.0))
    @Test fun unsyncedHasNoActiveLine() = assertNull(lyrics.copy(isSynced = false).activeLine(6.0))
}

class JadeServerClientTests {
    private fun transport(status: Int, body: String) = HttpTransport { HttpResponse(status, body.encodeToByteArray(), emptyMap()) }

    @Test fun healthIsDecoded() = runTest {
        val client = JadeServerClient("http://nas:8484", transport = transport(200, """{"name":"Jade-Server","version":"1.2.0","jellyfin":"ok","slskd":"down"}"""))
        val health = client.health()
        assertEquals("1.2.0", health.version)
        assertTrue(health.jellyfinOk)
        assertFalse(health.slskdOk)
    }

    @Test fun unauthorizedIsMapped() = runTest {
        val client = JadeServerClient("http://nas:8484", "t", transport(401, """{"error":{"code":"invalid_token","message":"no"}}"""))
        try { client.summary(); fail() } catch (e: JadeServerError) { assertEquals(JadeServerError.Unauthorized, e) }
    }

    @Test fun guessesUseTheJellyfinHost() =
        assertTrue(JadeServerClient.guesses("http://192.168.1.5:8096").contains("http://192.168.1.5:8484"))
}
