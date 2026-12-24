package me.paluello.jade.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.paluello.jade.core.http.OkHttpTransport
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.JellyfinSession
import me.paluello.jade.core.jellyfin.JellyfinUrls
import me.paluello.jade.core.logic.PlaybackFormats
import me.paluello.jade.core.logic.PlayQueue
import me.paluello.jade.core.logic.SmartShuffle
import me.paluello.jade.data.Album
import me.paluello.jade.data.Library
import me.paluello.jade.data.Settings
import me.paluello.jade.data.Track
import java.io.File

/**
 * Plays a queue of tracks, from the downloaded file when there is one, else streaming from Jellyfin,
 * with the media notification, lock screen and headset controls (through [PlaybackService]).
 * The queue is Jade's own; ExoPlayer holds only the song playing.
 */
@OptIn(UnstableApi::class)
class PlayerModel(private val context: Context, private val settings: Settings) {
    enum class ShuffleMode { OFF, ON, SMART }
    enum class RepeatMode { OFF, ALL, ONE }

    var playQueue by mutableStateOf(PlayQueue<Track>())
        private set
    val queue: List<Track> get() = playQueue.items
    val index: Int get() = playQueue.index
    val current: Track? get() = playQueue.current
    val hasNext: Boolean get() = playQueue.hasNext
    /** Where the song is now, read from the player (not the twice-a-second copy in [currentTime]). */
    val exactPosition: Double get() = if (current == null) 0.0 else exo.currentPosition.coerceAtLeast(0) / 1000.0

    /** Whether the current song plays from the device. */
    var isLocal by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var currentTime by mutableStateOf(0.0)
        private set
    var duration by mutableStateOf(0.0)
        private set
    /** Album of the current track, for its cover. */
    var currentAlbum by mutableStateOf<Album?>(null)
        private set
    /** Whether the current song is liked; kept here so the heart updates at once. */
    var currentLiked by mutableStateOf(false)

    var shuffleMode by mutableStateOf(runCatching { ShuffleMode.valueOf(settings.shuffle.uppercase()) }.getOrDefault(ShuffleMode.OFF))
        private set
    var repeatMode by mutableStateOf(runCatching { RepeatMode.valueOf(settings.repeat.uppercase()) }.getOrDefault(RepeatMode.OFF))
        private set
    /** Songs smart shuffle added to the queue, shown as "Consigliato". */
    var suggestedIds by mutableStateOf(setOf<String>())
        private set
    /** A message when a song can't be played (shown under the controls). */
    var playbackError by mutableStateOf<String?>(null)
        private set

    /** The song should be playing but nothing has moved for a couple of seconds (slow or broken stream). */
    var isStalled by mutableStateOf(false)
        private set
    // The point last seen, how many looks (two a second) it has stood still, and how much was loaded.
    private var watchedPosition = -1L
    private var watchedBuffer = -1L
    private var stillLooks = 0
    private var quietLooks = 0
    private var reopenings = 0
    private var reopenPosition = 0L

    /** As a guest in a Jam, this player's notification must not start its own music over the room's. */
    var isBlocked: () -> Boolean = { false }

    /** "Avanti" works at the end of the queue when repeating it. */
    val canGoNext: Boolean get() = hasNext || (repeatMode == RepeatMode.ALL && queue.isNotEmpty())

    /** The cover for the lock screen: what is on the device now, and the right one, from Jellyfin if needed. */
    var coverOnDevice: (Album) -> File? = { null }
    var cover: suspend (Album) -> File? = { null }

    var onPlayFinished: () -> Unit = {}
    var onNeedSuggestions: () -> Unit = {}
    var onToggleLike: () -> Unit = {}

    /** The songs after the current one in their order before shuffling, to go back to it. */
    private var unshuffled: List<Track> = emptyList()
    private var session: JellyfinSession? = null
    private var deviceId = ""
    private var library: Library? = null
    private var localFile: suspend (String) -> File? = { null }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null
    private var controller: MediaController? = null

    // The play being listened to: its database row (once written) and the seconds actually heard.
    private var playRow: kotlinx.coroutines.Deferred<Long?>? = null
    private var listened = 0.0
    private var listenedSaved = 0.0
    private var lastTick: Double? = null

    private val exo: ExoPlayer by lazy {
        val http = OkHttpDataSource.Factory(OkHttpTransport.sharedClient)
        val dataSource = DefaultDataSource.Factory(context, http)
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { it.addListener(listener) }
    }

    /** What the media session (notification, headset, car) sees: next and previous go through Jade's queue. */
    val sessionPlayer: Player by lazy {
        object : ForwardingPlayer(exo) {
            override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
                .add(Player.COMMAND_SEEK_TO_NEXT).add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS).add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build()

            override fun isCommandAvailable(command: Int): Boolean = when (command) {
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                else -> super.isCommandAvailable(command)
            }

            override fun hasNextMediaItem(): Boolean = canGoNext
            override fun hasPreviousMediaItem(): Boolean = true
            override fun seekToNext() { fromOutside { next() } }
            override fun seekToNextMediaItem() { fromOutside { next() } }
            override fun seekToPrevious() { fromOutside { previous() } }
            override fun seekToPreviousMediaItem() { fromOutside { previous() } }
            override fun play() { fromOutside { resume() } }
        }
    }

    private fun fromOutside(action: () -> Unit) {
        scope.launch { if (!isBlocked()) action() }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing || (exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING)
            if (!playing) savePlayProgress()
            updateTicker()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            isPlaying = playWhenReady && exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE
            updateTicker()
        }

        // Another app holds the audio (a call, a video): show ▶︎, and Media3 resumes on its own when it lets go.
        override fun onPlaybackSuppressionReasonChanged(reason: Int) {
            isPlaying = exo.playWhenReady && reason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE
            updateTicker()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) {
                val d = exo.duration
                if (d != C.TIME_UNSET && d > 0) duration = d / 1000.0
            }
            if (state == Player.STATE_ENDED) trackEnded()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (exo.playWhenReady && reopen()) return
            playbackError = if (isLocal) tr("Il file scaricato non si apre.") else tr("Non riesco a riprodurre questo brano.")
            isPlaying = false
        }
    }

    fun configure(session: JellyfinSession, deviceId: String, library: Library, localFile: suspend (String) -> File?) {
        this.session = session
        this.deviceId = deviceId
        this.library = library
        this.localFile = localFile
        connectService()
    }

    /**
     * The way to Jellyfin changed (home ⇄ Jade-Server's bridge): the song that is streaming is opened again
     * on the new address, at the same point.
     */
    fun changeSession(newSession: JellyfinSession) {
        if (session == null || session == newSession) return
        session = newSession
        val track = current ?: return
        if (isLocal) return
        val item = exo.currentMediaItem ?: return
        val position = exo.currentPosition
        val playing = exo.playWhenReady
        val updated = item.buildUpon()
            .setUri(Uri.parse(JellyfinUrls.audioStream(newSession, deviceId, track.id)))
            .build()
        resetWatch()
        exo.setMediaItem(updated, position)
        exo.prepare()
        loadArtwork()
        if (playing) exo.play()
    }

    /** Keeps [PlaybackService] bound while the app runs, so the notification appears as soon as music plays. */
    private fun connectService() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({ controller = runCatching { future.get() }.getOrNull() }, androidx.core.content.ContextCompat.getMainExecutor(context))
    }

    /** With shuffle on, the chosen song plays first and the others follow in random order. */
    fun play(tracks: List<Track>, startAt: Int) {
        if (tracks.isEmpty()) return
        val first = startAt.coerceIn(0, tracks.size - 1)
        suggestedIds = emptySet()
        if (shuffleMode == ShuffleMode.OFF) {
            unshuffled = emptyList()
            playQueue = PlayQueue.of(tracks, first)
        } else {
            val rest = tracks.toMutableList()
            val chosen = rest.removeAt(first)
            unshuffled = rest
            playQueue = PlayQueue(listOf(chosen) + rest.shuffled(), 0)
        }
        loadCurrent(autoplay = true)
    }

    /** The whole queue → the song → off. */
    fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        settings.repeat = repeatMode.name.lowercase()
    }

    /** Off → on → smart → off. Smart only when suggestions can be had (online). */
    fun cycleShuffle(smartAvailable: Boolean) {
        when (shuffleMode) {
            ShuffleMode.OFF -> setShuffle(ShuffleMode.ON)
            ShuffleMode.ON -> setShuffle(if (smartAvailable) ShuffleMode.SMART else ShuffleMode.OFF)
            ShuffleMode.SMART -> setShuffle(ShuffleMode.OFF)
        }
    }

    fun setShuffle(mode: ShuffleMode) {
        val old = shuffleMode
        if (mode == old) return
        shuffleMode = mode
        settings.shuffle = mode.name.lowercase()
        if (old == ShuffleMode.OFF) {
            unshuffled = playQueue.upcoming
            playQueue = playQueue.replaceUpcoming(unshuffled.shuffled())
        }
        if (old == ShuffleMode.SMART) {
            playQueue = playQueue.replaceUpcoming(playQueue.upcoming.filter { it.id !in suggestedIds })
            suggestedIds = current?.let { if (it.id in suggestedIds) setOf(it.id) else emptySet() } ?: emptySet()
        }
        if (mode == ShuffleMode.OFF) {
            playQueue = playQueue.replaceUpcoming(SmartShuffle.restoreOrder(playQueue.upcoming, unshuffled) { it.id })
            unshuffled = emptyList()
        }
        if (mode == ShuffleMode.SMART) onNeedSuggestions()
    }

    /**
     * Smart shuffle: one suggestion every 3 songs after the last one added; at the end of the queue they
     * follow one another, so the music goes on. Songs already in the queue are left out.
     */
    fun insertSuggestions(tracks: List<Track>) {
        if (shuffleMode != ShuffleMode.SMART || current == null) return
        val seen = queue.map { it.id }.toMutableSet()
        val fresh = tracks.filter { seen.add(it.id) }
        if (fresh.isEmpty()) return
        val upcoming = playQueue.upcoming
        val head = upcoming.indexOfLast { it.id in suggestedIds }.let { if (it < 0) 0 else it + 1 }
        val tail = upcoming.subList(head, upcoming.size)
        val batch = fresh.take(maxOf(3, tail.size / 3))
        playQueue = playQueue.replaceUpcoming(upcoming.subList(0, head) + SmartShuffle.interleave(tail, batch, 3))
        suggestedIds = suggestedIds + batch.map { it.id }
    }

    private val upcomingSuggestions: Int get() = playQueue.upcoming.count { it.id in suggestedIds }

    /** "Riproduci dopo". With nothing playing, starts playing them. */
    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val wasEmpty = current == null
        playQueue = playQueue.insertNext(tracks)
        if (wasEmpty) loadCurrent(autoplay = true)
    }

    /** "Aggiungi in coda". With nothing playing, starts playing them. */
    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val wasEmpty = current == null
        playQueue = playQueue.append(tracks)
        if (wasEmpty) loadCurrent(autoplay = true)
    }

    fun jump(position: Int) {
        if (position == index || position !in queue.indices) return
        playQueue = playQueue.select(position)
        loadCurrent(autoplay = true)
    }

    fun removeFromQueue(position: Int) { playQueue = playQueue.remove(position) }

    fun moveUpcoming(from: Int, to: Int) { playQueue = playQueue.moveUpcoming(from, to) }

    /** Fills the player without streaming anything (demo screenshots). */
    fun showPreview(tracks: List<Track>, start: Int, album: Album?) {
        playQueue = PlayQueue.of(tracks, start)
        currentAlbum = album
        duration = current?.durationSeconds ?: 0.0
        currentTime = duration * 0.38
        isPlaying = true
        currentLiked = true
    }

    fun togglePlayPause() {
        if (current == null) return
        if (isPlaying) exo.pause() else resume()
    }

    private fun resume() {
        val track = current ?: return
        // Nothing loaded: "play" alone would show the song as playing, in silence.
        if (exo.currentMediaItem == null && session != null) { loadCurrent(autoplay = true); return }
        resetWatch()
        playbackError = null
        // Playing again a song that had ended (end of the queue) is a new play.
        if (playRow == null) beginPlay(track)
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        exo.play()
    }

    fun next() {
        playQueue = when {
            hasNext -> playQueue.select(index + 1)
            repeatMode == RepeatMode.ALL && queue.isNotEmpty() -> playQueue.select(0)
            else -> return
        }
        loadCurrent(autoplay = true)
    }

    /** Like Apple Music: past the first seconds, "previous" restarts the song. */
    fun previous() {
        if (currentTime > 3 || index == 0) {
            seek(0.0)
        } else {
            playQueue = playQueue.select(index - 1)
            loadCurrent(autoplay = true)
        }
    }

    fun seek(seconds: Double) {
        exo.seekTo((seconds * 1000).toLong())
        currentTime = seconds
        lastTick = seconds
    }

    fun stop() {
        endPlay(endedByUser = false)
        exo.stop()
        exo.clearMediaItems()
        playQueue = PlayQueue()
        isPlaying = false
        currentTime = 0.0
        duration = 0.0
        currentAlbum = null
    }

    // region Internals

    private fun loadCurrent(autoplay: Boolean) {
        val track = current ?: return
        val s = session ?: return
        // Moving to another song closes the play of the one before (a skip if it lasted under 30 seconds).
        endPlay(endedByUser = true)
        playbackError = null
        resetWatch()
        currentTime = 0.0
        duration = track.durationSeconds ?: 0.0
        val wanted = track.id
        scope.launch {
            val local = localFile(track.id)
            if (current?.id != wanted) return@launch
            val album = track.albumId?.let { library?.dao?.album(it) }
            currentAlbum = album
            currentLiked = (library?.dao?.track(track.id) ?: track).isFavorite
            isLocal = local != null
            val uri = local?.let { Uri.fromFile(it) } ?: Uri.parse(JellyfinUrls.audioStream(s, deviceId, track.id))
            val item = MediaItem.Builder()
                .setMediaId(track.id)
                .setUri(uri)
                // A file the server converts arrives as HLS after a redirect: tell the player, or it waits for a plain file.
                .setMimeType(if (local == null && !PlaybackFormats.playsDirectly(track.container)) MimeTypes.APPLICATION_M3U8 else null)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.name)
                        .setArtist(track.artistLine)
                        .setAlbumTitle(album?.name)
                        .setArtworkUri(album?.let(coverOnDevice)?.let(Uri::fromFile))
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .build()
                )
                .build()
            exo.setMediaItem(item)
            exo.prepare()
            if (autoplay) exo.play()
            loadArtwork()
            beginPlay(track)
            if (shuffleMode == ShuffleMode.SMART && upcomingSuggestions < 2) onNeedSuggestions()
        }
    }

    /** The right cover on the lock screen, once it is here. Until then there is what was on the device. */
    private fun loadArtwork() {
        val album = currentAlbum ?: return
        val trackId = current?.id ?: return
        scope.launch {
            val artwork = Uri.fromFile(cover(album) ?: return@launch)
            val item = exo.currentMediaItem ?: return@launch
            if (item.mediaId != trackId || item.mediaMetadata.artworkUri == artwork) return@launch
            // Same song at the same address: the player only takes the new cover, the music goes on.
            exo.replaceMediaItem(exo.currentMediaItemIndex, item.buildUpon()
                .setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(artwork).build()).build())
        }
    }

    private fun trackEnded() {
        endPlay(endedByUser = false)
        when {
            // The same song again, counted as a new play.
            repeatMode == RepeatMode.ONE -> loadCurrent(autoplay = true)
            canGoNext -> next()
            else -> {
                exo.pause()
                exo.seekTo(0)
                currentTime = 0.0
            }
        }
    }

    private fun resetWatch() {
        reopenings = 0
        stillLooks = 0
        quietLooks = 0
        watchedPosition = -1
        watchedBuffer = -1
        isStalled = false
    }

    /**
     * Whether the song is really going on. "Buffering" is both a slow network and a stream that will never
     * start, and the button shows "playing" in silence. After ten seconds with nothing arriving the song is
     * opened again as the original file, the same one guests of a Jam receive.
     */
    private fun watch() {
        if (exo.currentMediaItem == null) return
        val position = exo.currentPosition
        val buffer = exo.bufferedPosition
        if (position != watchedPosition) {
            stillLooks = 0
            quietLooks = 0
            if (isStalled) { isStalled = false; playbackError = null }
        } else {
            stillLooks += 1
            quietLooks = if (buffer > watchedBuffer) 0 else quietLooks + 1
            if (stillLooks >= 4) isStalled = true
        }
        watchedPosition = position
        watchedBuffer = buffer
        if (quietLooks >= 20) {
            quietLooks = 0
            watchedBuffer = -1
            if (!reopen()) playbackError = tr("La musica non arriva: controlla la connessione.")
        }
    }

    /** Tries the song again from where it was. False when it has been tried enough. */
    private fun reopen(): Boolean {
        val track = current ?: return false
        val s = session ?: return false
        val item = exo.currentMediaItem ?: return false
        if (reopenings >= 2) return false
        // Opening the song again takes the time back for a moment: the point is kept from the first try.
        if (reopenings == 0) reopenPosition = exo.currentPosition
        reopenings += 1
        isLocal = false
        exo.setMediaItem(item.buildUpon().setUri(Uri.parse(JellyfinUrls.staticAudio(s, track.id))).setMimeType(null).build(), reopenPosition)
        exo.prepare()
        exo.play()
        return true
    }

    private fun updateTicker() {
        if (isPlaying && ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    val time = exo.currentPosition / 1000.0
                    currentTime = time
                    countListening(time)
                    val d = exo.duration
                    if (d != C.TIME_UNSET && d > 0) duration = d / 1000.0
                    watch()
                    delay(500)
                }
            }
        } else if (!isPlaying) {
            ticker?.cancel()
            ticker = null
            lastTick = null
        }
    }

    /** Where the songs playing now come from ("mix:<id>"), saved with each play for Jade-Server. */
    var playContext: String? = null

    private fun beginPlay(track: Track) {
        val library = library ?: return
        listened = 0.0
        listenedSaved = 0.0
        lastTick = null
        val id = track.id
        val duration = track.durationSeconds
        val context = playContext
        playRow = scope.async { runCatching { library.startPlay(id, duration, context) }.getOrNull() }
    }

    private fun endPlay(endedByUser: Boolean) {
        val library = library ?: return
        val row = playRow ?: return
        playRow = null
        val seconds = listened
        scope.launch {
            val id = row.await() ?: return@launch
            runCatching { library.finishPlay(id, seconds, endedByUser) }
            onPlayFinished()
        }
    }

    /** Adds the time heard since the last tick (every half second while playing). Jumps from seeking are left out. */
    private fun countListening(time: Double) {
        val last = lastTick
        lastTick = time
        if (!isPlaying || playRow == null || last == null) return
        val delta = time - last
        if (delta <= 0 || delta >= 1.5) return
        listened += delta
        if (listened - listenedSaved >= 15) savePlayProgress()
    }

    private fun savePlayProgress() {
        val library = library ?: return
        val row = playRow ?: return
        listenedSaved = listened
        val seconds = listened
        scope.launch { row.await()?.let { runCatching { library.updatePlay(it, seconds) } } }
    }

    // endregion
}

