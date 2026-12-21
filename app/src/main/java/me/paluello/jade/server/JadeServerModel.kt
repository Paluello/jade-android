package me.paluello.jade.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.core.server.DemoServerTransport
import me.paluello.jade.core.server.HiddenSuggestion
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.JadeServerError
import me.paluello.jade.core.server.JadeServerLink
import me.paluello.jade.core.server.LibraryCheckup
import me.paluello.jade.core.server.LibraryHealth
import me.paluello.jade.core.server.LyricsChanges
import me.paluello.jade.core.server.LyricsReport
import me.paluello.jade.core.server.MovedCopy
import me.paluello.jade.core.server.TrashItem
import me.paluello.jade.core.server.PlayUpload
import me.paluello.jade.core.server.PlaysSummary
import me.paluello.jade.core.server.RequestSummary
import me.paluello.jade.core.server.ServerHealth
import me.paluello.jade.core.server.SuggestionList
import me.paluello.jade.data.SecretStore
import kotlinx.serialization.json.Json

/**
 * The optional link to Jade-Server: finding it, connecting with the Jellyfin session the app already has,
 * and the count of requests waiting for the person. Without a link, nothing in the app depends on it.
 */
class JadeServerModel(
    private val secrets: SecretStore,
    private var transport: HttpTransport,
    private val jellyfinSession: () -> JellyfinSession?,
) {
    sealed interface Discovery {
        data object Idle : Discovery
        data object Searching : Discovery
        data class Found(val url: String) : Discovery
        data object NotFound : Discovery
    }

    var link by mutableStateOf<JadeServerLink?>(null); private set
    var health by mutableStateOf<ServerHealth?>(null); private set
    var discovery by mutableStateOf<Discovery>(Discovery.Idle); private set
    var summary by mutableStateOf(RequestSummary()); private set

    val isConnected: Boolean get() = link != null

    private val json = Json { ignoreUnknownKeys = true }

    private var isDemo = false

    /** Reads the saved link. In the demo mode (screenshots) a pretend server answers, already connected. */
    fun start(demo: Boolean = false) {
        if (demo) {
            isDemo = true
            transport = DemoServerTransport()
            link = DemoServerTransport.link
            return
        }
        val saved = secrets.read(KEY) ?: return
        link = runCatching { json.decodeFromString(JadeServerLink.serializer(), saved) }.getOrNull()
    }

    val client: JadeServerClient? get() = link?.let { JadeServerClient(it, transport) }

    /** Looks for Jade-Server on the same machine as Jellyfin (port 8484). */
    suspend fun discover() {
        val jellyfin = jellyfinSession()?.baseUrl
        if (isConnected || jellyfin == null) return
        discovery = Discovery.Searching
        val found = JadeServerClient.find(JadeServerClient.guesses(jellyfin), transport)
        if (found != null) {
            health = found.second
            discovery = Discovery.Found(found.first)
        } else {
            discovery = Discovery.NotFound
        }
    }

    /** Jade-Server next to Jellyfin: connects on its own at launch (no "Collega" to tap). */
    suspend fun connectIfFound() {
        if (isDemo || isConnected) return
        discover()
        val found = discovery as? Discovery.Found ?: return
        try { connectTo(found.url) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    /** Connects to an address the person typed. */
    suspend fun connect(address: String) {
        val urls = JadeServerClient.candidates(address)
        val found = JadeServerClient.find(urls, transport) ?: throw JadeServerError.Unreachable
        connectTo(found.first)
    }

    suspend fun connectTo(url: String) {
        val session = jellyfinSession() ?: throw JadeServerError.Unauthorized
        val client = JadeServerClient(url, transport = transport)
        health = client.health()
        val newLink = client.signIn(session.accessToken)
        secrets.write(KEY, json.encodeToString(JadeServerLink.serializer(), newLink))
        link = newLink
        discovery = Discovery.Idle
        refreshSummary()
    }

    fun disconnect() {
        if (isDemo) return
        secrets.delete(KEY)
        link = null
        health = null
        summary = RequestSummary()
        discovery = Discovery.Idle
    }

    suspend fun refreshHealth() {
        val c = client ?: return
        health = runCatching { c.health() }.getOrNull()
    }

    suspend fun refreshSummary() {
        if (!isConnected) return
        try { summary = perform { it.summary() } } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    // Suggestions
    suspend fun forYou(limit: Int = 40): SuggestionList = perform { it.forYou(limit) }
    suspend fun rediscover(limit: Int = 20): SuggestionList = perform { it.rediscover(limit) }
    suspend fun radio(trackId: String? = null, albumId: String? = null, artist: String? = null): SuggestionList =
        perform { it.radio(trackId, albumId, artist) }
    suspend fun hide(kind: String, key: String, label: String) = perform { it.hide(kind, key, label) }
    suspend fun unhide(item: HiddenSuggestion) = perform { it.unhide(item.kind, item.key) }
    suspend fun hidden(): List<HiddenSuggestion> = perform { it.hidden() }
    suspend fun libraryHealth(): LibraryHealth = perform { it.libraryHealth() }
    suspend fun playsSummary(): PlaysSummary = perform { it.playsSummary() }
    suspend fun indexLibrary() = perform { it.indexLibrary() }
    suspend fun libraryCheckup(): LibraryCheckup = perform { it.libraryCheckup() }
    suspend fun moveToTrash(folders: List<String>): List<MovedCopy> = perform { it.moveToTrash(folders) }
    suspend fun trash(): List<TrashItem> = perform { it.trash() }
    suspend fun restore(item: TrashItem) = perform { it.restore(item) }

    // Lyrics (server 1.4 and later; older servers answer 404 and the app goes on as before)
    suspend fun lyricsReport(trackId: String): LyricsReport = perform { it.lyricsReport(trackId) }
    suspend fun lyricsChanges(since: String?): LyricsChanges = perform { it.lyricsChanges(since) }
    suspend fun sendLyricsSignal(trackId: String) { perform { it.sendLyricsSignal(trackId) } }

    /** Sends finished plays to the server, signing in again if needed. */
    suspend fun sendPlays(plays: List<PlayUpload>) { perform { it.sendPlays(plays) } }

    /** Runs a call; if the server's access expired, signs in again with the Jellyfin session and retries once. */
    suspend fun <T> perform(call: suspend (JadeServerClient) -> T): T {
        val c = client ?: throw JadeServerError.Unauthorized
        return try {
            call(c)
        } catch (e: JadeServerError.Unauthorized) {
            val l = link ?: throw JadeServerError.Unauthorized
            // Only a real refusal forgets the link. Any other error (away from home, server restarting)
            // is thrown as it is and the link stays.
            try {
                connectTo(l.baseUrl)
            } catch (e: JadeServerError.Unauthorized) {
                disconnect()
                throw e
            }
            call(client ?: throw JadeServerError.Unauthorized)
        }
    }

    private companion object {
        const val KEY = "jadeserver.link"
    }
}
