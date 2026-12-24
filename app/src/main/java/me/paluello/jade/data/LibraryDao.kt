package me.paluello.jade.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import me.paluello.jade.core.covers.CoverRef
import java.time.Instant

/** Every query behind Home, Search, Library, downloads and plays. The UI reads the library only from here. */
@Dao
interface LibraryDao {
    // region Covers

    /** Everything in the library that has an image: what the covers kept on the device follow. */
    @Query("SELECT id AS itemId, imageTag AS tag FROM album WHERE imageTag IS NOT NULL ORDER BY sortName")
    suspend fun albumCovers(): List<CoverRef>

    @Query("SELECT id AS itemId, imageTag AS tag FROM playlist WHERE imageTag IS NOT NULL ORDER BY sortName")
    suspend fun playlistCovers(): List<CoverRef>

    @Query("SELECT id AS itemId, imageTag AS tag FROM artist WHERE imageTag IS NOT NULL ORDER BY sortName")
    suspend fun artistCovers(): List<CoverRef>

    /** The albums of the songs downloaded or on their way. */
    @Query(
        """SELECT id AS itemId, imageTag AS tag FROM album WHERE imageTag IS NOT NULL AND id IN (
            SELECT track.albumId FROM track JOIN download ON download.trackId = track.id)
        ORDER BY sortName"""
    )
    suspend fun downloadedCovers(): List<CoverRef>

    // endregion

    // region Artists

    @Query("SELECT * FROM artist WHERE rowid IN (SELECT MIN(rowid) FROM artist GROUP BY COALESCE(nameKey, id)) ORDER BY sortName")
    fun observeArtists(): Flow<List<Artist>>

    @Query("SELECT COUNT(DISTINCT COALESCE(nameKey, id)) FROM artist")
    suspend fun artistCount(): Int

    @Query("SELECT * FROM artist WHERE id = :id")
    suspend fun artist(id: String): Artist?

    @Query("SELECT * FROM artist WHERE nameKey = :key ORDER BY rowid LIMIT 1")
    suspend fun artistByNameKey(key: String): Artist?

    @Query("SELECT nameKey FROM artist WHERE id = :id")
    suspend fun artistNameKey(id: String): String?

    // endregion

    // region Albums

    @Query("SELECT COUNT(*) FROM album")
    suspend fun albumCount(): Int

    @Query("SELECT COUNT(*) FROM track")
    suspend fun trackCount(): Int

    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun album(id: String): Album?

    @Query("SELECT * FROM album ORDER BY dateCreated DESC LIMIT :limit")
    fun observeRecentlyAddedAlbums(limit: Int): Flow<List<Album>>

    @Query(
        """SELECT album.* FROM album
        JOIN (SELECT track.albumId AS albumId, MAX(play.playedAt) AS lastPlayed
              FROM play JOIN track ON track.id = play.trackId
              WHERE play.counted AND track.albumId IS NOT NULL GROUP BY track.albumId) recent ON recent.albumId = album.id
        ORDER BY recent.lastPlayed DESC LIMIT :limit"""
    )
    fun observeRecentlyPlayedAlbums(limit: Int): Flow<List<Album>>

    /** Albums where the artist is one of the album artists (Jellyfin duplicates of the name count as the same artist). */
    @Query(
        """SELECT * FROM album WHERE
        albumArtistId IN (SELECT id FROM artist WHERE nameKey = (SELECT nameKey FROM artist WHERE id = :id)) OR id IN (
            SELECT albumId FROM albumArtist
            WHERE artistId IN (SELECT id FROM artist WHERE nameKey = (SELECT nameKey FROM artist WHERE id = :id))
               OR artistId = :id
               OR (artistNameKey = (SELECT nameKey FROM artist WHERE id = :id) AND artistId NOT IN (SELECT id FROM artist)))
        ORDER BY year IS NULL, year, sortName"""
    )
    fun observeAlbumsOfArtist(id: String): Flow<List<Album>>

    @Query(
        """SELECT * FROM album WHERE
        albumArtistId IN (SELECT id FROM artist WHERE nameKey = (SELECT nameKey FROM artist WHERE id = :id)) OR id IN (
            SELECT albumId FROM albumArtist
            WHERE artistId IN (SELECT id FROM artist WHERE nameKey = (SELECT nameKey FROM artist WHERE id = :id))
               OR artistId = :id
               OR (artistNameKey = (SELECT nameKey FROM artist WHERE id = :id) AND artistId NOT IN (SELECT id FROM artist)))
        ORDER BY sortName"""
    )
    suspend fun albumsOfArtist(id: String): List<Album>

    /** Albums with at least one song on the device: what Home shows offline. */
    @Query(
        """SELECT * FROM album WHERE id IN (
            SELECT track.albumId FROM track JOIN download ON download.trackId = track.id WHERE download.state = 'done')
        ORDER BY sortName"""
    )
    fun observeDownloadedAlbums(): Flow<List<Album>>

    // endregion

    // region Tracks

    @Query("SELECT * FROM track WHERE id = :id")
    suspend fun track(id: String): Track?

    @Query("SELECT * FROM track WHERE id IN (:ids)")
    suspend fun tracksIn(ids: List<String>): List<Track>

    @Query("SELECT * FROM track WHERE albumId = :id ORDER BY discNumber IS NULL, discNumber, trackNumber IS NULL, trackNumber, name")
    fun observeTracksOfAlbum(id: String): Flow<List<Track>>

    @Query("SELECT * FROM track WHERE albumId = :id ORDER BY discNumber IS NULL, discNumber, trackNumber IS NULL, trackNumber, name")
    suspend fun tracksOfAlbum(id: String): List<Track>

    @Query("SELECT * FROM track WHERE albumId IS NULL OR albumId NOT IN (SELECT id FROM album) ORDER BY name")
    suspend fun looseTracks(): List<Track>

    @Query("SELECT * FROM track WHERE isFavorite = 1 ORDER BY name")
    fun observeLikedTracks(): Flow<List<Track>>

    @Query("SELECT COUNT(*) FROM track WHERE isFavorite = 1")
    suspend fun likedCount(): Int

    @Query("UPDATE track SET isFavorite = :value WHERE id = :id")
    suspend fun setFavorite(id: String, value: Boolean)

    @Query("SELECT * FROM track ORDER BY RANDOM() LIMIT :limit")
    suspend fun randomTracks(limit: Int): List<Track>

    /** The artist's songs you listen to most: Jellyfin's count plus plays in Jade not yet sent, then liked songs. */
    @Query(
        """SELECT track.* FROM track
        LEFT JOIN (SELECT trackId, COUNT(*) AS n FROM play WHERE counted AND NOT sentToJellyfin GROUP BY trackId) local ON local.trackId = track.id
        WHERE track.albumId IN (:albumIds) OR track.id IN (:trackIds)
        ORDER BY track.playCount + COALESCE(local.n, 0) DESC, track.isFavorite DESC, track.name
        LIMIT :limit"""
    )
    suspend fun topTracks(albumIds: List<String>, trackIds: List<String>, limit: Int): List<Track>

    // endregion

    // region Search

    @Query("SELECT * FROM artist WHERE rowid IN (SELECT MIN(rowid) FROM artist GROUP BY COALESCE(nameKey, id)) AND name LIKE :pattern ORDER BY sortName LIMIT :limit")
    suspend fun searchArtists(pattern: String, limit: Int): List<Artist>

    @Query("SELECT * FROM album WHERE name LIKE :pattern ORDER BY sortName LIMIT :limit")
    suspend fun searchAlbums(pattern: String, limit: Int): List<Album>

    @Query("SELECT * FROM track WHERE name LIKE :pattern ORDER BY name LIMIT :limit")
    suspend fun searchTracks(pattern: String, limit: Int): List<Track>

    @Query("SELECT * FROM playlist WHERE name LIKE :pattern ORDER BY sortName LIMIT :limit")
    suspend fun searchPlaylists(pattern: String, limit: Int): List<Playlist>

    // Ascolta insieme: what a guest finds in the host's library (same order as on iPhone).

    @Query("SELECT * FROM album ORDER BY dateCreated DESC LIMIT :limit")
    suspend fun recentAlbums(limit: Int): List<Album>

    @Query(
        """SELECT * FROM album WHERE name LIKE :pattern OR albumArtistName LIKE :pattern
        ORDER BY (name LIKE :pattern) DESC, albumArtistName, year DESC, sortName LIMIT :limit""",
    )
    suspend fun roomAlbums(pattern: String, limit: Int): List<Album>

    @Query(
        """SELECT * FROM track WHERE name LIKE :pattern OR artistNames LIKE :pattern OR albumArtistName LIKE :pattern
        ORDER BY (name LIKE :pattern) DESC, playCount DESC, name LIMIT :limit""",
    )
    suspend fun roomTracks(pattern: String, limit: Int): List<Track>

    @Query(
        """SELECT track.*, lyric.lines AS lyricLines FROM track JOIN lyric ON lyric.trackId = track.id
        WHERE lyric.searchText LIKE :folded AND track.name NOT LIKE :raw AND track.hasLyrics IS NOT 0
        ORDER BY track.isFavorite DESC, track.playCount DESC, track.name
        LIMIT :limit"""
    )
    suspend fun searchLyrics(folded: String, raw: String, limit: Int): List<TrackWithLyric>

    // endregion

    // region Playlists

    @Query("SELECT * FROM playlist ORDER BY sortName")
    fun observePlaylists(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlist WHERE id = :id")
    suspend fun playlist(id: String): Playlist?

    @Query("SELECT track.* FROM playlistItem JOIN track ON track.id = playlistItem.trackId WHERE playlistItem.playlistId = :id ORDER BY playlistItem.position")
    fun observeTracksOfPlaylist(id: String): Flow<List<Track>>

    // endregion

    // region Downloads

    @Query("SELECT * FROM download WHERE trackId = :id")
    suspend fun download(id: String): Download?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDownloads(rows: List<Download>)

    @Query("UPDATE download SET state = 'queued', error = NULL WHERE state = 'failed' AND trackId IN (:ids)")
    suspend fun requeueFailed(ids: List<String>)

    @Query("SELECT * FROM download WHERE state = 'queued' ORDER BY addedAt, rowid")
    suspend fun pendingDownloads(): List<Download>

    @Query("UPDATE download SET state = 'done', fileName = :fileName, bytes = :bytes, error = NULL WHERE trackId = :id")
    suspend fun markDownloaded(id: String, fileName: String, bytes: Long)

    @Query("UPDATE download SET state = 'failed', error = :error WHERE trackId = :id")
    suspend fun markDownloadFailed(id: String, error: String)

    @Query("UPDATE download SET state = 'queued', error = NULL WHERE state = 'failed'")
    suspend fun retryFailedDownloads()

    @Query("SELECT fileName FROM download WHERE trackId = :id AND state = 'done'")
    suspend fun downloadedFileName(id: String): String?

    @Query("SELECT trackId, fileName FROM download WHERE state = 'done' AND fileName IS NOT NULL")
    fun observeDownloadedFiles(): Flow<List<DownloadedFile>>

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM download WHERE state = 'done'")
    fun observeDownloadedBytes(): Flow<Long>

    @Query("SELECT track.* FROM track JOIN download ON download.trackId = track.id WHERE download.state = 'done' ORDER BY track.name")
    fun observeDownloadedTracks(): Flow<List<Track>>

    @Query("SELECT trackId, state FROM download")
    fun observeDownloadStates(): Flow<List<DownloadStateRow>>

    @Query(
        """SELECT download.trackId AS d_trackId, download.state AS d_state, download.fileName AS d_fileName,
            download.bytes AS d_bytes, download.addedAt AS d_addedAt, download.error AS d_error, track.*
        FROM download JOIN track ON track.id = download.trackId
        WHERE download.state != 'done'
        ORDER BY CASE download.state WHEN 'queued' THEN 0 ELSE 1 END, download.addedAt, download.rowid"""
    )
    fun observeDownloadQueue(): Flow<List<DownloadQueueItem>>

    @Query("SELECT fileName FROM download WHERE trackId IN (:ids) AND fileName IS NOT NULL")
    suspend fun downloadFiles(ids: List<String>): List<String>

    @Query("DELETE FROM download WHERE trackId IN (:ids)")
    suspend fun deleteDownloads(ids: List<String>)

    @Query("SELECT fileName FROM download WHERE fileName IS NOT NULL")
    suspend fun allDownloadFiles(): List<String>

    @Query("DELETE FROM download")
    suspend fun deleteAllDownloads()

    // endregion

    // region Plays

    @Insert
    suspend fun insertPlay(play: Play): Long

    @Query("UPDATE play SET secondsPlayed = :seconds, counted = :counted WHERE id = :id AND endedAt IS NULL")
    suspend fun updatePlay(id: Long, seconds: Double, counted: Boolean)

    @Query("SELECT * FROM play WHERE id = :id AND endedAt IS NULL")
    suspend fun openPlay(id: Long): Play?

    @Query("UPDATE play SET secondsPlayed = :seconds, endedAt = :endedAt, skipped = :skipped, counted = :counted WHERE id = :id")
    suspend fun closePlay(id: Long, seconds: Double, endedAt: Instant, skipped: Boolean, counted: Boolean)

    @Query("SELECT * FROM play WHERE endedAt IS NULL")
    suspend fun openPlays(): List<Play>

    @Query("SELECT id, trackId, playedAt, secondsPlayed, durationSeconds, skipped, context FROM play WHERE endedAt IS NOT NULL AND counted AND NOT sentToJellyfin ORDER BY playedAt LIMIT :limit")
    suspend fun playsForJellyfin(limit: Int): List<PendingPlay>

    @Query("UPDATE play SET sentToJellyfin = 1 WHERE id = :id")
    suspend fun markPlaySentToJellyfin(id: Long)

    @Query("UPDATE track SET playCount = playCount + 1 WHERE id = :trackId")
    suspend fun bumpPlayCount(trackId: String)

    @Query("SELECT id, trackId, playedAt, secondsPlayed, durationSeconds, skipped, context FROM play WHERE endedAt IS NOT NULL AND NOT sentToServer ORDER BY playedAt LIMIT :limit")
    suspend fun playsForServer(limit: Int): List<PendingPlay>

    @Query("SELECT trackId, playedAt FROM play WHERE counted")
    suspend fun listenedPlays(): List<PlayMoment>

    @Query("SELECT * FROM track WHERE playCount > 0 ORDER BY playCount DESC LIMIT :limit")
    suspend fun mostPlayedTracks(limit: Int): List<Track>

    @Query("SELECT * FROM track WHERE isFavorite = 1")
    suspend fun likedTracks(): List<Track>

    @Query("UPDATE play SET sentToServer = 1 WHERE id IN (:ids)")
    suspend fun markPlaysSentToServer(ids: List<Long>)

    // endregion

    // region Lyrics

    @Upsert
    suspend fun saveLyric(lyric: Lyric)

    @Query("SELECT * FROM lyric WHERE trackId = :id")
    suspend fun lyric(id: String): Lyric?

    @Query("DELETE FROM lyric WHERE trackId IN (:ids)")
    suspend fun deleteLyrics(ids: List<String>)

    @Query("UPDATE track SET hasLyrics = NULL WHERE id IN (:ids)")
    suspend fun clearHasLyrics(ids: List<String>)

    /** Songs worth asking Jellyfin for lyrics: never asked (unless it says there are none), or empty and old. */
    @Query(
        """SELECT track.id FROM track LEFT JOIN lyric ON lyric.trackId = track.id
        WHERE track.hasLyrics IS NOT 0
          AND (lyric.trackId IS NULL OR (track.hasLyrics = 1 AND lyric.lines IS NULL AND lyric.fetchedAt < :recheckBefore))
        ORDER BY track.isFavorite DESC, track.playCount DESC, track.id
        LIMIT :limit"""
    )
    suspend fun tracksNeedingLyrics(limit: Int, recheckBefore: Instant): List<String>

    @Query("SELECT COUNT(*) FROM lyric WHERE lines IS NOT NULL")
    suspend fun lyricsCount(): Int

    // endregion

    // region Sync

    @Query("SELECT * FROM syncState WHERE id = 1")
    suspend fun syncState(): SyncState?

    @Upsert suspend fun saveSyncState(state: SyncState)
    @Upsert suspend fun upsertArtists(rows: List<Artist>)
    @Upsert suspend fun upsertAlbums(rows: List<Album>)
    @Upsert suspend fun upsertTracks(rows: List<Track>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTracksIfMissing(rows: List<Track>)

    @Query("DELETE FROM albumArtist WHERE albumId IN (:albumIds)")
    suspend fun deleteAlbumArtists(albumIds: List<String>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlbumArtists(rows: List<AlbumArtist>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeen(rows: List<SyncSeen>)

    @Upsert suspend fun saveTotal(total: SyncTotal)

    @Query("SELECT COUNT(*) FROM syncSeen WHERE kind = :kind")
    suspend fun seenCount(kind: String): Int

    @Query("SELECT total FROM syncTotal WHERE kind = :kind")
    suspend fun total(kind: String): Int?

    @Query("DELETE FROM artist WHERE id NOT IN (SELECT id FROM syncSeen WHERE kind = 'MusicArtist')")
    suspend fun pruneArtists()

    @Query("DELETE FROM album WHERE id NOT IN (SELECT id FROM syncSeen WHERE kind = 'MusicAlbum')")
    suspend fun pruneAlbums()

    @Query("DELETE FROM track WHERE id NOT IN (SELECT id FROM syncSeen WHERE kind = 'Audio')")
    suspend fun pruneTracks()

    @Query("DELETE FROM albumArtist WHERE albumId NOT IN (SELECT id FROM album)")
    suspend fun pruneAlbumArtists()

    @Query("DELETE FROM syncSeen") suspend fun clearSeen()
    @Query("DELETE FROM syncTotal") suspend fun clearTotals()

    @Query("DELETE FROM playlistItem") suspend fun clearPlaylistItems()
    @Query("DELETE FROM playlist") suspend fun clearPlaylists()
    @Insert suspend fun insertPlaylists(rows: List<Playlist>)
    @Insert suspend fun insertPlaylistItems(rows: List<PlaylistItem>)

    // endregion

    // region Owner

    @Query("SELECT value FROM meta WHERE key = 'owner'")
    suspend fun owner(): String?

    @Upsert suspend fun saveMeta(meta: Meta)

    @Query("DELETE FROM artist") suspend fun eraseArtists()
    @Query("DELETE FROM album") suspend fun eraseAlbums()
    @Query("DELETE FROM albumArtist") suspend fun eraseAlbumArtists()
    @Query("DELETE FROM track") suspend fun eraseTracks()
    @Query("DELETE FROM play") suspend fun erasePlays()
    @Query("DELETE FROM syncState") suspend fun eraseSyncState()
    @Query("DELETE FROM lyric") suspend fun eraseLyrics()
    @Query("DELETE FROM meta WHERE key = 'owner'") suspend fun eraseOwner()

    // endregion
}

data class DownloadStateRow(val trackId: String, val state: String)
data class DownloadedFile(val trackId: String, val fileName: String)
