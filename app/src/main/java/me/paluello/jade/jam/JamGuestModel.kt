package me.paluello.jade.jam

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointTicket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jam.Jam
import me.paluello.jade.core.jam.JamAlbum
import me.paluello.jade.core.jam.JamClock
import me.paluello.jade.core.jam.JamEdit
import me.paluello.jade.core.jam.JamInvite
import me.paluello.jade.core.jam.JamMessage
import me.paluello.jade.core.jam.JamOpening
import me.paluello.jade.core.jam.JamQueueRules
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamStreamRequest
import me.paluello.jade.core.jam.JamTrack

/**
 * "Ascolta insieme", the side of who is invited: connects to the host's phone, shows its queue, sends edits
 * and searches, and plays the music the host sends, in step with it. Works without a Jellyfin account:
 * everything comes from the host.
 */
class JamGuestModel(context: Context, private val scope: CoroutineScope, private val relay: () -> String?) {
    sealed interface Status {
        data object Idle : Status
        data class Connecting(val hostName: String?) : Status
        data object Joined : Status
        data class Ended(val reason: String) : Status
    }

    var status by mutableStateOf<Status>(Status.Idle); private set
    var state by mutableStateOf<JamRoomState?>(null); private set
    var myId by mutableStateOf<String?>(null); private set
    /** Covers already received from the host, by album id. */
    var covers by mutableStateOf<Map<String, ByteArray>>(emptyMap()); private set
    /** How the phones are connected, for the check line under the player ("Diretto · 40 ms"). */
    var linkInfo by mutableStateOf<String?>(null); private set
    val player = JamGuestPlayer(context)

    val isActive: Boolean get() = status is Status.Connecting || status == Status.Joined

    private var endpoint: Endpoint? = null
    private var connection: Connection? = null
    private var channel: JamChannel? = null
    private val jobs = mutableListOf<Job>()
    private var clock = JamClock()
    private var nextRequestId = 1
    private val waiting = HashMap<Int, CompletableDeferred<JamMessage?>>()
    private val coversAsked = HashSet<String>()

    val hostTimeNowMs: Long get() = clock.hostTime(JamNetwork.nowMs())

    fun join(invite: JamInvite.Parsed, name: String) {
        if (isActive) return
        status = Status.Connecting(invite.hostName)
        state = null
        clock = JamClock()
        scope.launch {
            try {
                val ticket = EndpointTicket.fromString(invite.ticket)
                val endpoint = JamNetwork.bind(accepting = false, relay = relay())
                this@JamGuestModel.endpoint = endpoint
                val connection = endpoint.connect(ticket.endpointAddr(), Jam.alpn)
                this@JamGuestModel.connection = connection
                val channel = JamChannel(connection.openBi())
                this@JamGuestModel.channel = channel
                channel.write(JamOpening.Control(name, Jam.PROTOCOL_VERSION))
                player.connect(connection)
                jobs += scope.launch { listen(channel) }
                jobs += scope.launch { pingLoop(channel) }
                jobs += scope.launch { syncLoop() }
                jobs += scope.launch { linkLoop(connection) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                end(tr("Non riesco a raggiungere %s. Controlla che la stanza sia ancora aperta e riprova.", invite.hostName ?: tr("chi ti ha invitato")))
            }
        }
    }

    /** Demo (screenshots): in someone's room, with a queue some friends added to. */
    fun showDemo(demo: JamRoomState) {
        state = demo
        myId = demo.guests.firstOrNull()?.id
        linkInfo = tr("Diretto · 24 ms")
        status = Status.Joined
    }

    /** The song can be heard on this phone (the host is playing, and it isn't paused here). */
    val isSounding: Boolean get() = state?.isPlaying == true && !player.isMuted

    /** Play/pause on a guest's phone: only here, the room goes on. */
    fun togglePlayHere() = player.toggleMute(state, hostTimeNowMs)

    fun leave() { scope.launch { end(null) } }

    /** Back to idle once the guest has read why the room ended. */
    fun dismiss() {
        if (status is Status.Ended) status = Status.Idle
    }

    private suspend fun end(reason: String?) {
        jobs.forEach { it.cancel() }
        jobs.clear()
        waiting.values.forEach { it.complete(null) }
        waiting.clear()
        player.stop()
        channel?.finish()
        runCatching { connection?.close(0, "bye".encodeToByteArray()) }
        runCatching { endpoint?.shutdown() }
        channel = null
        connection = null
        endpoint = null
        state = null
        myId = null
        coversAsked.clear()
        covers = emptyMap()
        linkInfo = null
        status = reason?.let { Status.Ended(it) } ?: Status.Idle
    }

    // region Messages

    private suspend fun listen(channel: JamChannel) {
        while (true) {
            val message = try { channel.nextMessage() } catch (e: CancellationException) { throw e } catch (_: Throwable) { null }
            if (message == null) {
                // From its own coroutine: end() stops this loop's.
                scope.launch { end(tr("La connessione con la stanza si è interrotta.")) }
                return
            }
            handle(message)
        }
    }

    private fun handle(message: JamMessage) {
        when (message) {
            is JamMessage.Welcome -> { myId = message.guestId; status = Status.Joined }
            is JamMessage.Pong -> clock.add(message.guestTimeMs, message.hostTimeMs, JamNetwork.nowMs())
            is JamMessage.State -> {
                val newState = message.state
                if (newState.revision < (state?.revision ?: 0)) return
                state = newState
                if (clock.isReady) player.follow(newState, hostTimeNowMs)
                askCovers(newState)
            }
            is JamMessage.SearchResults -> waiting.remove(message.requestId)?.complete(message)
            is JamMessage.Tracks -> waiting.remove(message.requestId)?.complete(message)
            is JamMessage.Refused -> scope.launch { end(message.reason) }
            is JamMessage.Closed -> scope.launch { end(message.reason) }
            else -> {}
        }
    }

    /** Quick pings at first (the clock matters for the first song), then one every 15 seconds. */
    private suspend fun pingLoop(channel: JamChannel) {
        var count = 0
        while (true) {
            runCatching { channel.write(JamMessage.Ping(JamNetwork.nowMs())) }
            count += 1
            delay(if (count < 6) 300L else 15_000L)
        }
    }

    /** Keeps the player in step between states (a late start, a slow network). */
    private suspend fun syncLoop() {
        while (true) {
            delay(1_000)
            val state = state
            if (state != null && clock.isReady) player.follow(state, hostTimeNowMs)
        }
    }

    private suspend fun linkLoop(connection: Connection) {
        while (true) {
            val paths = runCatching { connection.paths() }.getOrNull().orEmpty()
            val path = paths.firstOrNull { it.isSelected } ?: paths.firstOrNull()
            var info = if (path != null) "${if (path.isRelay) tr("Tramite relay") else tr("Diretto")} · ${path.rttMs} ms" else tr("Cerco la strada…")
            if (!clock.isReady) info += tr(" · orologio non ancora allineato")
            linkInfo = info
            delay(3_000)
        }
    }

    // endregion

    // region What the guest does

    fun send(edit: JamEdit) {
        val channel = channel ?: return
        val current = state ?: return
        // Shown at once; the host's next state confirms it (or puts things back).
        val (queue, index) = JamQueueRules.applied(edit, current.queue, current.currentIndex)
        val names = HashMap<String, String?>()
        current.queue.zip(current.addedBy).forEach { (track, name) -> if (!names.containsKey(track.id)) names[track.id] = name }
        state = current.copy(queue = queue, currentIndex = index, addedBy = queue.map { names[it.id] })
        scope.launch { runCatching { channel.write(JamMessage.Edit(edit)) } }
    }

    suspend fun search(text: String): Pair<List<JamTrack>, List<JamAlbum>> {
        val answer = ask { JamMessage.Search(it, text) } as? JamMessage.SearchResults ?: return emptyList<JamTrack>() to emptyList()
        return answer.tracks to answer.albums
    }

    suspend fun tracksOfAlbum(id: String): List<JamTrack> =
        (ask { JamMessage.AlbumTracks(it, id) } as? JamMessage.Tracks)?.tracks.orEmpty()

    private suspend fun ask(make: (Int) -> JamMessage): JamMessage? {
        val channel = channel ?: return null
        val id = nextRequestId++
        val answer = CompletableDeferred<JamMessage?>()
        waiting[id] = answer
        scope.launch { runCatching { channel.write(make(id)) } }
        return answer.await()
    }

    private fun askCovers(state: JamRoomState) {
        val ids = (listOfNotNull(state.current) + state.upcoming.take(20)).mapNotNull { it.albumId }
        for (id in ids) askCover(id)
        // A new song from an album whose cover is already here.
        state.current?.let { track -> covers[track.albumId]?.let { player.setArtwork(track.id, it) } }
    }

    /** Asks the host for a cover, once. */
    fun askCover(id: String) {
        if (connection == null || !coversAsked.add(id)) return
        scope.launch {
            val data = player.fetch(JamStreamRequest(JamStreamRequest.Kind.COVER, id)) ?: return@launch
            covers = covers + (id to data)
            state?.current?.takeIf { it.albumId == id }?.let { player.setArtwork(it.id, data) }
        }
    }

    // endregion
}
