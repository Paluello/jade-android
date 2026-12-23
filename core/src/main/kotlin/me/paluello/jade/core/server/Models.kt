package me.paluello.jade.core.server

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.OffsetDateTime
import me.paluello.jade.core.i18n.tr

/** `GET /api/v1/health`: answered without signing in, it is how the app recognises a Jade-Server. */
@Serializable
data class ServerHealth(
    val name: String = "",
    val version: String = "",
    val jellyfin: String = "",
    val slskd: String = "",
    /** Where the server looks for copies. Missing on servers before 1.1. */
    val sources: List<Source>? = null,
) {
    @Serializable
    data class Source(val id: String, val name: String, val ok: Boolean)

    val jellyfinOk: Boolean get() = jellyfin == "ok"
    val slskdOk: Boolean get() = slskd == "ok"
}

@Serializable
data class ServerUser(val id: String, val name: String, val isAdmin: Boolean = false)

/** A saved connection to Jade-Server. */
@Serializable
data class JadeServerLink(val baseUrl: String, val token: String, val user: ServerUser)

@Serializable
internal data class LoginResponse(val token: String, val user: ServerUser)

/** An album in the MusicBrainz catalog (a "release group"). */
@Serializable
data class CatalogAlbum(
    val id: String,
    val title: String,
    val artist: String = "",
    val artistId: String? = null,
    val year: Int? = null,
    val type: String? = null,
    val secondaryTypes: List<String>? = null,
    val coverUrl: String? = null,
    val inLibrary: Boolean? = null,
    val requestId: Int? = null,
    val requestState: String? = null,
) {
    val isRequested: Boolean get() = requestId != null
    /** "Album", "EP · Live", ... */
    val kind: String get() = (listOfNotNull(type) + (secondaryTypes ?: emptyList())).joinToString(" · ")
}

@Serializable
data class CatalogArtist(
    val id: String,
    val name: String,
    val disambiguation: String? = null,
    val country: String? = null,
    val imageUrl: String? = null,
)

@Serializable
data class CatalogTrack(
    val disc: Int = 1,
    val position: Int = 0,
    val title: String = "",
    val lengthMs: Int? = null,
    val artist: String? = null,
) {
    val durationSeconds: Double? get() = lengthMs?.let { it / 1000.0 }
}

@Serializable
data class Edition(
    val id: String,
    val title: String = "",
    val date: String? = null,
    val country: String? = null,
    val status: String? = null,
    val disambiguation: String? = null,
    val formats: List<String>? = null,
    val trackCount: Int = 0,
    val tracks: List<CatalogTrack> = emptyList(),
) {
    /** "2024 · GB · CD · 11 brani" */
    val summary: String
        get() {
            val parts = mutableListOf<String>()
            if (date != null && date.length >= 4) parts += date.take(4)
            if (country != null) parts += country
            if (!formats.isNullOrEmpty()) parts += formats.joinToString("+")
            parts += tr("%s brani", trackCount)
            if (disambiguation != null) parts += disambiguation
            return parts.joinToString(" · ")
        }
}

@Serializable
data class CatalogAlbumDetail(
    val id: String,
    val title: String,
    val artist: String = "",
    val year: Int? = null,
    val coverUrl: String? = null,
    val editions: List<Edition> = emptyList(),
    val defaultEditionId: String? = null,
    val inLibrary: Boolean? = null,
    val requestId: Int? = null,
) {
    val defaultEdition: Edition? get() = editions.firstOrNull { it.id == defaultEditionId } ?: editions.firstOrNull()
}

@Serializable
data class CatalogArtistDetail(
    val id: String,
    val name: String,
    val imageUrl: String? = null,
    val albums: List<CatalogAlbum> = emptyList(),
)

@Serializable internal data class SearchAlbumsResponse(val albums: List<CatalogAlbum> = emptyList())
@Serializable internal data class SearchArtistsResponse(val artists: List<CatalogArtist> = emptyList())
@Serializable internal data class SearchTracksResponse(val tracks: List<CatalogSong> = emptyList())

/** A song from the catalog, with the album it comes from (the one to request). */
@Serializable
data class CatalogSong(
    val id: String,
    val title: String,
    val artist: String = "",
    val lengthMs: Int? = null,
    val album: CatalogAlbum,
) {
    val durationSeconds: Double? get() = lengthMs?.let { it / 1000.0 }
}

/** One copy of the album found in one of the server's sources. */
@Serializable
data class RequestCandidate(
    val id: Int,
    val source: String? = null,
    val sourceName: String? = null,
    val username: String = "",
    val folder: String = "",
    val format: String = "",
    val trackCount: Int = 0,
    val sizeBytes: Long = 0,
    val score: Double = 0.0,
    val autoOk: Boolean = false,
    val status: String = "",
    /** Why the server dropped this copy (Jade-Server 1.3+): peer_offline, peer_rejected, peer_queue_too_long, ... */
    val problem: String? = null,
    val problemDetail: String? = null,
    val freeSlot: Boolean? = null,
    val queueLength: Int? = null,
) {
    /** Where the copy comes from, in one short line. */
    val origin: String
        get() {
            val name = sourceName ?: tr("Server")
            return if (username.isEmpty()) name else "$name · $username"
        }
}

@Serializable
data class RequestChecks(
    val tracksMatch: Boolean? = null,
    val durationsOk: Boolean? = null,
    val tagged: Boolean? = null,
    val cover: Boolean? = null,
    val jellyfinRefreshed: Boolean? = null,
)

@Serializable
data class AlbumRequest(
    val id: Int,
    val user: Owner = Owner(""),
    val state: String,
    val releaseGroupId: String = "",
    val releaseId: String = "",
    val artist: String = "",
    val title: String = "",
    val year: Int? = null,
    val trackCount: Int = 0,
    val coverUrl: String? = null,
    val stepDetail: String? = null,
    val progress: Double? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val checks: RequestChecks? = null,
    val rejectReason: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val finishedAt: String? = null,
    val source: RequestCandidate? = null,
    val candidates: List<RequestCandidate>? = null,
    val tracks: List<CatalogTrack>? = null,
    /** Jade-Server 1.3+: what it waits for, every copy found (with why it was dropped), and its story. */
    val wait: RequestWait? = null,
    val attempts: Int? = null,
    val copies: List<RequestCandidate>? = null,
    val events: List<RequestEvent>? = null,
) {
    @Serializable
    data class Owner(val id: String, val name: String? = null)

    enum class State(val raw: String) {
        QUEUED("queued"), SEARCHING("searching"), DOWNLOADING("downloading"), VERIFYING("verifying"),
        IMPORTING("importing"), REFRESHING("refreshing"), NEEDS_PICK("needs_pick"),
        AWAITING_APPROVAL("awaiting_approval"), APPROVED("approved"), REJECTED("rejected"),
        FAILED("failed"), CANCELLED("cancelled"), UNKNOWN("unknown"),
    }

    val status: State get() = State.entries.firstOrNull { it.raw == state } ?: State.UNKNOWN

    /** The server is still working on it. */
    val isWorking: Boolean
        get() = status in setOf(State.QUEUED, State.SEARCHING, State.DOWNLOADING, State.VERIFYING, State.IMPORTING, State.REFRESHING)

    val finishedDate: Instant? get() = (finishedAt ?: updatedAt)?.let(::parseDate)

    companion object {
        fun parseDate(string: String): Instant? = try {
            OffsetDateTime.parse(string).toInstant()
        } catch (e: Exception) {
            try { Instant.parse(string) } catch (e: Exception) { null }
        }
    }
}

/** What a request waits for (Jade-Server 1.3+): another user's queue, or a service that is down. */
@Serializable
data class RequestWait(
    val kind: String,
    val username: String? = null,
    val place: Int? = null,
    val service: String? = null,
    val since: String? = null,
    val giveUpAt: String? = null,
) {
    val isRemoteQueue: Boolean get() = kind == "remote_queue"
    val isService: Boolean get() = kind == "service"
    val giveUpDate: Instant? get() = giveUpAt?.let(AlbumRequest::parseDate)
}

/** One line of a request's story. `data` holds plain values (names, numbers, codes) as text. */
@Serializable(with = RequestEventSerializer::class)
data class RequestEvent(val at: String? = null, val kind: String, val data: Map<String, String> = emptyMap()) {
    val date: Instant? get() = at?.let(AlbumRequest::parseDate)
}

internal object RequestEventSerializer : kotlinx.serialization.KSerializer<RequestEvent> {
    override val descriptor = kotlinx.serialization.descriptors.buildClassSerialDescriptor("RequestEvent")
    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): RequestEvent {
        val obj = (decoder as kotlinx.serialization.json.JsonDecoder).decodeJsonElement() as kotlinx.serialization.json.JsonObject
        fun text(e: kotlinx.serialization.json.JsonElement?): String? =
            (e as? kotlinx.serialization.json.JsonPrimitive)?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.content
        val data = (obj["data"] as? kotlinx.serialization.json.JsonObject)?.mapNotNull { (k, v) -> text(v)?.let { k to it } }?.toMap() ?: emptyMap()
        return RequestEvent(text(obj["at"]), text(obj["kind"]) ?: "", data)
    }
    override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: RequestEvent) =
        throw UnsupportedOperationException()
}

/** Whether Soulseek, Jellyfin and the disk work right now (`GET /status`, Jade-Server 1.3+). */
@Serializable
data class ServerStatus(val soulseek: Soulseek, val jellyfin: Jellyfin, val disk: Disk) {
    @Serializable data class Soulseek(val enabled: Boolean = false, val reachable: Boolean = true, val loggedIn: Boolean = true)
    @Serializable data class Jellyfin(val reachable: Boolean = true)
    @Serializable data class Disk(val freeBytes: Long? = null)

    /** One sentence for the bar on top of Requests, or null when everything works. */
    val problem: String?
        get() = when {
            soulseek.enabled && !soulseek.reachable -> tr("slskd non risponde. Le richieste aspettano che torni.")
            soulseek.enabled && !soulseek.loggedIn -> tr("Soulseek non è collegato. Le richieste aspettano che torni.")
            !jellyfin.reachable -> tr("Jellyfin non risponde: gli album arrivati non si vedono ancora.")
            disk.freeBytes != null && disk.freeBytes < 2_000_000_000 -> tr("Sul server restano meno di 2 GB liberi.")
            else -> null
        }
}

@Serializable internal data class RequestList(val requests: List<AlbumRequest> = emptyList())

@Serializable
data class CreateRequestResponse(val created: Boolean = false, val request: AlbumRequest)

@Serializable
data class RequestSummary(
    val awaitingApproval: Int = 0,
    val needsPick: Int = 0,
    val active: Int = 0,
    val failed: Int = 0,
) {
    /** Requests waiting for the person: the yellow number on the Requests tile. */
    val needsYou: Int get() = awaitingApproval + needsPick
}

@Serializable
internal data class ApiErrorBody(val error: Detail) {
    @Serializable
    data class Detail(val code: String, val message: String = "", val album: OwnedAlbum? = null)
}

/** One play sent to Jade-Server: which song, when, for how long, and whether it was skipped. */
data class PlayUpload(
    val trackId: String,
    val startedAt: Instant,
    val secondsPlayed: Double,
    val durationSeconds: Double?,
    val skipped: Boolean,
    val source: String = "jade-android",
    /** Where it was played from: "mix:<id>", nothing for the library. Older servers ignore it. */
    val context: String? = null,
)

@Serializable internal data class PlaysAccepted(val accepted: Int = 0)

/** Why a song is suggested, as the server says it. [text] turns it into a short Italian sentence. */
@Serializable
data class SuggestionReason(
    val kind: String = "",
    val artist: String? = null,
    val tag: String? = null,
    val months: Int? = null,
    val relation: String? = null,
    /** `similar_track`, `sounds_like`, `played_with`: the song it is close to. */
    val track: String? = null,
    /** `time_of_day`: morning, afternoon, evening or night. */
    val daypart: String? = null,
    /** `mood`: chill, energy, focus, melancholy or party. */
    val mood: String? = null,
) {
    /** One line under the song. Null when there is nothing worth saying (the song a radio starts from). */
    val text: String?
        get() = when (kind) {
            "favorite" -> tr("Tra i tuoi brani piaciuti")
            "top" -> artist?.let { tr("Ascolti spesso %s", it) } ?: tr("Lo ascolti spesso")
            "similar" -> artist?.let { tr("Chi ascolta %s ascolta anche questo", it) }
            "related" -> artist?.let {
                when (relation) {
                    "member of band", "subgroup", "is person" -> tr("Legato a %s", it)
                    "collaboration" -> tr("Ha collaborato con %s", it)
                    else -> tr("Collegato a %s", it)
                }
            }
            "tags" -> if (artist != null && tag != null) tr("Come %s: %s", artist, tag) else artist?.let { tr("Simile a %s", it) }
            "genre" -> tag?.let { tr("Perché ascolti %s", it) }
            "rediscover" -> when {
                months == null -> tr("Non lo ascolti da un po'")
                months >= 12 -> tr("Non lo ascolti da più di un anno")
                else -> tr("Non lo ascolti da %s mesi", months)
            }
            "similar_track" -> if (track != null && artist != null) tr("Simile a %s di %s", track, artist) else track?.let { tr("Simile a %s", it) }
            "sounds_like" -> if (track != null && artist != null) tr("Suona come %s di %s", track, artist) else track?.let { tr("Suona come %s", it) }
            "played_with" -> track?.let { tr("Lo ascolti spesso insieme a %s", it) }
            "more_from" -> artist?.let { tr("Altro di %s", it) }
            "time_of_day" -> when (daypart) {
                "morning" -> tr("Lo ascolti spesso la mattina")
                "afternoon" -> tr("Lo ascolti spesso il pomeriggio")
                "evening" -> tr("Lo ascolti spesso la sera")
                "night" -> tr("Lo ascolti spesso di notte")
                else -> null
            }
            "mood" -> mood?.let(::moodName)?.let { tr("Per un momento %s", it) }
            "on_repeat" -> tr("Lo stai ascoltando di continuo")
            "top_genre" -> tr("Dal tuo genere più ascoltato")
            else -> null
        }

    companion object {
        /** Mood keys of Jade-Server's mixes, as the app says them. */
        fun moodName(key: String): String? = when (key) {
            "chill" -> tr("tranquillo")
            "energy" -> tr("carico")
            "focus" -> tr("per concentrarsi")
            "melancholy" -> tr("malinconico")
            "party" -> tr("da festa")
            else -> null
        }
    }
}

@Serializable
data class SuggestedTrack(
    val trackId: String,
    val name: String = "",
    val artist: String = "",
    val albumId: String? = null,
    val because: SuggestionReason = SuggestionReason(),
)

@Serializable
data class SuggestionList(val status: String = "ok", val tracks: List<SuggestedTrack> = emptyList()) {
    /** "learning" when there aren't enough plays yet. */
    val isLearning: Boolean get() = status == "learning"
}

/** `GET /library/health`: how much of the library is linked to MusicBrainz. */
@Serializable
data class LibraryHealth(
    val tracks: Int = 0,
    val linked: Linked = Linked(),
    val artists: Artists = Artists(),
    val unlinkedAlbums: List<UnlinkedAlbum> = emptyList(),
    val indexedAt: String? = null,
    val indexing: Boolean = false,
) {
    @Serializable data class Linked(val recording: Int = 0, val artist: Int = 0, val releaseGroup: Int = 0)
    @Serializable data class Artists(val total: Int = 0, val profiled: Int = 0)
    @Serializable data class UnlinkedAlbum(val album: String = "", val albumArtist: String = "", val tracks: Int = 0)

    /** Share of songs whose artist is linked, from 0 to 1. */
    val linkedShare: Double get() = if (tracks == 0) 0.0 else linked.artist.toDouble() / tracks
}

/** `GET /plays/summary`: the plays the server has received from the apps. */
@Serializable
data class PlaysSummary(
    val total: Int = 0,
    val counted: Int = 0,
    val skipped: Int = 0,
    val countedLast24h: Int = 0,
    val lastPlayedAt: String? = null,
)

/** "Non mi interessa": something the person doesn't want suggested again. */
@Serializable
data class HiddenSuggestion(val kind: String, val key: String, val label: String = "") {
    val id: String get() = "$kind:$key"
}

@Serializable internal data class HiddenList(val items: List<HiddenSuggestion> = emptyList())

/** An album the server found in the library, and how: "musicbrainz" (same id), "name" or "folder". */
@Serializable
data class OwnedAlbum(val name: String, val artist: String, val how: String = "", val albumId: String? = null)

/** `GET /library/checkup`: albums in the library more than once, Jade imports that lost songs, stuck requests. */
@Serializable
data class LibraryCheckup(
    val duplicates: List<DuplicateAlbum> = emptyList(),
    val damaged: List<DamagedAlbum> = emptyList(),
    val stuck: List<StuckRequest> = emptyList(),
    /** False until the library index has run once with this server version. */
    val pathsKnown: Boolean = true,
    val indexedAt: String? = null,
    val indexing: Boolean = false,
    val trashDays: Int = 30,
) {
    val problemCount: Int get() = duplicates.size + damaged.size + stuck.size
}

@Serializable
data class DuplicateAlbum(
    val artist: String,
    val title: String,
    /** "musicbrainz" when the copies share a MusicBrainz id, "name" when only the names match. */
    val reason: String = "name",
    /** Best copy first: the one the server recommends keeping. */
    val copies: List<DuplicateCopy> = emptyList(),
) {
    val id: String get() = copies.joinToString("|") { it.id ?: it.albumId ?: it.name }
}

@Serializable
data class DuplicateCopy(
    /** The folder, relative to the music folder; null when the server can't find it on disk. */
    val id: String? = null,
    val name: String,
    val artist: String = "",
    val albumId: String? = null,
    val tracks: Int = 0,
    val formats: List<String> = emptyList(),
    val sizeBytes: Long = 0,
    val recommended: Boolean = false,
    val addedByJade: JadeImport? = null,
    val canMove: Boolean = false,
) {
    @Serializable
    data class JadeImport(val requestId: Int, val at: String? = null)
}

@Serializable
data class DamagedAlbum(
    /** "incomplete" (songs missing) or "missing" (the folder is gone). */
    val kind: String,
    val requestId: Int,
    val artist: String,
    val title: String,
    val expected: Int = 0,
    val found: Int = 0,
) {
    val id: Int get() = requestId
}

@Serializable
data class StuckRequest(val requestId: Int, val artist: String, val title: String, val state: String, val since: String) {
    val id: Int get() = requestId
}

@Serializable
data class MovedCopy(val folder: String, val batch: String)

@Serializable
internal data class MovedCopies(val moved: List<MovedCopy> = emptyList())

/** A copy moved to the server's trash from the checkup: it can go back until [daysLeft] reaches 0. */
@Serializable
data class TrashItem(val batch: String, val folder: String, val movedAt: String? = null, val daysLeft: Int = 0) {
    val id: String get() = "$batch/$folder"
}

@Serializable
internal data class TrashList(val items: List<TrashItem> = emptyList())

// region Lyrics

/** What Jade-Server found out about a song's lyrics (`GET /lyrics/tracks/{id}`, server 1.4 and later). */
@Serializable
data class LyricsReport(
    /** ok, added, improved, replaced, doubtful, missing, instrumental, unchecked */
    val status: String = "",
    /** Why the lyrics look wrong: too_long, other_length, other_title, other_artist, differs, instrumental, listeners. */
    val reasons: List<String> = emptyList(),
) {
    /** Kept, but probably another song's (or another version's): the app shows a warning. */
    val isDoubtful: Boolean get() = status == "doubtful"

    /** One sentence on why, for the warning. */
    val explanation: String
        get() = when {
            "instrumental" in reasons -> tr("Per l'archivio dei testi questo brano è strumentale.")
            "too_long" in reasons || "other_length" in reasons -> tr("Il testo sembra di un'altra versione: non torna con la durata del brano.")
            "other_title" in reasons || "other_artist" in reasons -> tr("Il file del testo dice un altro titolo o un altro artista.")
            "listeners" in reasons -> tr("Chi l'ha aperto l'ha chiuso subito, e non c'è una versione migliore.")
            else -> tr("Jade-Server non è sicuro che sia il testo giusto.")
        }
}

/** Songs whose lyrics the server added or replaced since the last time the app asked. */
@Serializable
data class LyricsChanges(val trackIds: List<String> = emptyList(), val until: String)

@Serializable internal data class SignalRecorded(val recorded: Boolean = false)

// endregion
/** A mix in Home: today's mix, your taste, the week, a genre's top songs, one you made. */
@Serializable
data class MixSummary(
    val id: String,
    /** today, taste, weekly, on-repeat, rediscover, genre-top, custom… Unknown kinds are shown like any other mix. */
    val kind: String = "",
    val title: String = "",
    val subtitle: String? = null,
    /** One line on why the mix exists. */
    val description: String? = null,
    /** A stable key (chill, energy, focus, melancholy, party…) the app turns into a colour. */
    val mood: String? = null,
    /** "ok", "learning" or "empty", as for the suggestions. */
    val status: String? = null,
    val trackCount: Int? = null,
    /** Up to 4 Jellyfin song ids, for the covers on the card. */
    val coverTrackIds: List<String>? = null,
    val featured: Boolean? = null,
    val updatedAt: String? = null,
    val expiresAt: String? = null,
) {
    val isReady: Boolean get() = status == null || status == "ok"
}

@Serializable
data class MixList(val generatedAt: String? = null, val mixes: List<MixSummary> = emptyList())

/** `GET /mixes/{id}`: the mix with its songs, each with the reason it was picked (same object, plus `tracks`). */
@Serializable
data class MixDetail(
    val id: String,
    val kind: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val description: String? = null,
    val mood: String? = null,
    val status: String? = null,
    val trackCount: Int? = null,
    val coverTrackIds: List<String>? = null,
    val featured: Boolean? = null,
    val updatedAt: String? = null,
    val expiresAt: String? = null,
    val tracks: List<SuggestedTrack> = emptyList(),
) {
    val mix: MixSummary
        get() = MixSummary(id, kind, title, subtitle, description, mood, status, trackCount, coverTrackIds, featured, updatedAt, expiresAt)
}

/** `GET /mixes/options`: what "Crea un mix" can ask for. */
@Serializable
data class MixOptions(
    val moods: List<Mood> = emptyList(),
    val genres: List<Genre> = emptyList(),
    val minutes: List<Int> = emptyList(),
) {
    @Serializable data class Mood(val key: String, val name: String = "")
    @Serializable data class Genre(val key: String, val name: String = "", val trackCount: Int? = null)
}

/** Where "Crea un mix" starts from: a genre (its key), an artist (by name) or your most played songs. */
sealed interface MixSeed {
    data class Genre(val key: String) : MixSeed
    data class Artist(val name: String) : MixSeed
    data object Top : MixSeed

    val kind: String get() = when (this) { is Genre -> "genre"; is Artist -> "artist"; Top -> "top" }
    val value: String get() = when (this) { is Genre -> key; is Artist -> name; Top -> "" }
}
