package me.paluello.jade.bridge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.server.BridgeInfo
import me.paluello.jade.core.server.JadeBridge

/**
 * The iroh link to Jade-Server: open whenever Jade-Server is paired, at home and away. Jade-Server's own
 * calls always go through it; Jellyfin goes through it when home does not answer (or always, if chosen).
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

    /** Opens the tunnel (once). [jellyfin] and [server] are the home addresses whose paths the local ones keep. */
    suspend fun open(info: BridgeInfo, jellyfin: String, server: String): Boolean {
        if (isOpen && openedWith == info) return true
        if (isOpen) close()
        state = State.Connecting
        problem = null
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
            tunnel.stop(); state = State.Closed; throw e
        } catch (e: Throwable) {
            tunnel.stop()
            state = State.Failed(tr("Non raggiungo Jade-Server: %s", e.message ?: tr("errore")))
            false
        }
    }

    suspend fun close() {
        pathJob?.cancel()
        pathJob = null
        val tunnel = this.tunnel
        this.tunnel = null
        openedWith = null
        state = State.Closed
        path = null
        problem = null
        tunnel?.stop()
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
