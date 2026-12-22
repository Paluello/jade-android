package me.paluello.jade.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import me.paluello.jade.core.jellyfin.BaseItemDto
import me.paluello.jade.core.jellyfin.ItemKind
import me.paluello.jade.core.jellyfin.ItemsPage
import me.paluello.jade.core.jellyfin.JellyfinClient
import me.paluello.jade.core.jellyfin.JellyfinError
import me.paluello.jade.core.jellyfin.Lyrics
import me.paluello.jade.core.logic.ArtistNameKey
import java.time.Duration
import java.time.Instant

private fun sortKey(dto: BaseItemDto) = (dto.sortName ?: dto.name ?: dto.id).lowercase()

fun BaseItemDto.toArtist() = Artist(id, name ?: "", sortKey(this), imageTags?.get("Primary"), ArtistNameKey.make(name ?: ""))

fun BaseItemDto.toAlbum() = Album(id, name ?: "", sortKey(this), albumArtists?.firstOrNull()?.id, albumArtist,
    productionYear, imageTags?.get("Primary"), dateCreated)

fun BaseItemDto.toTrack(): Track {
    val artists = artistItems?.mapNotNull { it.name }?.joinToString(", ")
    return Track(id, name ?: "", albumId, albumArtist, artists?.takeIf { it.isNotEmpty() }, parentIndexNumber,
        indexNumber, durationSeconds, container, dateCreated, isFavorite, userData?.playCount ?: 0, hasLyrics)
}

enum class SyncKind { FULL, DELTA }

data class SyncProgress(val kind: ItemKind, val done: Int, val total: Int)

/** Where library pages come from: Jellyfin in the app, a fake in tests. */
fun interface LibrarySource {
    suspend fun page(kind: ItemKind, startIndex: Int, limit: Int, since: Instant?): ItemsPage
}

class JellyfinLibrarySource(private val client: JellyfinClient, private val userId: String) : LibrarySource {
    override suspend fun page(kind: ItemKind, startIndex: Int, limit: Int, since: Instant?) =
        client.items(userId, kind, startIndex, limit, since)
}

/**
 * Copies the Jellyfin library into the database, one page per transaction.
 *
 * - FULL walks artists, albums and tracks, then deletes local rows Jellyfin no longer has.
 * - DELTA asks only for items saved since the last sync, minus [DELTA_OVERLAP] (no deletions).
 * - An interrupted run of the same kind resumes from the page where it stopped.
 */
class LibrarySync(
    private val library: Library,
    private val source: LibrarySource,
    private val pageSize: Int = 500,
    private val now: () -> Instant = Instant::now,
    private val onProgress: (SyncProgress) -> Unit = {},
) {
    private val dao = library.dao

    suspend fun recommendedKind(): SyncKind {
        val lastFull = dao.syncState()?.lastFullSync ?: return SyncKind.FULL
        return if (Duration.between(lastFull, now()) > FULL_SYNC_INTERVAL) SyncKind.FULL else SyncKind.DELTA
    }

    /**
     * Like [recommendedKind], but a delta becomes a full sync when Jellyfin has a different number of
     * albums or songs than the device: a delta trusts Jellyfin's "last saved" dates, and some servers miss
     * new items. Songs too, because an album saved while Jellyfin was still scanning its folder arrives
     * without its songs (and with the folder's name), and the album count alone then looks right.
     */
    suspend fun checkedKind(): SyncKind {
        val kind = recommendedKind()
        if (kind != SyncKind.DELTA) return kind
        val albums = source.page(ItemKind.ALBUM, 0, 1, null).totalRecordCount
        if (albums != dao.albumCount()) return SyncKind.FULL
        val tracks = source.page(ItemKind.TRACK, 0, 1, null).totalRecordCount
        return if (tracks == dao.trackCount()) SyncKind.DELTA else SyncKind.FULL
    }

    suspend fun run(requested: SyncKind) {
        var state = dao.syncState() ?: SyncState()
        val kind = if (requested == SyncKind.DELTA && state.lastFullSync == null) SyncKind.FULL else requested
        val kindName = kind.name.lowercase()
        val resuming = state.inProgressKind == kindName && state.inProgressStartedAt != null
        val startedAt = if (resuming) state.inProgressStartedAt!! else now()
        // Overlap: Jellyfin can save an item a little before it shows up in queries, and clocks differ.
        val since = if (kind == SyncKind.DELTA) (state.lastDeltaSync ?: state.lastFullSync)?.minus(DELTA_OVERLAP) else null

        if (!resuming) {
            state = state.copy(inProgressKind = kindName, inProgressItemKind = ItemKind.ARTIST.raw,
                inProgressStartIndex = 0, inProgressStartedAt = startedAt)
            val fresh = state
            library.transaction {
                if (kind == SyncKind.FULL) { dao.clearSeen(); dao.clearTotals() }
                dao.saveSyncState(fresh)
            }
        }

        val order = listOf(ItemKind.ARTIST, ItemKind.ALBUM, ItemKind.TRACK)
        val resumeKind = ItemKind.from(state.inProgressItemKind) ?: ItemKind.ARTIST
        val firstIndex = order.indexOf(resumeKind).coerceAtLeast(0)

        for ((position, itemKind) in order.withIndex()) {
            if (position < firstIndex) continue
            var startIndex = if (position == firstIndex) state.inProgressStartIndex ?: 0 else 0
            while (true) {
                val page = source.page(itemKind, startIndex, pageSize, since)
                val next = startIndex + pageSize
                val updated = state.copy(inProgressItemKind = itemKind.raw, inProgressStartIndex = next)
                library.transaction {
                    when (itemKind) {
                        ItemKind.ARTIST -> dao.upsertArtists(page.items.map { it.toArtist() })
                        ItemKind.ALBUM -> {
                            dao.upsertAlbums(page.items.map { it.toAlbum() })
                            dao.deleteAlbumArtists(page.items.map { it.id })
                            dao.insertAlbumArtists(page.items.flatMap { dto ->
                                (dto.albumArtists ?: emptyList()).map { AlbumArtist(dto.id, it.id, it.name?.let(ArtistNameKey::make)) }
                            })
                        }
                        ItemKind.TRACK -> dao.upsertTracks(page.items.map { it.toTrack() })
                    }
                    if (kind == SyncKind.FULL) {
                        dao.insertSeen(page.items.map { SyncSeen(it.id, itemKind.raw) })
                        dao.saveTotal(SyncTotal(itemKind.raw, page.totalRecordCount))
                    }
                    dao.saveSyncState(updated)
                }
                state = updated
                onProgress(SyncProgress(itemKind, minOf(next, page.totalRecordCount), page.totalRecordCount))
                if (next >= page.totalRecordCount) break
                startIndex = next
            }
        }

        val finalState = state
        library.transaction {
            if (kind == SyncKind.FULL) {
                // Fewer items than Jellyfin claims: the walk missed some, so deleting would lose real music.
                suspend fun complete(k: ItemKind) = dao.seenCount(k.raw) >= (dao.total(k.raw) ?: 0)
                if (complete(ItemKind.ARTIST)) dao.pruneArtists()
                if (complete(ItemKind.ALBUM)) dao.pruneAlbums()
                if (complete(ItemKind.TRACK)) dao.pruneTracks()
                dao.pruneAlbumArtists()
                dao.clearSeen()
                dao.clearTotals()
            }
            dao.saveSyncState(finalState.copy(
                lastFullSync = if (kind == SyncKind.FULL) startedAt else finalState.lastFullSync,
                lastDeltaSync = startedAt,
                inProgressKind = null, inProgressItemKind = null, inProgressStartIndex = null, inProgressStartedAt = null,
            ))
        }
    }

    companion object {
        val FULL_SYNC_INTERVAL: Duration = Duration.ofDays(7)
        val DELTA_OVERLAP: Duration = Duration.ofHours(6)
    }
}

/**
 * Mirrors the user's playlists. Playlists are few and change often, so every run reads them whole
 * and replaces the local copy in one transaction: a failure leaves the previous copy untouched.
 */
class PlaylistSync(private val library: Library, private val client: JellyfinClient, private val userId: String, private val pageSize: Int = 500) {
    suspend fun run() {
        val lists = client.playlists(userId).items
        val contents = lists.map { list ->
            val items = mutableListOf<BaseItemDto>()
            var start = 0
            while (true) {
                val page = client.playlistItems(userId, list.id, start, pageSize)
                items += page.items
                start += pageSize
                if (page.items.isEmpty() || start >= page.totalRecordCount) break
            }
            list to items.filter { it.type == null || it.type == "Audio" }
        }
        val dao = library.dao
        library.transaction {
            dao.clearPlaylistItems()
            dao.clearPlaylists()
            dao.insertPlaylists(contents.map { (list, items) ->
                Playlist(list.id, list.name ?: "", (list.sortName ?: list.name ?: list.id).lowercase(), list.imageTags?.get("Primary"),
                    items.size, list.dateCreated)
            })
            dao.insertTracksIfMissing(contents.flatMap { (_, items) -> items.map { it.toTrack() } })
            dao.insertPlaylistItems(contents.flatMap { (list, items) -> items.mapIndexed { i, item -> PlaylistItem(list.id, i, item.id) } })
        }
    }
}

/**
 * Copies the lyrics of the library onto the device, a few songs at a time, so the search can look inside them
 * (also offline). It picks up where it stopped: songs already asked are not asked again.
 */
class LyricsIndexer(
    private val library: Library,
    private val fetch: suspend (String) -> Lyrics?,
    private val batchSize: Int = 40,
    private val concurrency: Int = 4,
) {
    /** Fetches until every song has been asked. Stops (throwing) when the server can't be reached. */
    suspend fun run(): Int {
        var fetched = 0
        var ids = library.dao.tracksNeedingLyrics(batchSize, Instant.now().minus(RECHECK_INTERVAL))
        while (ids.isNotEmpty()) {
            val results = coroutineScope {
                ensureActive()
                ids.chunked(concurrency).flatMap { group ->
                    group.map { id -> async { id to fetchOne(id) } }.awaitAll()
                }
            }
            val date = Instant.now()
            library.transaction { for ((id, lyrics) in results) library.saveLyrics(lyrics, id, date) }
            fetched += results.size
            ids = library.dao.tracksNeedingLyrics(batchSize, Instant.now().minus(RECHECK_INTERVAL))
        }
        return fetched
    }

    /** Errors that mean "try again later" stop the run; any other failure counts as "no lyrics" for that song. */
    private suspend fun fetchOne(id: String): Lyrics? = try {
        fetch(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: JellyfinError) {
        if (e is JellyfinError.ServerUnreachable || e is JellyfinError.TimedOut || e is JellyfinError.InvalidCredentials) throw e
        null
    } catch (e: Exception) {
        null
    }

    companion object {
        val RECHECK_INTERVAL: Duration = Duration.ofDays(7)
    }
}
