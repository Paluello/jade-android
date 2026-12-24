package me.paluello.jade.bridge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.server.BridgeInfo
import me.paluello.jade.core.server.JadeBridge

/**
 * The iroh link to Jade-Server: open whenever Jade-Server is paired, at home and away. Jade-Server's own
 * calls go through it when nothing answers directly (see AppModel.routeJadeServer); Jellyfin goes through it
 * when home does not answer (or always, if chosen).
 */
class BridgeModel(private val scope: CoroutineScope, private val relay: () -> String?) {
    sealed interface State {
        data object Closed : State
        data object Connecting : State
        /** The local addresses that stand for Jellyfin and Jade-Server. */
        data class Open(val jellyfin: String, val server: String) : State
        data class Failed(val message: String) : State
    }

    var state by mutableStateOf<State>(State.Closed); private set
    /** Direct or through a relay, with the round trip. */
    var path by mutableStateOf<BridgePath?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    private var tunnel: BridgeTunnel? = null
    private var pathJob: Job? = null
    private var openedWith: BridgeInfo? = null

    val isOpen: Boolean get() = state is State.Open
    val jellyfinUrl: String? get() = (state as? State.Open)?.jellyfin
    val serverUrl: String? get() = (state as? State.Open)?.server

    /** The opening in progress: whoever asks meanwhile waits for the same one. */
    private class Opening(val info: BridgeInfo, val task: Deferred<Boolean>)
    private var opening: Opening? = null

    /**
     * Opens the tunnel, or checks that the open one still works and opens it again if it does not.
     * [jellyfin] and [server] are the home addresses whose paths the local ones keep.
     * It goes on even if who asked has left.
     */
    suspend fun open(info: BridgeInfo, jellyfin: String, server: String): Boolean {
        while (true) {
            val running = opening?.takeIf { it.task.isActive } ?: break
            val done = result(running)
            if (running.info == info) return done
        }
        val mine = Opening(info, scope.async { reallyOpen(info, jellyfin, server) })
        opening = mine
        return result(mine)
    }

    /** Waits for the opening in progress, if there is one. */
    suspend fun settled() {
        opening?.let { result(it) }
    }

    /** False when the opening was called off by [close]. */
    private suspend fun result(opening: Opening): Boolean = try {
        opening.task.await()
    } catch (_: CancellationException) {
        currentCoroutineContext().ensureActive()
        false
    }

    private suspend fun reallyOpen(info: BridgeInfo, jellyfin: String, server: String): Boolean {
        val old = tunnel
        val oldServer = serverUrl
        if (old != null && oldServer != null && openedWith == info && old.answers(oldServer)) return true
        // Closed (unpaired, signed out) while it was being checked: it stays closed.
        currentCoroutineContext().ensureActive()
        drop()
        state = State.Connecting
        val tunnel = BridgeTunnel(info, relay())
        tunnel.onProblem = { message -> scope.launch { problem = message } }
        return try {
            val ports = tunnel.start()
            val jellyfinPort = ports[JadeBridge.Target.JELLYFIN] ?: error("no port")
            val serverPort = ports[JadeBridge.Target.SERVER] ?: error("no port")
            this.tunnel = tunnel
            openedWith = info
            state = State.Open(JadeBridge.local(jellyfin, jellyfinPort), JadeBridge.local(server, serverPort))
            watchPath()
            true
        } catch (e: CancellationException) {
            // [close] has already set the state.
            stop(tunnel)
            throw e
        } catch (e: Throwable) {
            stop(tunnel)
            state = State.Failed(tr("Non raggiungo Jade-Server: %s", e.message ?: tr("errore")))
            false
        }
    }

    fun close() {
        opening?.task?.cancel()
        opening = null
        drop()
    }

    /** Forgets the tunnel at once; a dead one can take a while to stop, and nobody waits for it. */
    private fun drop() {
        pathJob?.cancel()
        pathJob = null
        tunnel?.let(::stop)
        tunnel = null
        openedWith = null
        state = State.Closed
        path = null
        problem = null
    }

    private fun stop(tunnel: BridgeTunnel) {
        scope.launch(Dispatchers.IO) { tunnel.stop() }
    }

    private fun watchPath() {
        pathJob?.cancel()
        pathJob = scope.launch {
            while (isActive) {
                path = tunnel?.path() ?: return@launch
                delay(5_000)
            }
        }
    }
}
