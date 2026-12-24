package me.paluello.jade.bridge

import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointBuilder
import computer.iroh.EndpointTicket
import computer.iroh.RelayMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.paluello.jade.core.http.OkHttpTransport
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.server.BridgeInfo
import me.paluello.jade.core.server.JadeBridge
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.JadeServerError
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/** How the phone reaches Jade-Server right now. */
data class BridgePath(val isRelay: Boolean, val rttMs: Int) {
    val text: String get() = (if (isRelay) tr("tramite relay") else tr("diretto")) + ", $rttMs ms"
}

/**
 * Two tiny listeners on this phone (127.0.0.1 only), one for Jellyfin and one for Jade-Server. Every
 * connection the app opens to them travels inside an iroh stream to Jade-Server at home, which passes it on
 * (bridge protocol `jade/bridge/1`). Jellyfin itself stays closed to the internet.
 */
class BridgeTunnel(private val info: BridgeInfo, private val relay: String?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val link = BridgeLink(info, relay)
    private val sockets = mutableListOf<ServerSocket>()
    /** Tells the screen what went wrong with the last connection. */
    var onProblem: (String) -> Unit = {}

    /** Dials Jade-Server, then opens the two listeners. Returns their ports. */
    suspend fun start(): Map<JadeBridge.Target, Int> = withContext(Dispatchers.IO) {
        link.connection()
        JadeBridge.Target.entries.associateWith { listen(it) }
    }

    /**
     * Whether Jade-Server really answers at the other end. Android can cut the sockets of an app left in the
     * background, and iroh can lose its way after a change of network, with nothing to say so: the only way
     * to know is to ask. [server] is the local address that stands for Jade-Server.
     */
    suspend fun answers(server: String): Boolean {
        val listening = synchronized(sockets) { sockets.isNotEmpty() && sockets.none { it.isClosed } }
        return listening && JadeServerClient(server, transport = OkHttpTransport(), timeoutSeconds = 8).isAnswering()
    }

    suspend fun stop() {
        synchronized(sockets) { sockets.forEach { runCatching { it.close() } }; sockets.clear() }
        scope.cancel()
        link.close()
    }

    /** Direct or through a relay, with the round trip, for Impostazioni › Connessione. */
    fun path(): BridgePath? = link.path()

    private fun listen(target: JadeBridge.Target): Int {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        synchronized(sockets) { sockets.add(server) }
        scope.launch {
            while (isActive) {
                val client = try { server.accept() } catch (_: Exception) { break }
                launch { carry(client, target) }
            }
        }
        return server.localPort
    }

    /** One local connection, carried both ways through one iroh stream until either side closes. */
    private suspend fun carry(client: Socket, target: JadeBridge.Target) {
        val stream: BiStream = try {
            link.openStream()
        } catch (e: CancellationException) {
            client.close(); throw e
        } catch (e: Exception) {
            onProblem(tr("Non raggiungo Jade-Server: %s", e.message ?: tr("errore")))
            client.close()
            return
        }
        val send = stream.send()
        val recv = stream.recv()
        val input: InputStream
        val output: OutputStream
        try {
            input = client.getInputStream()
            output = client.getOutputStream()
            send.writeAll(JadeBridge.header(info.token, target))
            var buffer = ByteArray(0)
            var parsed: Pair<JadeBridge.Reply, ByteArray>? = null
            while (parsed == null) {
                val data = recv.read(CHUNK.toUInt())
                if (data.isEmpty()) throw JadeServerError.Unreachable
                buffer += data
                parsed = JadeBridge.reply(buffer)
            }
            if (!parsed.first.ok) {
                onProblem(parsed.first.message ?: tr("Jade-Server ha rifiutato il collegamento."))
                client.close()
                return
            }
            if (parsed.second.isNotEmpty()) output.write(parsed.second)
        } catch (e: CancellationException) {
            client.close(); throw e
        } catch (_: Exception) {
            onProblem(tr("Il collegamento con casa si è interrotto."))
            client.close()
            return
        }
        coroutineScope {
            // Phone → home.
            launch(Dispatchers.IO) {
                val chunk = ByteArray(CHUNK)
                try {
                    while (true) {
                        val n = input.read(chunk)
                        if (n < 0) break
                        if (n > 0) send.writeAll(chunk.copyOf(n))
                    }
                } catch (_: Exception) {}
                runCatching { send.finish() }
            }
            // Home → phone.
            launch(Dispatchers.IO) {
                try {
                    while (true) {
                        val data = recv.read(CHUNK.toUInt())
                        if (data.isEmpty()) break
                        output.write(data)
                        output.flush()
                    }
                } catch (_: Exception) {}
                runCatching { client.shutdownOutput() }
            }
        }
        runCatching { recv.stop(0u) }
        runCatching { client.close() }
    }

    companion object {
        private const val CHUNK = 64 * 1024

        /** Pairs this phone with a code from the server's /pair page: returns the bridge token. */
        suspend fun pair(invite: JadeBridge.PairInvite, relay: String?): String = withContext(Dispatchers.IO) {
            val endpoint = bind(relay)
            try {
                val ticket = EndpointTicket.fromString(invite.ticket)
                val connection = endpoint.connect(ticket.endpointAddr(), JadeBridge.alpn)
                val stream = connection.openBi()
                stream.send().writeAll(JadeBridge.pairHeader(invite.code))
                val recv = stream.recv()
                var buffer = ByteArray(0)
                while (true) {
                    val data = recv.read(CHUNK.toUInt())
                    if (data.isEmpty()) throw JadeServerError.Unreachable
                    buffer += data
                    val parsed = JadeBridge.reply(buffer) ?: continue
                    val token = parsed.first.token
                    if (!parsed.first.ok || token == null) throw JadeServerError.Api("pair_refused", parsed.first.message ?: "")
                    return@withContext token
                }
                @Suppress("UNREACHABLE_CODE") ""
            } finally {
                runCatching { endpoint.shutdown() }
            }
        }

        /** An iroh endpoint with n0's settings, through the person's own relay when they set one. */
        suspend fun bind(relay: String?): Endpoint {
            val builder = EndpointBuilder()
            builder.applyN0()
            if (!relay.isNullOrBlank()) builder.relayMode(RelayMode.customFromUrls(listOf(relay)))
            return builder.bind()
        }
    }
}

/** The iroh connection to Jade-Server, dialled again when it drops (a new network, the phone asleep). */
private class BridgeLink(private val info: BridgeInfo, private val relay: String?) {
    private val mutex = Mutex()
    private var endpoint: Endpoint? = null
    @Volatile private var current: Connection? = null

    suspend fun connection(): Connection = mutex.withLock {
        current?.let { return it }
        val ticket = info.ticket ?: throw JadeServerError.Unreachable
        val endpoint = endpoint ?: BridgeTunnel.bind(relay).also { endpoint = it }
        val connection = endpoint.connect(EndpointTicket.fromString(ticket).endpointAddr(), JadeBridge.alpn)
        current = connection
        connection
    }

    /** A new stream; if the connection died, dials once more and tries again. */
    suspend fun openStream(): BiStream = try {
        connection().openBi()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        current = null
        connection().openBi()
    }

    fun path(): BridgePath? {
        val paths = runCatching { current?.paths() }.getOrNull() ?: return null
        val path = paths.firstOrNull { it.isSelected } ?: paths.firstOrNull() ?: return null
        return BridgePath(path.isRelay, path.rttMs.toInt())
    }

    suspend fun close() {
        runCatching { current?.close(0, "bye".encodeToByteArray()) }
        current = null
        runCatching { endpoint?.shutdown() }
        endpoint = null
    }
}
