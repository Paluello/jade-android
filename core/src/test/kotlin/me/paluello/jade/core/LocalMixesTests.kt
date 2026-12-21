package me.paluello.jade.core

import me.paluello.jade.core.logic.LocalMix
import me.paluello.jade.core.logic.LocalMixes
import me.paluello.jade.core.logic.MixCalendar
import me.paluello.jade.core.logic.MixPlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class LocalMixesTests {
    private val zone = ZoneId.of("Europe/Rome")
    private fun date(day: Int, hour: Int): Instant = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant()

    private data class Song(val id: String, val playCount: Int, val isFavorite: Boolean)

    private fun library(songs: Int = 40) = (0 until songs).map { Song("t$it", if (it < 20) 20 - it else 0, it % 3 == 0) }

    private fun mixes(lib: List<Song>, plays: List<MixPlay>, now: Instant): List<LocalMix<Song>> {
        val recent = LocalMixes.recentTrackIds(plays, now)
        val known = lib.filter { it.playCount > 0 }.sortedByDescending { it.playCount }.take(300) + lib.filter { it.id in recent }
        return LocalMixes.make(plays, known, lib.filter { it.isFavorite }, { it.id }, { it.playCount }, now, zone)
    }

    @Test fun titlesFollowTheDay() {
        assertEquals("Lunedì sera", MixCalendar.title(date(21, 21), zone))
        assertEquals("Martedì mattina", MixCalendar.title(date(22, 8), zone))
        assertEquals("Lunedì notte", MixCalendar.title(date(22, 2), zone))
        assertEquals(MixCalendar.daySeed(date(21, 10), zone), MixCalendar.daySeed(date(22, 3), zone))
        assertNotEquals(MixCalendar.daySeed(date(21, 10), zone), MixCalendar.daySeed(date(22, 10), zone))
    }

    @Test fun dailyMixStartsFromWhatYouPlayAtThisTime() {
        val lib = library()
        // t30 and t31 are played only in the evening, t32 only in the morning.
        val plays = (1..6).flatMap { listOf(MixPlay("t30", date(it, 21)), MixPlay("t31", date(it, 20)), MixPlay("t32", date(it, 9))) }
        val daily = mixes(lib, plays, date(21, 21)).first()
        assertEquals(LocalMix.Kind.DAILY, daily.kind)
        assertEquals("Lunedì sera", daily.title)
        val ids = daily.songs.map { it.track.id }
        assertTrue("t30" in ids && "t31" in ids)
        assertEquals("Lo ascolti spesso la sera", daily.songs.first { it.track.id == "t30" }.reason)
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.size <= 30)

        // Same day, same mix; the next day it changes.
        assertEquals(ids, mixes(lib, plays, date(21, 22)).first().songs.map { it.track.id })
        assertNotEquals(ids, mixes(lib, plays, date(22, 21)).first().songs.map { it.track.id })
    }

    @Test fun topRediscoverAndLiked() {
        val lib = library()
        // t0 was played recently: it is not one to rediscover.
        val result = mixes(lib, listOf(MixPlay("t0", date(20, 12))), date(21, 21))
        val top = result.first { it.kind == LocalMix.Kind.TOP }
        assertEquals("t0", top.songs.first().track.id)
        val rediscover = result.first { it.kind == LocalMix.Kind.REDISCOVER }
        assertFalse(rediscover.songs.any { it.track.id == "t0" })
        assertTrue(rediscover.songs.all { it.track.playCount >= 3 })
        assertTrue(result.first { it.kind == LocalMix.Kind.LIKED }.songs.all { it.track.isFavorite })
    }

    @Test fun smallLibraryMakesNoEmptyMixes() = assertTrue(mixes(library(4), emptyList(), date(21, 21)).isEmpty())
}
