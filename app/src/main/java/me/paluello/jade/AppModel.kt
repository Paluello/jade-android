package me.paluello.jade

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import me.paluello.jade.core.http.OkHttpTransport
import me.paluello.jade.core.i18n.AppLanguage
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.ClientIdentity
import me.paluello.jade.core.jellyfin.DiscoveredServer
import me.paluello.jade.core.jellyfin.JellyfinClient
import me.paluello.jade.core.jellyfin.JellyfinError
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.core.jellyfin.JellyfinUrls
import me.paluello.jade.core.jellyfin.Lyrics
import me.paluello.jade.core.jellyfin.ServerDiscovery
import me.paluello.jade.core.jam.JamGuest
import me.paluello.jade.core.jam.JamInvite
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamTrack
import me.paluello.jade.jam.JamGuestModel
import me.paluello.jade.jam.JamHostModel
import me.paluello.jade.core.server.PlayUpload
import me.paluello.jade.core.server.SuggestionList
import me.paluello.jade.core.covers.CoverRef
import me.paluello.jade.covers.CoverLibrary
import me.paluello.jade.data.Album
import me.paluello.jade.data.Artist
import me.paluello.jade.data.Library
import me.paluello.jade.data.LibrarySync
import me.paluello.jade.data.JellyfinLibrarySource
import me.paluello.jade.data.LyricsIndexer
import me.paluello.jade.data.PlaylistSync
import me.paluello.jade.data.SecretStore
import me.paluello.jade.data.Settings
import me.paluello.jade.data.StoredLyrics
import me.paluello.jade.data.SyncKind
import me.paluello.jade.data.SyncProgress
import me.paluello.jade.data.Track
import me.paluello.jade.data.seedDemoLibrary
import me.paluello.jade.downloads.DownloadManager
import me.paluello.jade.player.PlayerModel
import me.paluello.jade.server.JadeServerModel
import me.paluello.jade.bridge.BridgeModel
import me.paluello.jade.bridge.BridgeTunnel
import me.paluello.jade.core.server.BridgeInfo
import me.paluello.jade.core.server.JadeBridge
import me.paluello.jade.core.server.JadeServerError
import java.net.Inet4Address

/** A page to open in the current tab, asked for from outside it (player, song menus). */
sealed interface AppRoute {
    data class AlbumPage(val id: String) : AppRoute
    data class ArtistPage(val id: String) : AppRoute
}

/**
 * App-wide state: the signed-in session, the local database and the background sync.
 * The UI reads the library only from the database; sync failures never block it.
 */
class AppModel(private val context: Context) {
    sealed interface Phase {
        data object Starting : Phase
        data object SignedOut : Phase
        data class SignedIn(val library: Library) : Phase
        data class Failed(val message: String) : Phase
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var phase: Phase by mutableStateOf(Phase.Starting)
        private set
    var hasNetwork by mutableStateOf(true)
        private set
    /** On mobile data or a hotspot: covers nobody is looking at wait for Wi-Fi. */
    private var networkIsMetered = true
    private var serverUnreachable by mutableStateOf(false)
    /** No network or the server can't be reached: the app shows what is on the device. */
    val isOffline: Boolean get() = !hasNetwork || serverUnreachable
    var isSyncing by mutableStateOf(false)
        private set
    var syncProgress by mutableStateOf<SyncProgress?>(null)
        private set
    /** Full walk or only what changed; null while Jade is still asking Jellyfin which one is needed. */
    var syncKind by mutableStateOf<SyncKind?>(null)
        private set
    /**
     * The session in use: the saved one at home, or the same one with the bridge's local address away
     * from home (see [checkRoute]). Everything that talks to Jellyfin reads this one.
     */
    var session by mutableStateOf<JellyfinSession?>(null)
        private set
    /** The saved session, with Jellyfin's real address. */
    private var homeSession by mutableStateOf<JellyfinSession?>(null)
    /** Signed in from away: Jellyfin's home address is not known yet (only the bridge reaches it). */
    val homeIsUnknown: Boolean get() = homeSession?.homeIsUnknown == true
    /** Jellyfin's address at home, for Impostazioni (the session may hold the bridge's local one). */
    val homeServerAddress: String?
        get() = homeSession?.takeIf { !it.homeIsUnknown }?.let { runCatching { java.net.URI(it.baseUrl) }.getOrNull() }?.let { u ->
            if (u.port > 0) "${u.host}:${u.port}" else u.host
        }
    /** The Jade-Server pairing guide: after the first sign-in, or opened from a jade://pair link. */
    var showsServerSetup by mutableStateOf(false)
    /** The guide opens at "Come si installa" (from a greyed-out page). */
    var serverSetupInstall by mutableStateOf(false)
    var pendingPairInvite by mutableStateOf<JadeBridge.PairInvite?>(null)
    /** Songs with lyrics on the device (shown in Account). */
    var lyricsCount by mutableStateOf(0)
        private set
    var pendingRoute by mutableStateOf<AppRoute?>(null)

    val settings = Settings(context)
    private val secrets = SecretStore(context)
    val transport = OkHttpTransport()

    val identity = ClientIdentity(
        deviceName = Build.MODEL ?: "Android",
        deviceId = settings.deviceId,
        appVersion = BuildConfig.VERSION_NAME,
    )

    val player = PlayerModel(context, settings)
    val downloads = DownloadManager(context)
    /** Covers and artist photos, kept on the device. */
    val covers = CoverLibrary(context, scope, session = { if (isOffline) null else session }, mayFill = { !networkIsMetered })
    /** The optional Jade-Server (album requests). The app works the same without it. */
    val jadeServer = JadeServerModel(secrets, transport) { session }
    /** "Fuori casa": Jellyfin through Jade-Server's iroh bridge when home does not answer. */
    val bridge = BridgeModel(scope) { customRelay }
    /** "Ascolta insieme": the room this phone opens, and the one it joins as a guest. */
    val jamHost = JamHostModel(this, scope)
    val jamGuest = JamGuestModel(context, scope) { customRelay }
    /** "Entra con un invito": from a jade://jam link (QR) or from the welcome screen; null when closed. */
    var jamJoin by mutableStateOf<JamJoinRequest?>(null)
    /** Asked to play own music while a guest in a Jam: the app asks whether to leave it first. */
    var asksToLeaveJam by mutableStateOf(false)
    /** host | guest: the demo is in a Jam, on either side (screenshots). */
    var demoJam: String? = null
    /** The name the others see in a room; Jellyfin's user name when empty. */
    var jamName by mutableStateOf(settings.prefs.getString(JAM_NAME_KEY, null) ?: "")
        private set

    fun saveJamName(name: String) {
        jamName = name.trim()
        settings.prefs.edit().putString(JAM_NAME_KEY, jamName).apply()
    }
    private var routeJob: Job? = null
    private var retryJob: Job? = null

    val library: Library? get() = (phase as? Phase.SignedIn)?.library

    private var syncJob: Job? = null
    private var lyricsJob: Job? = null
    private var reportJob: Job? = null
    private var reportAgain = false
    private var smartShuffleJob: Job? = null
    private val lyricsCache = mutableMapOf<String, Lyrics?>()
    private var started = false

    /** Demo mode: a sample library, no server. For screenshots. */
    var isDemo = false
        private set

    /** [onboarding]: the demo opens the first run instead of the library. */
    fun start(demo: Boolean, onboarding: Boolean = false) {
        if (started) return
        started = true
        isDemo = demo
        // iroh's DNS resolver reads Android's network settings through this (once, before any endpoint).
        runCatching { computer.iroh.IrohAndroid.installAndroidContext(context.applicationContext) }
        watchNetwork()
        jadeServer.start(demo)
        jadeServer.reopenBridge = { reopenBridge() }
        player.coverOnDevice = { covers.closest(CoverRef(it.id, it.imageTag), COVER_PIXELS) }
        player.cover = { covers.best(CoverRef(it.id, it.imageTag), COVER_PIXELS) }
        downloads.onDownload = { keepDownloadedCovers() }
        player.onPlayFinished = { reportPlays() }
        player.onNeedSuggestions = { refillSmartShuffle() }
        player.isBlocked = { jamGuest.isActive }
        player.onToggleLike = { player.current?.let { scope.launch { toggleFavorite(it) } } }
        scope.launch {
            if (demo && onboarding) {
                phase = Phase.SignedOut
                return@launch
            }
            if (demo) {
                try {
                    val library = Library.inMemory(context)
                    library.seedDemoLibrary()
                    session = JellyfinSession("https://demo.invalid", "demo", "demo", "mattia", "demo")
                    phase = Phase.SignedIn(library)
                    val tracks = library.dao.tracksOfAlbum("demo-al-bigthief")
                    player.showPreview(tracks, 4, library.dao.album("demo-al-bigthief"))
                    if (demoJam == "host") jamHost.showDemo()
                    if (demoJam == "guest") {
                        val queue = tracks.drop(4) + library.dao.tracksOfAlbum("demo-al-smiths").take(5)
                        jamGuest.showDemo(JamRoomState(
                            hostName = "Mattia",
                            queue = queue.map {
                                JamTrack(it.id, it.name, it.artistNames ?: it.albumArtistName, albumId = it.albumId, durationSeconds = it.durationSeconds)
                            },
                            currentIndex = 0, isPlaying = true, positionSeconds = player.currentTime,
                            hostTimeMs = me.paluello.jade.jam.JamNetwork.nowMs(),
                            addedBy = queue.indices.map { if (it == 2) "Giulia" else if (it == 4) "Tommaso" else null },
                            guests = listOf(JamGuest("g1", "Giulia"), JamGuest("g2", "Tommaso")),
                        ))
                    }
                    jadeServer.refreshHealth()
                    jadeServer.refreshSummary()
                } catch (e: Exception) {
                    phase = Phase.Failed(e.message ?: tr("Errore"))
                }
                return@launch
            }
            try {
                val saved = loadSession()
                if (saved != null) {
                    session = saved
                    homeSession = saved
                    val library = openLibrary(saved)
                    phase = Phase.SignedIn(library)
                    configurePlayer()
                    downloads.start(library, saved)
                    // Plays left open when the app was closed mid-song: close them before anything plays.
                    runCatching { library.closeOpenPlays() }
                    syncInBackground()
                    reportPlays()
                    jadeServer.connectIfFound()
                    checkRoute()
                } else {
                    // A jade://pair link that opened the app: the first run picks it up.
                    showsServerSetup = false
                    phase = Phase.SignedOut
                }
            } catch (e: Exception) {
                phase = Phase.Failed(e.message ?: tr("Errore"))
            }
        }
    }

    /** The app came back to the foreground. */
    fun onForeground() {
        syncInBackground()
        reportPlays()
        checkRoute()
    }

    private fun loadSession(): JellyfinSession? =
        secrets.read(SESSION_KEY)?.let { runCatching { json.decodeFromString(JellyfinSession.serializer(), it) }.getOrNull() }

    private suspend fun openLibrary(session: JellyfinSession): Library {
        val library = Library.open(context)
        library.claim("${session.serverId}/${session.userId}")
        return library
    }

    private fun watchNetwork() {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        hasNetwork = manager.activeNetwork != null
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    if (!hasNetwork) {
                        hasNetwork = true
                        serverUnreachable = false
                        syncInBackground()
                        reportPlays()
                        downloads.kick()
                    }
                    // A new network (home Wi-Fi ⇄ mobile data): the way to Jellyfin may have changed.
                    lastHomeSearch = 0L
                    checkRoute()
                }
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                scope.launch {
                    val leftMetered = networkIsMetered && !metered
                    networkIsMetered = metered
                    if (leftMetered) fillCovers()
                }
            }

            override fun onLost(network: Network) {
                scope.launch { hasNetwork = manager.activeNetwork != null && manager.activeNetwork != network }
            }
        })
    }

    // region Sign in

    fun client(session: JellyfinSession) = JellyfinClient(session, identity, transport)

    /** Checks that a Jellyfin server answers at [address]; returns its name. */
    suspend fun checkServer(address: String): String = JellyfinClient.connect(address, identity, transport).second.serverName

    /** Connects, signs in and stores the session. Throws [JellyfinError] for the login form to show. */
    suspend fun signIn(address: String, username: String, password: String) {
        if (awayInfo != null) {
            // Started with Jade-Server, then chose the address instead.
            awayInfo = null
            bridge.close()
        }
        val (client, _) = JellyfinClient.connect(address, identity, transport)
        val newSession = client.authenticate(username, password)
        saveSession(newSession)
        session = newSession
        homeSession = newSession
        val library = openLibrary(newSession)
        phase = Phase.SignedIn(library)
        configurePlayer()
        downloads.start(library, newSession)
        syncInBackground()
        scope.launch {
            jadeServer.connectIfFound()
            // No Jade-Server yet: the guide offers to pair one (it can be skipped).
            if (!jadeServer.isConnected) showsServerSetup = true else checkRoute()
        }
    }

    /** Signs out at once (the login screen shows right away), then cleans up. */
    fun signOut() {
        scope.launch { jamHost.close() }
        player.stop()
        val running = syncJob
        running?.cancel()
        lyricsJob?.cancel()
        val library = this.library
        secrets.delete(SESSION_KEY)
        jadeServer.disconnect()
        routeJob?.cancel(); routeJob = null
        retryJob?.cancel(); retryJob = null
        jellyfinViaBridge = false
        bridge.close()
        session = null
        homeSession = null
        serverUnreachable = false
        lyricsCache.clear()
        settings.prefs.edit().remove(LYRICS_CHANGES_KEY).apply()
        phase = Phase.SignedOut
        scope.launch {
            downloads.reset()
            covers.reset()
            running?.join()
            lyricsCount = 0
            // If this fails, `claim` at the next sign-in still erases what is left.
            runCatching { library?.eraseLibrary() }
        }
    }

    /** Looks for Jellyfin servers on the Wi-Fi network. */
    suspend fun discoverServers(): List<DiscoveredServer> {
        val hosts = mutableListOf<String>()
        localAddress()?.let { (ip, mask) -> hosts += ServerDiscovery.subnetHosts(ip, mask) }
        return ServerDiscovery.discover(hosts, identity, transport)
    }

    private fun localAddress(): Pair<String, String>? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = manager.activeNetwork ?: return null
        val caps = manager.getNetworkCapabilities(network)
        if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        val props: LinkProperties = manager.getLinkProperties(network) ?: return null
        val link = props.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        return link.address.hostAddress!! to ServerDiscovery.netmask(link.prefixLength)
    }

    // endregion

    // region Images

    val avatarUrl: String? get() = session?.let { JellyfinUrls.userImage(it, 200) }

    /** Brings the missing covers onto the device, on Wi-Fi. [synced]: right after the library was read. */
    private fun fillCovers(synced: Boolean = false) {
        val library = library ?: return
        if (isDemo || isOffline) return
        covers.fill(library, synced)
    }

    /** The covers of the downloaded albums, with the same Wi-Fi rule as the songs. */
    private fun keepDownloadedCovers() {
        val library = library ?: return
        if (isDemo) return
        covers.keepDownloaded(library, allowed = { !downloads.wifiOnly || !networkIsMetered })
    }

    // endregion

    // region Playback

    private fun configurePlayer(): Boolean {
        val s = session ?: return false
        val library = library ?: return false
        player.configure(s, identity.deviceId, library) { downloads.localFile(it) }
        return true
    }

    fun isPlayable(track: Track): Boolean = !isOffline || downloads.states[track.id] == me.paluello.jade.data.Download.DONE

    /** Two musics at once make no sense: own songs start only after leaving the Jam. */
    private fun readyForOwnMusic(): Boolean {
        if (jamGuest.isActive) { asksToLeaveJam = true; return false }
        return configurePlayer()
    }

    /** Offline, only songs on the device can play: the others are skipped. */
    fun play(tracks: List<Track>, startAt: Int = 0, shuffled: Boolean = false, context: String? = null) {
        if (!readyForOwnMusic()) return
        player.playContext = context
        var list = tracks
        var start = startAt
        if (isOffline) {
            val chosen = tracks.getOrNull(startAt)?.id
            list = tracks.filter(::isPlayable)
            start = list.indexOfFirst { it.id == chosen }.coerceAtLeast(0)
        }
        if (list.isEmpty()) return
        // "Casuale" turns shuffle on, as on Spotify; the player then shuffles the rest.
        if (shuffled && player.shuffleMode == PlayerModel.ShuffleMode.OFF) player.setShuffle(PlayerModel.ShuffleMode.ON)
        player.play(list, if (shuffled) list.indices.random() else start)
    }

    fun playNext(tracks: List<Track>) { if (readyForOwnMusic()) player.playNext(tracks.filter(::isPlayable)) }
    fun addToQueue(tracks: List<Track>) { if (readyForOwnMusic()) player.addToQueue(tracks.filter(::isPlayable)) }

    /** Lyrics from Jellyfin, kept in memory for the session. Null when there are none or offline. */
    suspend fun lyrics(track: Track?): Lyrics? {
        if (track == null) return null
        if (isDemo) return demoLyrics(player.currentTime)
        val s = session ?: return null
        if (lyricsCache.containsKey(track.id)) return lyricsCache[track.id]
        // Lyrics already on the device show at once, also offline.
        val stored = runCatching { library?.storedLyrics(track.id) }.getOrNull()
        if (stored is StoredLyrics.Some) {
            lyricsCache[track.id] = stored.lyrics
            return stored.lyrics
        }
        if (isOffline) return null
        return try {
            val value = client(s).lyrics(track.id)
            lyricsCache[track.id] = value
            runCatching { library?.saveLyrics(value, track.id) }
            value
        } catch (e: Exception) {
            null
        }
    }

    private fun demoLyrics(now: Double) = Lyrics(listOf(
        "Accendo la radio sul treno del mattino", "fuori i campi corrono veloci", "ho in tasca una canzone",
        "che non so ancora cantare", "ma la conosco a memoria", "come la strada di casa",
        "le cuffie e il finestrino", "il mondo resta indietro", "e io resto qui con te",
        "la stessa nota, ancora", "fino all'ultima fermata", "fino all'ultima fermata",
        "poi scendo e la canticchio", "a chi passa per la piazza", "nessuno sa le parole",
        "ma tutti tengono il tempo",
    ).mapIndexed { i, text -> Lyrics.Line(text, maxOf(0.0, now + (i - 2) * 8.0)) }, true)

    fun openAlbum(track: Track) {
        val id = track.albumId ?: return
        pendingRoute = AppRoute.AlbumPage(id)
    }

    fun openArtist(track: Track) {
        scope.launch { library?.artistForTrack(track.id)?.let { pendingRoute = AppRoute.ArtistPage(it.id) } }
    }

    /** Likes or unlikes a song on Jellyfin, then locally. On failure the local change is undone. */
    suspend fun toggleFavorite(track: Track) {
        val s = session ?: return
        val library = library ?: return
        val newValue = !(library.dao.track(track.id)?.isFavorite ?: track.isFavorite)
        library.dao.setFavorite(track.id, newValue)
        if (player.current?.id == track.id) player.currentLiked = newValue
        if (isDemo) return
        try {
            client(s).setFavorite(s.userId, track.id, newValue)
        } catch (e: Exception) {
            library.dao.setFavorite(track.id, !newValue)
            if (player.current?.id == track.id) player.currentLiked = !newValue
        }
    }

    sealed interface RadioSeed {
        data class FromTrack(val track: Track) : RadioSeed
        data class FromAlbum(val album: Album) : RadioSeed
        data class FromArtist(val artist: Artist) : RadioSeed
    }

    /**
     * Plays a radio from a song, album or artist: Jade-Server's when connected, otherwise Jellyfin's
     * Instant Mix. False when neither gives anything to play.
     */
    suspend fun startRadio(seed: RadioSeed): Boolean {
        val s = session ?: return false
        val library = library ?: return false
        if (isOffline) return false
        var tracks = emptyList<Track>()
        if (jadeServer.isConnected) {
            val list: SuggestionList? = runCatching {
                when (seed) {
                    is RadioSeed.FromTrack -> jadeServer.radio(trackId = seed.track.id)
                    is RadioSeed.FromAlbum -> jadeServer.radio(albumId = seed.album.id)
                    is RadioSeed.FromArtist -> jadeServer.radio(artist = seed.artist.name)
                }
            }.getOrNull()
            tracks = library.tracks(list?.tracks?.map { it.trackId } ?: emptyList())
        }
        if (tracks.size < 5) {
            val itemId = when (seed) {
                is RadioSeed.FromTrack -> seed.track.id
                is RadioSeed.FromAlbum -> seed.album.id
                is RadioSeed.FromArtist -> seed.artist.id
            }
            runCatching { client(s).instantMix(s.userId, itemId) }.getOrNull()?.let { page ->
                val mix = library.tracks(page.items.map { it.id }).toMutableList()
                if (seed is RadioSeed.FromTrack) {
                    mix.removeAll { it.id == seed.track.id }
                    mix.add(0, seed.track)
                }
                if (mix.size > tracks.size) tracks = mix
            }
        }
        if (tracks.isEmpty()) return false
        play(tracks)
        return true
    }

    /** Smart shuffle: songs close to the one playing, from your library. One request at a time. */
    private fun refillSmartShuffle() {
        if (smartShuffleJob != null || player.shuffleMode != PlayerModel.ShuffleMode.SMART || isOffline) return
        val s = session ?: return
        val library = library ?: return
        val seed = player.current ?: return
        smartShuffleJob = scope.launch {
            try {
                val ids = mutableListOf<String>()
                if (jadeServer.isConnected) runCatching { jadeServer.radio(trackId = seed.id) }.getOrNull()?.let { list -> ids += list.tracks.map { it.trackId } }
                if (ids.size < 5) runCatching { client(s).instantMix(s.userId, seed.id) }.getOrNull()?.let { page -> ids += page.items.map { it.id } }
                player.insertSuggestions(library.tracks(ids).filter(::isPlayable))
            } finally {
                smartShuffleJob = null
            }
        }
    }

    /**
     * Sends finished plays: to Jellyfin the ones that count (its play counts, seen by every app),
     * to Jade-Server all of them when it is connected (for suggestions). Offline they wait on the device.
     */
    fun reportPlays() {
        if (isDemo || isOffline) return
        val s = session ?: return
        val library = library ?: return
        if (reportJob != null) { reportAgain = true; return }
        reportJob = scope.launch {
            try {
                flushPlays(library, s)
            } finally {
                reportJob = null
                if (reportAgain) { reportAgain = false; reportPlays() }
            }
        }
    }

    private suspend fun flushPlays(library: Library, s: JellyfinSession) {
        val client = client(s)
        jellyfin@ while (true) {
            val batch = runCatching { library.dao.playsForJellyfin(100) }.getOrNull() ?: break
            if (batch.isEmpty()) break
            for (play in batch) {
                try {
                    client.markPlayed(s.userId, play.trackId, play.playedAt)
                    library.markSentToJellyfin(play)
                } catch (e: Exception) {
                    break@jellyfin
                }
            }
            if (batch.size < 100) break
        }
        if (!jadeServer.isConnected) return
        while (true) {
            val batch = runCatching { library.dao.playsForServer(500) }.getOrNull() ?: break
            if (batch.isEmpty()) break
            try {
                jadeServer.sendPlays(batch.map { PlayUpload(it.trackId, it.playedAt, it.secondsPlayed, it.durationSeconds, it.skipped, context = it.context) })
                library.dao.markPlaysSentToServer(batch.map { it.id })
            } catch (e: Exception) {
                break
            }
            if (batch.size < 500) break
        }
    }

    // endregion

    // region Sync

    /**
     * Starts a sync unless one is running. [full] walks the whole library ("Aggiorna libreria");
     * otherwise only what changed, switching to a full walk when the number of albums differs.
     */
    fun syncInBackground(full: Boolean = false) {
        if (isDemo || !hasNetwork || syncJob != null) return
        val s = session ?: return
        val library = library ?: return
        val client = client(s)
        val sync = LibrarySync(library, JellyfinLibrarySource(client, s.userId), onProgress = { progress ->
            scope.launch { syncProgress = progress }
        })
        isSyncing = true
        syncKind = if (full) SyncKind.FULL else null
        syncProgress = null
        syncJob = scope.launch {
            try {
                val kind = if (full) SyncKind.FULL else sync.checkedKind()
                syncKind = kind
                sync.run(kind)
                serverUnreachable = false
                // Playlists after the library, so their songs are already there.
                runCatching { PlaylistSync(library, client, s.userId).run() }
                indexLyricsInBackground(library, client)
                fillCovers(synced = true)
            } catch (e: JellyfinError.ServerUnreachable) {
                serverUnreachable = true
                // Home does not answer: maybe we're away, and Jade-Server's bridge can take us there.
                scope.launch { checkRoute() }
            } catch (e: JellyfinError.InvalidCredentials) {
                scope.launch { signOut() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // `TimedOut` lands here too: the server is there, just slow. The local library stays as it is.
                fillCovers()
            } finally {
                isSyncing = false
                syncProgress = null
                syncKind = null
                syncJob = null
            }
        }
    }

    /**
     * Jade-Server adds missing lyrics and replaces wrong ones in Jellyfin: the copies kept on the phone for
     * those songs are forgotten, so the indexer fetches the new ones.
     */
    private suspend fun forgetLyricsChangedByServer(library: Library) {
        if (!jadeServer.isConnected || isDemo) return
        val changes = try { jadeServer.lyricsChanges(settings.prefs.getString(LYRICS_CHANGES_KEY, null)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return }
        try {
            changes.trackIds.chunked(500).forEach { chunk ->
                library.transaction { library.dao.deleteLyrics(chunk); library.dao.clearHasLyrics(chunk) }
            }
            changes.trackIds.forEach { lyricsCache.remove(it) }
            settings.prefs.edit().putString(LYRICS_CHANGES_KEY, changes.until).apply()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
            // Asked again at the next sync.
        }
    }

    /** What the sync is doing, in words: shown in Impostazioni › Libreria. */
    val syncHeadline: String
        get() = when (syncKind) {
            SyncKind.FULL -> tr("Rileggo tutta la libreria")
            SyncKind.DELTA -> tr("Cerco le novità su Jellyfin")
            null -> tr("Mi collego a Jellyfin")
        }

    private fun stepName(kind: me.paluello.jade.core.jellyfin.ItemKind) = when (kind) {
        me.paluello.jade.core.jellyfin.ItemKind.ARTIST -> tr("Artisti")
        me.paluello.jade.core.jellyfin.ItemKind.ALBUM -> tr("Album")
        me.paluello.jade.core.jellyfin.ItemKind.TRACK -> tr("Brani")
    }

    val syncDetail: String
        get() {
            val progress = syncProgress ?: return if (syncKind == null) tr("Controllo cosa è cambiato") else tr("Inizio dagli artisti")
            val what = stepName(progress.kind)
            if (progress.total <= 0) return tr("%s: niente di nuovo", what)
            val f = java.text.NumberFormat.getIntegerInstance(AppLanguage.locale)
            return tr("%s: %s di %s", what, f.format(progress.done), f.format(progress.total))
        }

    /** Fits the title bar of Home and Library: the step and how far the whole sync is. */
    val syncShortLabel: String
        get() {
            val progress = syncProgress ?: return if (syncKind == SyncKind.FULL) tr("Libreria") else tr("Novità")
            return "${stepName(progress.kind)} ${Math.round((syncFraction ?: 0.0) * 100)}%"
        }

    /** 0...1 across the three steps (artists, albums, songs), null before the first page. */
    val syncFraction: Double?
        get() {
            val progress = syncProgress ?: return null
            val step = me.paluello.jade.core.jellyfin.ItemKind.entries.indexOf(progress.kind).coerceAtLeast(0).toDouble()
            val inStep = if (progress.total > 0) progress.done.toDouble() / progress.total else 1.0
            return minOf(1.0, (step + inStep) / me.paluello.jade.core.jellyfin.ItemKind.entries.size)
        }

    // region Connection (home, away through Jade-Server, offline)

    /** How Jellyfin is reached: directly when it answers (automatic), or always through Jade-Server. */
    enum class JellyfinRoute(val raw: String) { AUTOMATIC("automatic"), BRIDGE("bridge") }

    var jellyfinRoute by mutableStateOf(JellyfinRoute.entries.firstOrNull { it.raw == settings.prefs.getString(ROUTE_KEY, null) } ?: JellyfinRoute.AUTOMATIC)
        private set

    fun chooseRoute(route: JellyfinRoute) {
        jellyfinRoute = route
        settings.prefs.edit().putString(ROUTE_KEY, route.raw).apply()
        checkRoute()
    }

    /** A relay of the person's own for iroh (Ascolta insieme and Jade-Server), or null for n0's public ones. */
    var customRelay by mutableStateOf(settings.prefs.getString(RELAY_KEY, null)?.takeIf { it.isNotBlank() })
        private set

    fun setRelay(url: String?) {
        customRelay = url?.trim()?.takeIf { it.isNotEmpty() }
        settings.prefs.edit().putString(RELAY_KEY, customRelay ?: "").apply()
    }

    /** Jellyfin is reached through Jade-Server's bridge right now. */
    var jellyfinViaBridge by mutableStateOf(false)
        private set
    /** A route check is running (the "Mi collego…" state). */
    var isCheckingRoute by mutableStateOf(false)
        private set

    /** What Impostazioni shows at the top: one of seven states. */
    sealed interface ConnectionState {
        data object Home : ConnectionState
        data class AwayDirect(val ms: Int) : ConnectionState
        data class AwayRelay(val ms: Int) : ConnectionState
        data object Connecting : ConnectionState
        data object HomeUnreachable : ConnectionState
        data object Offline : ConnectionState
        data object HomeOnly : ConnectionState
    }

    val connection: ConnectionState
        get() {
            if (isDemo) return ConnectionState.Home
            if (!hasNetwork) return ConnectionState.Offline
            val paired = jadeServer.bridgeInfo != null
            if (jellyfinViaBridge && !serverUnreachable) {
                val path = bridge.path ?: return ConnectionState.Connecting
                return if (path.isRelay) ConnectionState.AwayRelay(path.rttMs) else ConnectionState.AwayDirect(path.rttMs)
            }
            if (serverUnreachable) {
                return if (isCheckingRoute || bridge.state == BridgeModel.State.Connecting) ConnectionState.Connecting
                else if (paired) ConnectionState.HomeUnreachable else ConnectionState.Offline
            }
            if (isCheckingRoute && session == null) return ConnectionState.Connecting
            return if (paired) ConnectionState.Home else ConnectionState.HomeOnly
        }

    /**
     * Picks the way to Jellyfin and keeps the link to Jade-Server open. Runs at launch, when the network
     * changes, when the app comes back and when a sync can't reach the server. Starts a sync when the way changes.
     */
    fun checkRoute() {
        if (isDemo || routeJob != null || homeSession == null) return
        isCheckingRoute = true
        routeJob = scope.launch {
            try {
                updateRoute()
                // Signed in from away: once on a Wi-Fi, look for Jellyfin's home address, then use it.
                homeSession?.let { if (it.homeIsUnknown && findHome(it)) updateRoute() }
                routeDownloads()
            } finally {
                routeJob = null
                isCheckingRoute = false
                scheduleRetryIfNeeded()
            }
        }
    }

    /** "Casa non risponde": tries again every minute while the app is open. */
    private fun scheduleRetryIfNeeded() {
        retryJob?.cancel()
        if (!hasNetwork || !serverUnreachable) return
        retryJob = scope.launch {
            kotlinx.coroutines.delay(60_000)
            serverUnreachable = false
            syncInBackground()
            checkRoute()
        }
    }

    /**
     * The way to Jade-Server. Directly first: on the home network, or through a VPN such as Tailscale, it needs
     * nothing else to work. The iroh bridge opens at the same time, for when nothing answers directly and for
     * Jellyfin. Returns as soon as there is a way; the bridge may still be opening (`bridge.settled()`).
     */
    private suspend fun routeJadeServer(info: BridgeInfo, home: JellyfinSession, serverHome: String): String? {
        // The direct way was found, or nobody is waiting for the answer any more.
        var decided = false
        val throughBridge = scope.async {
            val opened = bridge.open(info, home.baseUrl, serverHome)
            val url = bridge.serverUrl
            if (!opened || url == null || jadeServer.bridgeInfo != info) return@async null
            // Ready before the direct way has answered: used meanwhile, so nobody waits away from home.
            if (!decided) jadeServer.useBridge(url)
            url
        }
        val direct = try {
            jadeServer.findDirect(info, serverHome, home.baseUrl.takeIf { !home.homeIsUnknown })
        } catch (e: kotlinx.coroutines.CancellationException) {
            decided = true
            throw e
        }
        if (jadeServer.bridgeInfo != info) return null
        if (direct != null && direct.proven) {
            decided = true
            jadeServer.useBridge(direct.url, direct = true)
            return direct.url
        }
        throughBridge.await()?.let { return it }
        if (jadeServer.bridgeInfo != info) return null
        // A server before 1.8.4 can't prove who it is: only if there is no other way.
        jadeServer.useBridge(direct?.url, direct = true)
        return direct?.url
    }

    /**
     * A call to Jade-Server found nobody: looks for the way again, opens the bridge if it was dead, and returns the
     * address to try once more. Jellyfin answering directly (at home, or through a VPN) says nothing about the bridge.
     * Runs in the app's scope: it goes on if the screen that asked is closed.
     */
    private suspend fun reopenBridge(): String? = scope.async {
        val info = jadeServer.bridgeInfo
        val home = homeSession
        val serverHome = jadeServer.link?.baseUrl
        if (!hasNetwork || info == null || home == null || serverHome == null) return@async null
        val before = bridge.serverUrl
        val url = routeJadeServer(info, home, serverHome) ?: return@async null
        // A new tunnel has new local addresses: Jellyfin and the downloads must follow it.
        scope.launch {
            bridge.settled()
            if (bridge.isOpen && bridge.serverUrl != before) checkRoute()
        }
        url
    }.await()

    private suspend fun updateRoute() {
        val home = homeSession ?: return
        if (!hasNetwork) return
        val info = jadeServer.bridgeInfo
        val serverHome = jadeServer.link?.baseUrl
        if (info != null && serverHome != null) routeJadeServer(info, home, serverHome)
        if (jellyfinRoute == JellyfinRoute.BRIDGE) bridge.settled()
        val viaBridge = when {
            jellyfinRoute == JellyfinRoute.BRIDGE && bridge.isOpen -> true
            !home.homeIsUnknown && answers(home.baseUrl) -> false
            else -> {
                bridge.settled()
                if (!bridge.isOpen) return
                true
            }
        }
        val target = if (viaBridge) bridge.jellyfinUrl ?: home.baseUrl else home.baseUrl
        if (session?.baseUrl == target && jellyfinViaBridge == viaBridge && !serverUnreachable) return
        jellyfinViaBridge = viaBridge
        val newSession = home.copy(baseUrl = target)
        session = newSession
        player.changeSession(newSession)
        serverUnreachable = false
        syncInBackground()
        reportPlays()
        jadeServer.refreshSummary()
    }

    /** Whether Jellyfin answers at its saved address within a few seconds. */
    private suspend fun answers(baseUrl: String): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        try {
            val connection = java.net.URL(baseUrl.trimEnd('/') + "/System/Info/Public").openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 4_000
            connection.readTimeout = 4_000
            try { connection.responseCode == 200 } finally { connection.disconnect() }
        } catch (_: Exception) {
            false
        }
    }

    // endregion

    /** Downloads take the same way as the music. */
    private fun routeDownloads() {
        val home = homeSession ?: return
        downloads.route(if (jellyfinViaBridge && bridge.isOpen) session else home.takeIf { !it.homeIsUnknown })
    }

    // region Pairing Jade-Server

    /** "Abbina": the Jade-Server found on the home network. Signs in, receives the bridge, then finds the best way to it. */
    suspend fun pairJadeServer(url: String) {
        jadeServer.connectTo(url)
        routeJob?.cancel(); routeJob = null
        updateRoute()
        routeDownloads()
    }

    /** The QR or the pasted code from the server's /pair page: works from any network. */
    suspend fun pairJadeServer(invite: JadeBridge.PairInvite) {
        val home = homeSession ?: throw JadeServerError.Unauthorized
        val token = BridgeTunnel.pair(invite, customRelay)
        val info = BridgeInfo(status = "online", ticket = invite.ticket, token = token)
        val serverHome = SERVER_STAND_IN
        if (!bridge.open(info, home.baseUrl, serverHome)) throw JadeServerError.Unreachable
        val local = bridge.serverUrl ?: throw JadeServerError.Unreachable
        jadeServer.saveBridge(info)
        jadeServer.useBridge(local)
        jadeServer.connectTo(local, serverHome)
        routeJob?.cancel(); routeJob = null
        updateRoute()
        routeDownloads()
    }

    suspend fun unpairJadeServer() {
        jadeServer.disconnect()
        jadeServer.useBridge(null)
        bridge.close()
        jellyfinViaBridge = false
        routeDownloads()
        val home = homeSession
        if (home != null && session != home) {
            session = home
            player.changeSession(home)
        }
        checkRoute()
    }

    // region Signing in from away

    /**
     * The first sign-in through Jade-Server's bridge, with the QR or code of its /pair page: works from any
     * network, as Jade-Server already reaches Jellyfin. The bridge stays open for the sign-in that follows.
     */
    private var awayInfo: BridgeInfo? = null

    /** Pairs with the one-time code and opens the bridge; returns Jellyfin's name for the sign-in page. */
    suspend fun startAwaySignIn(invite: JadeBridge.PairInvite): String {
        val token = BridgeTunnel.pair(invite, customRelay)
        val info = BridgeInfo(status = "online", ticket = invite.ticket, token = token)
        if (!bridge.open(info, JellyfinSession.AWAY_STAND_IN, SERVER_STAND_IN)) throw JadeServerError.Unreachable
        val jellyfin = bridge.jellyfinUrl ?: throw JadeServerError.Unreachable
        awayInfo = info
        val server = JellyfinClient(jellyfin, identity, transport).publicInfo(15)
        if (!JellyfinClient.isSupported(server.version)) throw JellyfinError.UnsupportedVersion(server.version)
        return server.serverName
    }

    /** Signs in to Jellyfin through the bridge opened by [startAwaySignIn], and keeps Jade-Server paired. */
    suspend fun signInAway(username: String, password: String) {
        val info = awayInfo ?: throw JellyfinError.ServerUnreachable
        val jellyfin = bridge.jellyfinUrl ?: throw JellyfinError.ServerUnreachable
        val serverLocal = bridge.serverUrl ?: throw JellyfinError.ServerUnreachable
        val throughBridge = JellyfinClient(jellyfin, identity, transport).authenticate(username, password)
        // The bridge's address changes at every launch: what is saved is a stand-in, replaced by the real
        // home address once Jade finds it.
        val home = throughBridge.copy(baseUrl = JellyfinSession.AWAY_STAND_IN)
        val library = openLibrary(home)
        saveSession(home)
        homeSession = home
        session = throughBridge
        jellyfinViaBridge = true
        awayInfo = null
        jadeServer.saveBridge(info)
        jadeServer.useBridge(serverLocal)
        phase = Phase.SignedIn(library)
        configurePlayer()
        downloads.start(library, throughBridge)
        syncInBackground()
        // In the app's scope: the sign-in page is gone by now.
        scope.launch {
            try { jadeServer.connectTo(serverLocal, SERVER_STAND_IN) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
            reportPlays()
            checkRoute()
        }
    }

    private fun saveSession(session: JellyfinSession) =
        secrets.write(SESSION_KEY, json.encodeToString(JellyfinSession.serializer(), session))

    private var lastHomeSearch = 0L

    /**
     * Looks for Jellyfin on the home network: first where Jellyfin says it is, then on the Wi-Fi.
     * Only the same server (same id) counts. At most once every ten minutes on the same network.
     */
    private suspend fun findHome(home: JellyfinSession): Boolean {
        if (localAddress() == null) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastHomeSearch != 0L && now - lastHomeSearch < 600_000L) return false
        lastHomeSearch = now
        val local = bridge.jellyfinUrl?.let { infoAt(it, 5)?.localAddress }?.trimEnd('/')
        if (!local.isNullOrEmpty() && infoAt(local, 3)?.id == home.serverId) {
            adoptHome(local)
            return true
        }
        val found = discoverServers().firstOrNull { it.id == home.serverId } ?: return false
        adoptHome(found.address)
        return true
    }

    private suspend fun infoAt(url: String, seconds: Long) = try {
        JellyfinClient(url, identity, transport).publicInfo(seconds)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun adoptHome(url: String) {
        val found = homeSession?.copy(baseUrl = url) ?: return
        saveSession(found)
        homeSession = found
    }

    /** Impostazioni › Connessione: Jellyfin's home address typed by hand, when Jade can't find it. */
    suspend fun setHomeAddress(input: String) {
        val home = homeSession ?: return
        for (candidate in me.paluello.jade.core.jellyfin.ServerAddress.candidates(input)) {
            val info = infoAt(candidate, 5) ?: continue
            if (info.id != home.serverId) throw JellyfinError.OtherServer
            adoptHome(candidate)
            checkRoute()
            return
        }
        throw JellyfinError.ServerUnreachable
    }

    // endregion

    fun openServerSetup(install: Boolean = false) {
        serverSetupInstall = install
        showsServerSetup = true
    }

    /** A jade:// link opened from outside: pairs Jade-Server, or joins Ascolta insieme. */
    fun openLink(text: String) {
        JadeBridge.PairInvite.parse(text)?.let { invite ->
            pendingPairInvite = invite
            // Not signed in: the first-run "Ho Jade-Server" step picks it up.
            if (phase != Phase.SignedOut) showsServerSetup = true
            return
        }
        JamInvite.parse(text)?.let { invite ->
            if (jamGuest.isActive || jamHost.isOpen) return
            jamJoin = JamJoinRequest(invite)
        }
    }

    // endregion

    /** Copies the lyrics of the library onto the device, so the search looks inside them. */
    private fun indexLyricsInBackground(library: Library, client: JellyfinClient) {
        if (lyricsJob != null) return
        lyricsJob = scope.launch {
            try {
                lyricsCount = library.dao.lyricsCount()
                forgetLyricsChangedByServer(library)
                runCatching { LyricsIndexer(library, { client.lyrics(it) }).run() }
                if (this@AppModel.library === library) lyricsCount = library.dao.lyricsCount()
            } finally {
                lyricsJob = null
            }
        }
    }

    // endregion

    companion object {
        /** For the lock screen and the guests of a Jam. */
        private const val COVER_PIXELS = 600
        private const val SESSION_KEY = "jellyfin.session"
        /** Paired with the QR: Jade-Server's home address is not known. */
        private const val SERVER_STAND_IN = "http://jade-server.iroh"
        private const val ROUTE_KEY = "jade.connection.route"
        const val RELAY_KEY = "jam.relay"
        const val JAM_NAME_KEY = "jam.name"
        private const val LYRICS_CHANGES_KEY = "jadeserver.lyricsChangesUntil"
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** The "Entra con un invito" sheet: with the invite when opened from a link, empty from the welcome screen. */
data class JamJoinRequest(val invite: JamInvite.Parsed? = null)
