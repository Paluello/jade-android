package me.paluello.jade.jam

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointTicket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.paluello.jade.AppModel
import me.paluello.jade.core.http.OkHttpTransport
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jam.Jam
import me.paluello.jade.core.jam.JamAlbum
import me.paluello.jade.core.jam.JamContentType
import me.paluello.jade.core.jam.JamEdit
import me.paluello.jade.core.jam.JamGuest
import me.paluello.jade.core.jam.JamInvite
import me.paluello.jade.core.jam.JamMessage
import me.paluello.jade.core.jam.JamOpening
import me.paluello.jade.core.jam.JamQueueRules
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamStreamRequest
import me.paluello.jade.core.jam.JamStreamResponse
import me.paluello.jade.core.jam.JamTrack
import me.paluello.jade.core.jellyfin.JellyfinUrls
import me.paluello.jade.data.Album
import me.paluello.jade.data.Track
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.math.abs

/**
 * "Ascolta insieme", the side of who invites: this phone keeps playing as usual, and sends its queue,
 * where the song is, and the music itself to up to five guests, through iroh (direct when the networks
 * allow it, else through a relay). Guests can add, remove and move songs in the queue.
 */
class JamHostModel(private val app: AppModel, private val scope: CoroutineScope) {
    sealed interface Status {
        data object Off : Status
        data object Starting : Status
        data class Open(val invite: String) : Status
        data class Failed(val message: String) : Status
    }

    var status by mutableStateOf<Status>(Status.Off); private set
    var guests by mutableStateOf<List<JamGuest>>(emptyList()); private set
    val isOpen: Boolean get() = status is Status.Open

    private class Link(val guest: JamGuest, val connection: Connection, val channel: JamChannel)

    private var endpoint: Endpoint? = null
    private val jobs = mutableListOf<Job>()
    private val links = LinkedHashMap<String, Link>()
    /** Who added which song, by song id (the last guest who added it). */
    private val addedBy = HashMap<String, String>()
    private val albumNames = HashMap<String, String?>()
    private var lastSent: JamRoomState? = null
    private var lastSentAt = 0L
    private var revision = 0

    val hostName: String
        get() = app.jamName.ifBlank { app.session?.userName ?: "Jade" }

    fun open() {
        if (isOpen || status == Status.Starting) return
        status = Status.Starting
        scope.launch {
            try {
                val endpoint = JamNetwork.bind(accepting = true, relay = app.customRelay)
                this@JamHostModel.endpoint = endpoint
                JamNetwork.waitOnline(endpoint)
                val ticket = EndpointTicket.fromAddr(endpoint.addr()).toString()
                status = Status.Open(JamInvite.link(ticket, hostName))
                jobs += scope.launch { acceptLoop(endpoint) }
                jobs += scope.launch { broadcastLoop() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                status = Status.Failed(tr("Non riesco ad aprire la stanza: %s", e.message ?: e.javaClass.simpleName))
                closeEndpoint()
            }
        }
    }

    /** Demo (screenshots): an open room with two friends in. */
    fun showDemo() {
        guests = listOf(JamGuest("g1", "Giulia"), JamGuest("g2", "Tommaso"))
        status = Status.Open(JamInvite.link("demo".repeat(30), hostName))
    }

    suspend fun close() {
        if (status == Status.Off) return
        for (link in links.values.toList()) {
            runCatching { link.channel.write(JamMessage.Closed(tr("%s ha chiuso la stanza.", hostName))) }
            link.channel.finish()
        }
        closeEndpoint()
        status = Status.Off
    }

    suspend fun remove(guest: JamGuest) {
        val link = links[guest.id] ?: return
        runCatching { link.channel.write(JamMessage.Closed(tr("%s ti ha fatto uscire dalla stanza.", hostName))) }
        link.channel.finish()
        runCatching { link.connection.close(0, "removed".encodeToByteArray()) }
        drop(guest.id)
    }

    private suspend fun closeEndpoint() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        links.clear()
        guests = emptyList()
        addedBy.clear()
        lastSent = null
        runCatching { endpoint?.shutdown() }
        endpoint = null
    }

    // region Guests

    private suspend fun acceptLoop(endpoint: Endpoint) {
        while (scope.isActive) {
            val incoming = try { endpoint.acceptNext() } catch (e: CancellationException) { throw e } catch (_: Throwable) { null } ?: break
            jobs += scope.launch {
                val connection = try { incoming.accept().connect() } catch (e: CancellationException) { throw e } catch (_: Throwable) { return@launch }
                serve(connection)
            }
        }
    }

    /** Every stream a guest opens: the first is the conversation, the others are pieces of files. */
    private suspend fun serve(connection: Connection) {
        while (true) {
            val stream = try { connection.acceptBi() } catch (e: CancellationException) { throw e } catch (_: Throwable) { break }
            scope.launch {
                val channel = JamChannel(stream)
                val opening = try { channel.nextOpening() } catch (e: CancellationException) { throw e } catch (_: Throwable) { null } ?: return@launch
                when (opening) {
                    is JamOpening.Control -> converse(connection, channel, opening.name, opening.version)
                    is JamOpening.Media -> sendFile(opening.request, channel)
                }
            }
        }
    }

    private suspend fun converse(connection: Connection, channel: JamChannel, name: String, version: Int) {
        if (version != Jam.PROTOCOL_VERSION) {
            runCatching { channel.write(JamMessage.Refused(tr("Tu e %s avete versioni di Jade diverse: aggiornate l'app tutti e due.", hostName))) }
            channel.finish()
            return
        }
        if (links.size >= Jam.MAX_GUESTS) {
            runCatching { channel.write(JamMessage.Refused(tr("La stanza è piena: al massimo %s ospiti.", Jam.MAX_GUESTS))) }
            channel.finish()
            return
        }
        val clean = name.trim().take(40)
        val guest = JamGuest(UUID.randomUUID().toString().uppercase(), clean.ifEmpty { tr("Ospite") })
        links[guest.id] = Link(guest, connection, channel)
        guests = guests + guest
        runCatching { channel.write(JamMessage.Welcome(guest.id)) }
        broadcast(force = true)
        while (true) {
            val message = try { channel.nextMessage() } catch (e: CancellationException) { throw e } catch (_: Throwable) { null } ?: break
            handle(message, guest, channel)
        }
        drop(guest.id)
    }

    private fun drop(guestId: String) {
        if (links.remove(guestId) == null) return
        guests = guests.filterNot { it.id == guestId }
        broadcast(force = true)
    }

    private suspend fun handle(message: JamMessage, guest: JamGuest, channel: JamChannel) {
        val dao = app.library?.dao
        when (message) {
            is JamMessage.Ping -> runCatching { channel.write(JamMessage.Pong(message.guestTimeMs, JamNetwork.nowMs())) }
            is JamMessage.Edit -> apply(message.edit, guest)
            is JamMessage.Search -> {
                val text = message.text.trim()
                var tracks: List<Track> = emptyList()
                var albums: List<Album> = emptyList()
                if (dao != null && text.isEmpty()) {
                    // Empty: the host's latest albums, to pick from without typing.
                    albums = dao.recentAlbums(30)
                } else if (dao != null) {
                    val pattern = "%" + text.replace("%", "").replace("_", "") + "%"
                    tracks = dao.roomTracks(pattern, 30)
                    albums = dao.roomAlbums(pattern, 30)
                }
                runCatching {
                    channel.write(JamMessage.SearchResults(message.requestId, tracks.map { jamTrack(it) },
                        albums.map { JamAlbum(it.id, it.name, it.albumArtistName, it.year) }))
                }
            }
            is JamMessage.AlbumTracks -> {
                val tracks = dao?.tracksOfAlbum(message.albumId).orEmpty().map { jamTrack(it) }
                runCatching { channel.write(JamMessage.Tracks(message.requestId, tracks)) }
            }
            else -> {}
        }
    }

    private suspend fun apply(edit: JamEdit, guest: JamGuest) {
        val player = app.player
        val checked = JamQueueRules.check(edit, player.queue.map { it.id }, if (player.current == null) null else player.index)
        if (checked == null) { broadcast(force = true); return }
        when (checked) {
            is JamEdit.Add -> {
                // Only songs of this library: a guest can't make the host play something else.
                val ids = checked.tracks.map { it.id }
                val found = app.library?.dao?.tracksIn(ids).orEmpty().associateBy { it.id }
                val records = ids.mapNotNull { found[it] }
                if (records.isNotEmpty()) {
                    for (record in records) addedBy[record.id] = guest.name
                    // Through the app, which gets the player ready first and leaves out what can't play offline.
                    if (checked.next) app.playNext(records) else app.addToQueue(records)
                }
            }
            is JamEdit.Remove -> player.removeFromQueue(checked.position)
            is JamEdit.Move -> player.moveUpcoming(checked.from, JamQueueRules.target(checked))
        }
        broadcast(force = true)
    }

    // endregion

    // region State

    private suspend fun jamTrack(track: Track) = JamTrack(
        id = track.id, name = track.name, artist = track.artistNames ?: track.albumArtistName,
        album = track.albumId?.let { albumName(it) }, albumId = track.albumId,
        durationSeconds = track.durationSeconds, container = track.container,
    )

    private suspend fun albumName(id: String): String? {
        if (albumNames.containsKey(id)) return albumNames[id]
        val name = app.library?.dao?.album(id)?.name
        albumNames[id] = name
        return name
    }

    private suspend fun snapshot(): JamRoomState {
        val player = app.player
        val queue = player.queue
        return JamRoomState(
            hostName = hostName,
            queue = queue.map { jamTrack(it) },
            currentIndex = if (player.current == null) null else player.index,
            isPlaying = player.isPlaying && !player.isStalled,
            positionSeconds = player.exactPosition,
            hostTimeMs = JamNetwork.nowMs(),
            addedBy = queue.map { addedBy[it.id] },
            guests = guests,
            revision = revision,
        )
    }

    /**
     * Looks at the player twice a second and tells the guests when something changed: the queue, the song,
     * play/pause, or a jump in the song. Every few seconds it sends the state anyway.
     */
    private suspend fun broadcastLoop() {
        while (true) {
            send(force = false)
            delay(500)
        }
    }

    private fun broadcast(force: Boolean) {
        scope.launch { send(force) }
    }

    private suspend fun send(force: Boolean) {
        if (links.isEmpty()) return
        var state = snapshot()
        val last = lastSent
        if (!force && last != null) {
            val sameShape = last.queue == state.queue && last.currentIndex == state.currentIndex &&
                last.isPlaying == state.isPlaying && last.addedBy == state.addedBy && last.guests == state.guests
            val drift = abs(last.expectedPosition(state.hostTimeMs) - state.positionSeconds)
            val stale = state.hostTimeMs - lastSentAt > 10_000
            if (sameShape && drift < 1.5 && !stale) return
        }
        revision += 1
        state = state.copy(revision = revision)
        lastSent = state
        lastSentAt = state.hostTimeMs
        val message = JamMessage.State(state)
        for (link in links.values.toList()) scope.launch { runCatching { link.channel.write(message) } }
    }

    // endregion

    // region Files

    private suspend fun sendFile(request: JamStreamRequest, channel: JamChannel) {
        when (request.kind) {
            JamStreamRequest.Kind.AUDIO -> sendAudio(request, channel)
            JamStreamRequest.Kind.COVER -> sendCover(request.id, channel)
        }
        channel.finish()
    }

    private suspend fun sendCover(albumId: String, channel: JamChannel) {
        val session = app.session
        val album = app.library?.dao?.album(albumId)
        if (session == null || album == null) {
            runCatching { channel.write(JamStreamResponse(ok = false, message = tr("Copertina non trovata"))) }
            return
        }
        val url = JellyfinUrls.image(session, album.id, album.imageTag, 600)
        val data = withContext(Dispatchers.IO) {
            runCatching {
                OkHttpTransport.sharedClient.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
            }.getOrNull()
        }
        if (data == null) {
            runCatching { channel.write(JamStreamResponse(ok = false, message = tr("Copertina non disponibile"))) }
            return
        }
        runCatching {
            channel.write(JamStreamResponse(ok = true, totalLength = data.size.toLong(), contentType = "image"))
            channel.writeRaw(data)
        }
    }

    /** From the downloaded file when there is one (works away from home), else from Jellyfin, in pieces. */
    private suspend fun sendAudio(request: JamStreamRequest, channel: JamChannel) {
        val container = app.library?.dao?.track(request.id)?.container
        val contentType = JamContentType.uti(container)
        val file = app.downloads.localFile(request.id)
        val session = app.session
        when {
            file != null -> sendLocal(file, request, contentType, channel)
            session != null && !app.isOffline -> sendRemote(JellyfinUrls.staticAudio(session, request.id), request, contentType, channel)
            else -> runCatching { channel.write(JamStreamResponse(ok = false, message = tr("Brano non disponibile senza connessione al server"))) }
        }
    }

    private suspend fun sendLocal(file: File, request: JamStreamRequest, contentType: String, channel: JamChannel) {
        val handle = withContext(Dispatchers.IO) { runCatching { RandomAccessFile(file, "r") }.getOrNull() }
        if (handle == null) {
            runCatching { channel.write(JamStreamResponse(ok = false, message = tr("File non leggibile"))) }
            return
        }
        try {
            val total = handle.length()
            channel.write(JamStreamResponse(ok = true, totalLength = total, contentType = contentType))
            val start = request.offset.coerceIn(0L, total)
            val end = request.length?.let { minOf(start + it, total) } ?: total
            withContext(Dispatchers.IO) { handle.seek(start) }
            var position = start
            val buffer = ByteArray(128 * 1024)
            while (position < end) {
                val count = minOf(buffer.size.toLong(), end - position).toInt()
                val read = withContext(Dispatchers.IO) { handle.read(buffer, 0, count) }
                if (read <= 0) break
                channel.writeRaw(buffer.copyOf(read))
                position += read
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The guest stopped reading (skipped, left): nothing to do.
        } finally {
            withContext(Dispatchers.IO) { runCatching { handle.close() } }
        }
    }

    private suspend fun sendRemote(url: String, request: JamStreamRequest, contentType: String, channel: JamChannel) {
        val piece = 512L * 1024
        var position = maxOf(request.offset, 0L)
        var total: Long? = null
        var end: Long? = request.length?.let { position + it }
        var sentHeader = false
        while (true) {
            end?.let { if (position >= it) return }
            total?.let { if (position >= it) return }
            val last = minOf(position + piece, end ?: Long.MAX_VALUE) - 1
            val answer = withContext(Dispatchers.IO) {
                runCatching {
                    OkHttpTransport.sharedClient.newCall(Request.Builder().url(url).header("Range", "bytes=$position-$last").build()).execute().use { response ->
                        if (!response.isSuccessful) null
                        else Triple(response.code, response.header("Content-Range"), response.body?.bytes() ?: ByteArray(0))
                    }
                }.getOrNull()
            }
            if (answer == null) {
                if (!sentHeader) runCatching { channel.write(JamStreamResponse(ok = false, message = tr("Il server non risponde"))) }
                return
            }
            val (code, range, data) = answer
            if (total == null) {
                total = range?.substringAfterLast('/', "")?.toLongOrNull() ?: if (code == 200) data.size.toLong() else null
                total?.let { t -> end = minOf(end ?: t, t) }
            }
            if (!sentHeader) {
                sentHeader = true
                if (runCatching { channel.write(JamStreamResponse(ok = true, totalLength = total ?: 0, contentType = contentType)) }.isFailure) return
            }
            // A server that ignores ranges answers 200 with the whole file: send only what was asked.
            var body = data
            if (code == 200 && position > 0) body = if (data.size > position) data.copyOfRange(position.toInt(), data.size) else ByteArray(0)
            end?.let { e -> val keep = maxOf(0L, e - position); if (body.size > keep) body = body.copyOf(keep.toInt()) }
            if (body.isEmpty() || runCatching { channel.writeRaw(body) }.isFailure) return
            position += body.size
            if (code == 200) return
        }
    }

    // endregion
}
