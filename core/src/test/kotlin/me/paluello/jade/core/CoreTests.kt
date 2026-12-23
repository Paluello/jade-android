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
import me.paluello.jade.core.server.DemoServerTransport
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.JadeServerError
import me.paluello.jade.core.server.MixSeed
import me.paluello.jade.core.server.PlayUpload
import me.paluello.jade.core.server.SuggestionReason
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

class AwaySessionTests {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val away = me.paluello.jade.core.jellyfin.JellyfinSession("http://jellyfin.iroh", "s", "u", "mattia", "t")

    @Test fun standInMeansHomeIsUnknown() {
        assertTrue(away.homeIsUnknown)
        assertFalse(away.copy(baseUrl = "http://192.168.1.5:8096").homeIsUnknown)
    }

    @Test fun savedSessionKeepsTheStandIn() {
        val saved = json.encodeToString(me.paluello.jade.core.jellyfin.JellyfinSession.serializer(), away)
        assertEquals(away, json.decodeFromString(me.paluello.jade.core.jellyfin.JellyfinSession.serializer(), saved))
    }

    @Test fun localAddressIsOptional() {
        fun info(text: String) = json.decodeFromString(me.paluello.jade.core.jellyfin.PublicServerInfo.serializer(), text)
        assertEquals("http://172.17.0.2:8096", info("""{"Id":"s","LocalAddress":"http://172.17.0.2:8096"}""").localAddress)
        assertNull(info("""{"Id":"s"}""").localAddress)
    }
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

class PlaybackFormatsTests {
    @Test fun flacPlaysDirectly() = assertTrue(me.paluello.jade.core.logic.PlaybackFormats.playsDirectly("flac"))
    @Test fun mp4FamilyPlaysDirectly() = assertTrue(me.paluello.jade.core.logic.PlaybackFormats.playsDirectly("mov,mp4,m4a"))
    @Test fun wmaIsConverted() = assertFalse(me.paluello.jade.core.logic.PlaybackFormats.playsDirectly("asf"))
    @Test fun unknownCountsAsDirect() = assertTrue(me.paluello.jade.core.logic.PlaybackFormats.playsDirectly(null))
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

    @Test fun alreadyInLibraryIsMapped() = runTest {
        val client = JadeServerClient("http://nas:8484", "t", transport(409, """{"error":{"code":"already_in_library","message":"x","album":{"name":"Capienza","artist":"Vento Basso","how":"name"}}}"""))
        try {
            client.requestAlbum("rg", null); fail()
        } catch (e: JadeServerError.AlreadyInLibrary) {
            assertEquals("Capienza", e.album.name)
            assertEquals("Ce l'hai già in libreria: Vento Basso – Capienza.", e.localized)
        }
    }

    @Test fun forceIsSent() = runTest {
        var sent = ""
        val client = JadeServerClient("http://nas:8484", "t", HttpTransport {
            sent = it.body?.decodeToString().orEmpty()
            HttpResponse(409, """{"error":{"code":"x","message":"y"}}""".encodeToByteArray(), emptyMap())
        })
        runCatching { client.requestAlbum("rg", "r", force = true) }
        assertTrue(sent.contains("\"force\":true"))
    }

    @Test fun demoServerAnswersCheckup() = runTest {
        val client = JadeServerClient(DemoServerTransport.link, DemoServerTransport())
        val checkup = client.libraryCheckup()
        assertEquals(2, checkup.duplicates.size)
        assertEquals(3, checkup.problemCount)
        assertTrue(checkup.duplicates[0].copies[0].recommended)
        assertEquals(5, client.requests().size)
        assertEquals("Capienza", client.request(41).title)
        assertEquals(6, client.forYou().tracks.size)
        assertEquals("Jade-Server", client.health().name)
        assertEquals(11, client.album("demo-rg-capacity").editions.first().tracks.size)
    }

    @Test fun demoServerAnswersMixes() = runTest {
        val client = JadeServerClient(DemoServerTransport.link, DemoServerTransport())
        val mixes = client.mixes()
        assertEquals(4, mixes.size)
        assertEquals("today", mixes[0].kind)
        assertEquals(true, mixes[0].featured)
        assertEquals("chill", mixes[0].mood)
        assertTrue(mixes.all { it.isReady })
        val today = client.mix("demo-mix-today")
        assertEquals("Lunedì sera", today.title)
        assertEquals(8, today.tracks.size)
        assertEquals("Tra i tuoi brani piaciuti", today.tracks[0].because.text)
        assertEquals("demo-mix-genre", client.refreshMix("demo-mix-genre").mix.id)
        val options = client.mixOptions()
        assertEquals(5, options.moods.size)
        assertEquals(listOf(30, 60, 120), options.minutes)
        val made = client.createMix("chill", MixSeed.Genre("cantautorato"), 60)
        assertEquals("custom", made.kind)
        client.deleteMix("demo-mix-custom")
    }

    @Test fun mixRequestsCarryLanguageTimeZoneAndSeed() = runTest {
        val urls = mutableListOf<String>()
        var body = ""
        val client = JadeServerClient("http://nas:8484", "t", HttpTransport {
            urls += it.url
            body = it.body?.decodeToString().orEmpty()
            HttpResponse(200, """{"id":"m 1","kind":"custom","tracks":[]}""".encodeToByteArray(), emptyMap())
        })
        client.createMix("energy", MixSeed.Artist("Vento Basso"), 30, zone = java.time.ZoneId.of("Europe/Rome"))
        assertTrue(urls.last().contains("lang=it") && urls.last().contains("tz=Europe%2FRome") && urls.last().contains("tzOffset="))
        assertTrue(body.contains("\"seed\":{\"kind\":\"artist\",\"value\":\"Vento Basso\"}"))
        assertTrue(body.contains("\"mood\":\"energy\"") && body.contains("\"minutes\":30"))
        client.mix("m 1")
        assertTrue(urls.last().contains("/mixes/m%201?"))
    }

    @Test fun playContextIsSent() = runTest {
        var body = ""
        val client = JadeServerClient("http://nas:8484", "t", HttpTransport {
            body = it.body?.decodeToString().orEmpty()
            HttpResponse(200, """{"accepted":2}""".encodeToByteArray(), emptyMap())
        })
        val at = java.time.Instant.parse("2026-12-21T20:00:00Z")
        client.sendPlays(listOf(PlayUpload("a", at, 200.0, 210.0, false, context = "mix:today"), PlayUpload("b", at, 200.0, 210.0, false)))
        assertTrue(body.contains("\"context\":\"mix:today\""))
        assertEquals(1, Regex("context").findAll(body).count())
    }

    @Test fun newReasonTexts() {
        assertEquals("Simile a Lampioni di Le Persiane", SuggestionReason("similar_track", artist = "Le Persiane", track = "Lampioni").text)
        assertEquals("Suona come Lampioni di Le Persiane", SuggestionReason("sounds_like", artist = "Le Persiane", track = "Lampioni").text)
        assertEquals("Lo ascolti spesso insieme a Lampioni", SuggestionReason("played_with", artist = "Le Persiane", track = "Lampioni").text)
        assertEquals("Altro di Vento Basso", SuggestionReason("more_from", artist = "Vento Basso").text)
        assertEquals("Lo ascolti spesso la sera", SuggestionReason("time_of_day", daypart = "evening").text)
        assertEquals("Per un momento tranquillo", SuggestionReason("mood", mood = "chill").text)
        assertEquals("Lo stai ascoltando di continuo", SuggestionReason("on_repeat").text)
        assertEquals("Dal tuo genere più ascoltato", SuggestionReason("top_genre", tag = "punk").text)
        assertNull(SuggestionReason("seed").text)
    }

    @Test fun guessesUseTheJellyfinHost() =
        assertTrue(JadeServerClient.guesses("http://192.168.1.5:8096").contains("http://192.168.1.5:8484"))
}
