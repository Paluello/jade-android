package me.paluello.jade.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import java.time.Instant

class Converters {
    @TypeConverter fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun toInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
}

@Entity(tableName = "artist", indices = [Index("sortName"), Index("nameKey")])
data class Artist(
    @PrimaryKey val id: String,
    val name: String,
    val sortName: String,
    val imageTag: String? = null,
    val nameKey: String? = null,
)

// No foreign keys: delta pages can mention items not synced yet. Full sync prunes orphans.
@Entity(tableName = "album", indices = [Index("sortName"), Index("albumArtistId")])
data class Album(
    @PrimaryKey val id: String,
    val name: String,
    val sortName: String,
    val albumArtistId: String? = null,
    val albumArtistName: String? = null,
    val year: Int? = null,
    val imageTag: String? = null,
    val dateCreated: Instant? = null,
)

/** Albums can have several album artists ("A & B"): the album is linked to each of them. */
@Entity(tableName = "albumArtist", primaryKeys = ["albumId", "artistId"], indices = [Index("artistId"), Index("artistNameKey")])
data class AlbumArtist(val albumId: String, val artistId: String, val artistNameKey: String?)

@Entity(tableName = "track", indices = [Index("albumId")])
data class Track(
    @PrimaryKey val id: String,
    val name: String,
    val albumId: String? = null,
    val albumArtistName: String? = null,
    val artistNames: String? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
    val durationSeconds: Double? = null,
    val container: String? = null,
    val dateCreated: Instant? = null,
    @ColumnInfo(defaultValue = "0") val isFavorite: Boolean = false,
    /** Plays recorded by Jellyfin (all clients). Jade's own plays are in the `play` table too. */
    @ColumnInfo(defaultValue = "0") val playCount: Int = 0,
    /** Whether Jellyfin says the song has lyrics. Null when the server doesn't say (older than 10.9). */
    val hasLyrics: Boolean? = null,
) {
    /** "Artist" line under the title. */
    val artistLine: String? get() = artistNames ?: albumArtistName
}

@Entity(tableName = "playlist", indices = [Index("sortName")])
data class Playlist(
    @PrimaryKey val id: String,
    val name: String,
    val sortName: String,
    val imageTag: String? = null,
    @ColumnInfo(defaultValue = "0") val trackCount: Int = 0,
    val dateCreated: Instant? = null,
)

@Entity(tableName = "playlistItem", primaryKeys = ["playlistId", "position"], indices = [Index("trackId")])
data class PlaylistItem(val playlistId: String, val position: Int, val trackId: String)

/** A song the person asked to keep on the device. `state` is "queued", "done" or "failed". */
@Entity(tableName = "download", indices = [Index("state")])
data class Download(
    @PrimaryKey val trackId: String,
    val state: String = QUEUED,
    /** File name inside the downloads folder, once done. */
    val fileName: String? = null,
    val bytes: Long? = null,
    val addedAt: Instant = Instant.now(),
    val error: String? = null,
) {
    companion object {
        const val QUEUED = "queued"
        const val DONE = "done"
        const val FAILED = "failed"
    }
}

/**
 * Each play keeps how long it lasted, whether it was skipped, and whether it already reached Jellyfin
 * and Jade-Server. A row is written when the song starts (`endedAt` null) and closed when it stops.
 */
@Entity(tableName = "play", indices = [Index("trackId"), Index("playedAt")])
data class Play(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: String,
    val playedAt: Instant,
    @ColumnInfo(defaultValue = "0") val secondsPlayed: Double = 0.0,
    val durationSeconds: Double? = null,
    val endedAt: Instant? = null,
    @ColumnInfo(defaultValue = "0") val skipped: Boolean = false,
    @ColumnInfo(defaultValue = "0") val counted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val sentToJellyfin: Boolean = false,
    @ColumnInfo(defaultValue = "0") val sentToServer: Boolean = false,
    /** Where it was played from: "mix:<id>" for a Jade-Server mix, null otherwise. Sent with the play. */
    val context: String? = null,
)

/** Lyrics kept on the device. `lines` (JSON) is null when the song has none. */
@Entity(tableName = "lyric")
data class Lyric(
    @PrimaryKey val trackId: String,
    val lines: String?,
    @ColumnInfo(defaultValue = "0") val isSynced: Boolean = false,
    val searchText: String?,
    val fetchedAt: Instant,
)

/** Single row (id = 1) describing the library sync. */
@Entity(tableName = "syncState")
data class SyncState(
    @PrimaryKey val id: Int = 1,
    val lastFullSync: Instant? = null,
    val lastDeltaSync: Instant? = null,
    /** "full" or "delta" while a sync is running or was interrupted. */
    val inProgressKind: String? = null,
    /** "MusicArtist" / "MusicAlbum" / "Audio": which item kind the interrupted sync was on. */
    val inProgressItemKind: String? = null,
    val inProgressStartIndex: Int? = null,
    /** Moment the interrupted sync started; becomes the next delta's `since`. */
    val inProgressStartedAt: Instant? = null,
)

/** IDs seen by the running full sync; survives restarts so a resumed sync can still prune. */
@Entity(tableName = "syncSeen", indices = [Index("kind")])
data class SyncSeen(@PrimaryKey val id: String, val kind: String)

/** Jellyfin's last reported total per kind in the running full sync. */
@Entity(tableName = "syncTotal")
data class SyncTotal(@PrimaryKey val kind: String, val total: Int)

/** Small key/value store; `owner` is the account the library belongs to. */
@Entity(tableName = "meta")
data class Meta(@PrimaryKey val key: String, val value: String?)

/** A song waiting or failed in the download queue. */
data class DownloadQueueItem(
    @Embedded(prefix = "d_") val download: Download,
    @Embedded val track: Track,
)

/** A song found through its lyrics, with the line that matched. */
data class LyricMatch(val track: Track, val line: String)

data class SearchResults(
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    /** Songs found inside their lyrics (title not matching), shown with a "Nel testo" tag. */
    val lyricMatches: List<LyricMatch> = emptyList(),
) {
    val isEmpty: Boolean get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty() && playlists.isEmpty() && lyricMatches.isEmpty()
}

/** A finished play waiting to reach Jellyfin or Jade-Server. */
data class PendingPlay(
    val id: Long,
    val trackId: String,
    val playedAt: Instant,
    val secondsPlayed: Double,
    val durationSeconds: Double?,
    val skipped: Boolean,
    val context: String? = null,
)

/** A listened play, for the mixes Jade makes on the device. */
data class PlayMoment(val trackId: String, val playedAt: Instant)

/** Row of the track table plus the lyric lines, for lyric search. */
data class TrackWithLyric(
    @Embedded val track: Track,
    val lyricLines: String?,
)
