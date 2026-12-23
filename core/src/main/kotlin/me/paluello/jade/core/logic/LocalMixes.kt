package me.paluello.jade.core.logic

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import me.paluello.jade.core.i18n.tr

/**
 * A mix Jade makes by itself from the plays on the device and the library, for Home without Jade-Server
 * (or when the server is older than its mixes). Same for the whole day: it changes the next morning.
 * Same rules as the iPhone app.
 */
data class LocalMix<T>(
    val kind: Kind,
    val title: String,
    val subtitle: String,
    val description: String,
    val songs: List<Song<T>>,
) {
    enum class Kind(val raw: String) {
        /** Today's mix: what you play at this time of day, with liked songs around it. */
        DAILY("daily"),
        /** Your most played songs. */
        TOP("top"),
        /** Songs you played a lot and not lately. */
        REDISCOVER("rediscover"),
        /** Your liked songs, a different handful each day. */
        LIKED("liked"),
    }

    /** [reason] is one line under the song, in Italian like the rest of the app. */
    data class Song<T>(val track: T, val reason: String?)

    val id: String get() = "local-${kind.raw}"
}

/** A listened play (`counted`) on the device. */
data class MixPlay(val trackId: String, val playedAt: Instant)

/** When a mix changes and what it is called: the part of the day sets the title of today's mix. */
object MixCalendar {
    enum class DayPart { MORNING, AFTERNOON, EVENING, NIGHT }

    fun dayPart(hour: Int): DayPart = when (hour) {
        in 5 until 12 -> DayPart.MORNING
        in 12 until 18 -> DayPart.AFTERNOON
        in 18 until 23 -> DayPart.EVENING
        else -> DayPart.NIGHT
    }

    fun dayPart(at: Instant, zone: ZoneId): DayPart = dayPart(at.atZone(zone).hour)

    private val weekdays get() = mapOf(
        DayOfWeek.MONDAY to tr("Lunedì"), DayOfWeek.TUESDAY to tr("Martedì"), DayOfWeek.WEDNESDAY to tr("Mercoledì"),
        DayOfWeek.THURSDAY to tr("Giovedì"), DayOfWeek.FRIDAY to tr("Venerdì"), DayOfWeek.SATURDAY to tr("Sabato"), DayOfWeek.SUNDAY to tr("Domenica"),
    )

    /** "Lunedì sera", "Sabato mattina"… After midnight it is still the evening's day ("Venerdì notte"). */
    fun title(at: Instant, zone: ZoneId): String {
        val local = at.atZone(zone)
        val day = if (local.hour < 5) local.minusDays(1) else local
        val name = weekdays.getValue(day.dayOfWeek)
        return when (dayPart(local.hour)) {
            DayPart.MORNING -> tr("%s mattina", name)
            DayPart.AFTERNOON -> tr("%s pomeriggio", name)
            DayPart.EVENING -> tr("%s sera", name)
            DayPart.NIGHT -> tr("%s notte", name)
        }
    }

    /** The same number all day long (from 5 in the morning), different the next day: seeds the shuffles. */
    fun daySeed(at: Instant, zone: ZoneId): Long {
        val d = at.minus(Duration.ofHours(5)).atZone(zone)
        return (d.year * 10_000 + d.monthValue * 100 + d.dayOfMonth).toLong()
    }
}

/** A small random generator that gives the same sequence for the same seed (SplitMix64). */
class SeededRandom(seed: Long) : kotlin.random.Random() {
    private var state: Long = seed + -0x61c8864680b583ebL

    private fun next64(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    override fun nextBits(bitCount: Int): Int = (next64() ushr (64 - bitCount)).toInt()
}

object LocalMixes {
    private const val DAY = 86_400L

    /** The songs (ids) whose details [make] needs besides the most played: those listened in the last 90 days. */
    fun recentTrackIds(plays: List<MixPlay>, now: Instant): Set<String> {
        val since = now.minusSeconds(90 * DAY)
        return plays.filter { it.playedAt >= since }.mapTo(mutableSetOf()) { it.trackId }
    }

    /**
     * Home's mixes made on the device. Mixes without enough songs are left out; the order is Home's.
     * [plays] are all the listened plays; [known] the most played songs plus those of [recentTrackIds];
     * [liked] the liked songs. [id] and [playCount] read a song (Jellyfin's count of plays).
     */
    fun <T> make(
        plays: List<MixPlay>,
        known: List<T>,
        liked: List<T>,
        id: (T) -> String,
        playCount: (T) -> Int,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        size: Int = 30,
    ): List<LocalMix<T>> {
        val random = SeededRandom(MixCalendar.daySeed(now, zone))
        val since = now.minusSeconds(90 * DAY)
        val part = MixCalendar.dayPart(now, zone)
        val localCount = mutableMapOf<String, Int>()
        val atThisTime = mutableMapOf<String, Int>()
        val lastPlayed = mutableMapOf<String, Instant>()
        for (play in plays) {
            val last = lastPlayed[play.trackId]
            if (last == null || play.playedAt > last) lastPlayed[play.trackId] = play.playedAt
            if (play.playedAt < since) continue
            localCount.merge(play.trackId, 1, Int::plus)
            if (MixCalendar.dayPart(play.playedAt, zone) == part) atThisTime.merge(play.trackId, 1, Int::plus)
        }

        // Most played: Jade's plays of the last 3 months weigh more than Jellyfin's all-time count.
        val byId = LinkedHashMap<String, T>()
        for (track in known) byId.putIfAbsent(id(track), track)
        val score: (T) -> Int = { playCount(it) + 3 * (localCount[id(it)] ?: 0) }
        val top = byId.values.sortedWith(compareByDescending<T> { score(it) }.thenBy { id(it) })
        val mixes = mutableListOf<LocalMix<T>>()

        // Today's: what you play at this time of day, then your most played and liked ones, shuffled for today.
        val shuffledLiked = liked.distinctBy(id).sortedBy(id).shuffled(random)
        val partName = when (part) {
            MixCalendar.DayPart.MORNING -> tr("la mattina")
            MixCalendar.DayPart.AFTERNOON -> tr("il pomeriggio")
            MixCalendar.DayPart.EVENING -> tr("la sera")
            MixCalendar.DayPart.NIGHT -> tr("di notte")
        }
        val daily = mutableListOf<LocalMix.Song<T>>()
        val used = mutableSetOf<String>()
        val usual = atThisTime.keys.sortedWith(compareByDescending<String> { atThisTime.getValue(it) }.thenBy { it }).take(size / 2)
        for (trackId in usual) {
            val track = byId[trackId] ?: continue
            if (used.add(trackId)) daily += LocalMix.Song(track, tr("Lo ascolti spesso %s", partName))
        }
        for (track in shuffledLiked.take(size / 3)) if (used.add(id(track))) daily += LocalMix.Song(track, tr("Tra i tuoi brani piaciuti"))
        for (track in top.take(size * 2).shuffled(random)) {
            if (daily.size >= size) break
            if (used.add(id(track))) daily += LocalMix.Song(track, tr("Uno dei tuoi più ascoltati"))
        }
        if (daily.size >= 8) {
            mixes += LocalMix(LocalMix.Kind.DAILY, MixCalendar.title(now, zone), tr("Il tuo mix di oggi"),
                tr("Quello che ascolti di solito %s, con i tuoi preferiti intorno. Cambia ogni giorno.", partName), daily.shuffled(random))
        }

        val topSongs = top.take(size).map { LocalMix.Song(it, null) }
        if (topSongs.size >= 8) {
            mixes += LocalMix(LocalMix.Kind.TOP, tr("I più ascoltati"), tr("I brani che senti di più"),
                tr("I tuoi brani più ascoltati, dal primo in giù."), topSongs)
        }

        // Riscopri: played at least 3 times, never in the last 60 days.
        val cutoff = now.minusSeconds(60 * DAY)
        val forgotten = top.filter { score(it) >= 3 && (lastPlayed[id(it)]?.let { last -> last < cutoff } ?: true) }
        val rediscover = forgotten.take(size * 2).shuffled(random).take(size).map { track ->
            val last = lastPlayed[id(track)] ?: return@map LocalMix.Song(track, tr("Non lo ascolti da un po'"))
            val months = maxOf(2, (Duration.between(last, now).seconds / (30 * DAY)).toInt())
            LocalMix.Song(track, if (months >= 12) tr("Non lo ascolti da più di un anno") else tr("Non lo ascolti da %s mesi", months))
        }
        if (rediscover.size >= 8) {
            mixes += LocalMix(LocalMix.Kind.REDISCOVER, tr("Riscopri"), tr("Li amavi, non li senti da un po'"),
                tr("Brani che hai ascoltato tanto e poi lasciato lì."), rediscover)
        }

        val likedSongs = shuffledLiked.take(size).map { LocalMix.Song(it, null) }
        if (likedSongs.size >= 8) {
            mixes += LocalMix(LocalMix.Kind.LIKED, tr("Piaciuti"), tr("Un giro diverso ogni giorno"),
                tr("I tuoi brani piaciuti, mescolati in modo diverso ogni giorno."), likedSongs)
        }
        return mixes
    }
}
