package me.paluello.jade.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.withTransaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.paluello.jade.core.logic.LocalMix
import me.paluello.jade.core.logic.LocalMixes
import me.paluello.jade.core.logic.MixPlay
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import me.paluello.jade.core.jellyfin.Lyrics
import me.paluello.jade.core.logic.ArtistNameKey
import me.paluello.jade.core.logic.PlayRules
import me.paluello.jade.core.logic.SearchFold
import java.time.Instant

@Database(
    entities = [Artist::class, Album::class, AlbumArtist::class, Track::class, Playlist::class, PlaylistItem::class,
        Download::class, Play::class, Lyric::class, SyncState::class, SyncSeen::class, SyncTotal::class, Meta::class],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class JadeDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}

private val lyricJson = Json { ignoreUnknownKeys = true }
private val lineListSerializer = ListSerializer(Lyrics.Line.serializer())

/** The local copy of the Jellyfin library, with the bits of logic that span several queries. */
/** 0.3.0: plays remember where they were played from (a mix), for Jade-Server. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE play ADD COLUMN context TEXT")
    }
}

class Library(val db: JadeDatabase) {
    val dao: LibraryDao = db.dao()

    suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction(block)

    // region Ownership

    /**
     * Ties the local library to one account (`serverId/userId`). If another account filled it,
     * everything is erased first, so a person never sees someone else's library.
     */
    suspend fun claim(owner: String) = transaction {
        if (dao.owner() != owner) {
            eraseAll()
            dao.saveMeta(Meta("owner", owner))
        }
    }

    suspend fun eraseLibrary() = transaction { eraseAll() }

    private suspend fun eraseAll() {
        dao.eraseArtists(); dao.eraseAlbums(); dao.eraseAlbumArtists(); dao.eraseTracks(); dao.erasePlays()
        dao.eraseSyncState(); dao.clearSeen(); dao.clearTotals(); dao.clearPlaylists(); dao.clearPlaylistItems()
        dao.deleteAllDownloads(); dao.eraseLyrics(); dao.eraseOwner()
    }

    // endregion

    // region Browse

    /** Songs by id, in the order given; ids not in the library are left out. */
    suspend fun tracks(ids: List<String>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        val byId = ids.distinct().chunked(500).flatMap { dao.tracksIn(it) }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /** Tracks credited to this artist that belong to no known album (singles, loose files). */
    suspend fun looseTracks(artistId: String): List<Track> {
        val key = dao.artistNameKey(artistId) ?: return emptyList()
        return dao.looseTracks().filter { track ->
            val names = listOfNotNull(track.albumArtistName) + (track.artistNames?.split(", ") ?: emptyList())
            names.any { ArtistNameKey.make(it) == key }
        }
    }

    suspend fun topTracks(artistId: String, limit: Int): List<Track> {
        val albumIds = dao.albumsOfArtist(artistId).map { it.id }
        val loose = looseTracks(artistId).map { it.id }
        if (albumIds.isEmpty() && loose.isEmpty()) return emptyList()
        return dao.topTracks(albumIds, loose, limit)
    }

    private suspend fun artist(id: String?, name: String?): Artist? {
        if (id != null) dao.artist(id)?.let { return it }
        if (name == null) return null
        return dao.artistByNameKey(ArtistNameKey.make(name))
    }

    /** The artist page for an album: its album artist by id, else the artist with the same name. */
    suspend fun artistForAlbum(albumId: String): Artist? {
        val album = dao.album(albumId) ?: return null
        return artist(album.albumArtistId, album.albumArtistName)
    }

    /** The artist page for a song: its album's artist, else its first credited artist. */
    suspend fun artistForTrack(trackId: String): Artist? {
        val track = dao.track(trackId) ?: return null
        track.albumId?.let { dao.album(it) }?.let { album -> artist(album.albumArtistId, album.albumArtistName)?.let { return it } }
        val names = listOfNotNull(track.albumArtistName) + (track.artistNames?.split(", ") ?: emptyList())
        for (name in names) artist(null, name)?.let { return it }
        return null
    }

    /** Search by name in the local library, grouped by kind, plus songs whose lyrics contain the text. Works offline. */
    suspend fun search(text: String, limit: Int = 20): SearchResults {
        val term = text.trim()
        if (term.isEmpty()) return SearchResults()
        val pattern = SearchFold.rawPattern(term)
        return SearchResults(
            artists = dao.searchArtists(pattern, limit),
            albums = dao.searchAlbums(pattern, limit),
            tracks = dao.searchTracks(pattern, limit),
            playlists = dao.searchPlaylists(pattern, limit),
            // One or two letters would match almost every song's lyrics.
            lyricMatches = if (term.length >= 3) searchLyrics(term, limit) else emptyList(),
        )
    }

    private suspend fun searchLyrics(term: String, limit: Int): List<LyricMatch> {
        val folded = SearchFold.fold(term)
        return dao.searchLyrics(SearchFold.likePattern(term), SearchFold.rawPattern(term), limit).map { row ->
            val lines = row.lyricLines?.let { runCatching { lyricJson.decodeFromString(lineListSerializer, it) }.getOrNull() } ?: emptyList()
            val line = lines.firstOrNull { SearchFold.fold(it.text).contains(folded) }?.text ?: ""
            LyricMatch(row.track, line.trim())
        }
    }

    // endregion

    // region Downloads

    /** Queues songs for download. Songs already on the device or queued stay as they are; failed ones are retried. */
    suspend fun enqueueDownloads(trackIds: List<String>, at: Instant = Instant.now()) = transaction {
        trackIds.chunked(500).forEach { ids ->
            dao.requeueFailed(ids)
            dao.insertDownloads(ids.mapIndexed { i, id -> Download(id, addedAt = at.plusMillis(i.toLong())) })
        }
    }

    /** Forgets the downloads and returns the file names to delete. */
    suspend fun removeDownloads(trackIds: List<String>): List<String> = transaction {
        trackIds.chunked(500).flatMap { ids ->
            val files = dao.downloadFiles(ids)
            dao.deleteDownloads(ids)
            files
        }
    }

    suspend fun removeAllDownloads(): List<String> = transaction {
        val files = dao.allDownloadFiles()
        dao.deleteAllDownloads()
        files
    }

    // endregion

    // region Plays

    /** A song starts: the row exists at once (so a closed app loses little), but Home's "recently played"
     *  ignores it until the song counts as listened (see [PlayRules]): a skip or a few seconds never show there. */
    suspend fun startPlay(trackId: String, durationSeconds: Double?, context: String? = null, at: Instant = Instant.now()): Long =
        dao.insertPlay(Play(trackId = trackId, playedAt = at, durationSeconds = durationSeconds, context = context))

    /** Saves how long the song has been listened to so far. Once it passes the listened threshold the play
     *  counts at once, so its album joins "recently played" mid-song. */
    suspend fun updatePlay(id: Long, secondsPlayed: Double) = transaction {
        val row = dao.openPlay(id) ?: return@transaction
        dao.updatePlay(id, secondsPlayed, row.counted || PlayRules.isCounted(secondsPlayed, row.durationSeconds))
    }

    /** The song stopped: decides whether it counts and whether it was a skip. */
    suspend fun finishPlay(id: Long, secondsPlayed: Double, endedByUser: Boolean, at: Instant = Instant.now()) = transaction {
        val row = dao.openPlay(id) ?: return@transaction
        dao.closePlay(id, secondsPlayed, at,
            skipped = PlayRules.isSkip(secondsPlayed, endedByUser),
            counted = PlayRules.isCounted(secondsPlayed, row.durationSeconds))
    }

    /** Closes plays left open when the app was closed mid-song, with the last length saved. */
    suspend fun closeOpenPlays() = transaction {
        for (row in dao.openPlays()) {
            dao.closePlay(row.id, row.secondsPlayed, row.playedAt.plusMillis((row.secondsPlayed * 1000).toLong()),
                skipped = false, counted = PlayRules.isCounted(row.secondsPlayed, row.durationSeconds))
        }
    }

    /** Jellyfin has the play: its count is in `track.playCount` from now on (as after the next sync). */
    suspend fun markSentToJellyfin(play: PendingPlay) = transaction {
        dao.markPlaySentToJellyfin(play.id)
        dao.bumpPlayCount(play.trackId)
    }

    // endregion

    // region Mixes

    /** Home's mixes made on the device (see [LocalMixes]): today's, most played, Riscopri, liked. */
    suspend fun localMixes(now: Instant = Instant.now()): List<LocalMix<Track>> {
        val plays = dao.listenedPlays().map { MixPlay(it.trackId, it.playedAt) }
        val known = dao.mostPlayedTracks(300) + tracks(LocalMixes.recentTrackIds(plays, now).toList())
        return LocalMixes.make(plays, known, dao.likedTracks(), { it.id }, { it.playCount }, now)
    }

    // endregion

    // region Lyrics

    /** Stores the lyrics fetched for a song; null records that it has none, so it is not asked again. */
    suspend fun saveLyrics(lyrics: Lyrics?, trackId: String, at: Instant = Instant.now()) {
        dao.saveLyric(
            Lyric(
                trackId = trackId,
                lines = lyrics?.let { lyricJson.encodeToString(lineListSerializer, it.lines) },
                isSynced = lyrics?.isSynced ?: false,
                searchText = lyrics?.let { l -> SearchFold.fold(l.lines.joinToString("\n") { it.text }) },
                fetchedAt = at,
            )
        )
    }

    /** Lyrics on the device: [StoredLyrics.None] if known to have none, null if never fetched. */
    suspend fun storedLyrics(trackId: String): StoredLyrics? {
        val row = dao.lyric(trackId) ?: return null
        val lines = row.lines?.let { runCatching { lyricJson.decodeFromString(lineListSerializer, it) }.getOrNull() }
            ?: return StoredLyrics.None
        return StoredLyrics.Some(Lyrics(lines, row.isSynced))
    }

    // endregion

    companion object {
        fun open(context: Context): Library = Library(
            Room.databaseBuilder(context, JadeDatabase::class.java, "library.sqlite")
                // Migrations keep the plays not sent yet; anything else can be rebuilt from Jellyfin.
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build()
        )

        fun inMemory(context: Context): Library = Library(Room.inMemoryDatabaseBuilder(context, JadeDatabase::class.java).build())
    }
}

sealed interface StoredLyrics {
    data object None : StoredLyrics
    data class Some(val lyrics: Lyrics) : StoredLyrics
}
