package me.paluello.jade.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.core.server.BridgeInfo
import me.paluello.jade.core.server.DemoServerTransport
import me.paluello.jade.core.server.DirectWay
import me.paluello.jade.core.server.HiddenSuggestion
import me.paluello.jade.core.server.MixDetail
import me.paluello.jade.core.server.MixOptions
import me.paluello.jade.core.server.MixSeed
import me.paluello.jade.core.server.MixSummary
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
import me.paluello.jade.core.server.directCandidates
import me.paluello.jade.core.server.findDirect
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

    /** How to reach the server through iroh (server 1.5+), from GET /bridge or from pairing with a code. */
    var bridgeInfo by mutableStateOf<BridgeInfo?>(null); private set
    /**
     * Where a paired Jade-Server is called now: directly, or at the bridge's local address (see BridgeModel).
     * Null: the saved address.
     */
    var bridgeUrl by mutableStateOf<String?>(null); private set
    /** Paired and reached without iroh: on the home network or through a VPN. */
    var isDirect by mutableStateOf(false); private set
    /** Puts the way to the server back in order when a call finds nobody (see `AppModel.reopenBridge`). */
    var reopenBridge: (suspend () -> String?)? = null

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
        secrets.read(BRIDGE_KEY)?.let { saved -> bridgeInfo = runCatching { json.decodeFromString(BridgeInfo.serializer(), saved) }.getOrNull() }
        val saved = secrets.read(KEY) ?: return
        link = runCatching { json.decodeFromString(JadeServerLink.serializer(), saved) }.getOrNull()
    }

    /** Keeps how to reach the server through iroh. */
    fun saveBridge(info: BridgeInfo) {
        if (info == bridgeInfo) return
        secrets.write(BRIDGE_KEY, json.encodeToString(BridgeInfo.serializer(), info))
        bridgeInfo = info
    }

    /** The way for every call from now on; null goes back to the saved address. */
    fun useBridge(url: String?, direct: Boolean = false) {
        bridgeUrl = url
        isDirect = direct && url != null
    }

    /** The paired Jade-Server at an address of its own, without iroh. */
    suspend fun findDirect(info: BridgeInfo, saved: String, jellyfin: String?): DirectWay? =
        JadeServerClient.findDirect(JadeServerClient.directCandidates(saved, jellyfin), info.token, transport)

    /** At home, asks for the bridge (server 1.5+) so the next calls can go through iroh. */
    suspend fun refreshBridge() {
        if (isDemo || !isConnected || bridgeUrl != null) return
        val info = try { perform { it.bridge() } } catch (e: CancellationException) { throw e } catch (_: Exception) { return }
        if (info.isUsable) saveBridge(info)
    }

    val client: JadeServerClient? get() = link?.let {
        JadeServerClient(bridgeUrl ?: it.baseUrl, it.token, transport, recover = if (bridgeInfo == null) null else reopenBridge)
    }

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

    /** [url] is where to call now; [home] is the address to save (they differ only through the bridge). */
    suspend fun connectTo(url: String, home: String? = null) {
        val session = jellyfinSession() ?: throw JadeServerError.Unauthorized
        val client = JadeServerClient(url, transport = transport)
        health = client.health()
        val signedIn = client.signIn(session.accessToken)
        val newLink = signedIn.copy(baseUrl = home ?: signedIn.baseUrl)
        secrets.write(KEY, json.encodeToString(JadeServerLink.serializer(), newLink))
        link = newLink
        discovery = Discovery.Idle
        refreshSummary()
        refreshBridge()
    }

    fun disconnect() {
        if (isDemo) return
        secrets.delete(KEY)
        secrets.delete(BRIDGE_KEY)
        bridgeInfo = null
        useBridge(null)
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
    suspend fun mixes(): List<MixSummary> = perform { it.mixes() }
    suspend fun mix(id: String): MixDetail = perform { it.mix(id) }
    suspend fun refreshMix(id: String): MixDetail = perform { it.refreshMix(id) }
    suspend fun mixOptions(): MixOptions = perform { it.mixOptions() }
    suspend fun createMix(mood: String?, seed: MixSeed?, minutes: Int): MixDetail = perform { it.createMix(mood, seed, minutes) }
    suspend fun deleteMix(id: String) = perform { it.deleteMix(id) }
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

    /** Runs a call for the screens, with errors that suit how the server is reached. */
    suspend fun <T> perform(call: suspend (JadeServerClient) -> T): T = try {
        signedIn(call)
    } catch (e: JadeServerError.Unreachable) {
        // Paired: it is reached from any network, so "the same network" would be wrong advice.
        throw if (bridgeInfo != null) JadeServerError.PairedUnreachable else e
    }

    /** Runs a call; if the server's access expired, signs in again with the Jellyfin session and retries once. */
    private suspend fun <T> signedIn(call: suspend (JadeServerClient) -> T): T {
        val c = client ?: throw JadeServerError.Unauthorized
        return try {
            call(c)
        } catch (e: JadeServerError.Unauthorized) {
            val l = link ?: throw JadeServerError.Unauthorized
            // Only a real refusal forgets the link. Any other error (away from home, server restarting)
            // is thrown as it is and the link stays.
            try {
                connectTo(bridgeUrl ?: l.baseUrl, l.baseUrl)
            } catch (e: JadeServerError.Unauthorized) {
                disconnect()
                throw e
            }
            call(client ?: throw JadeServerError.Unauthorized)
        }
    }

    private companion object {
        const val KEY = "jadeserver.link"
        const val BRIDGE_KEY = "jadeserver.bridge"
    }
}
