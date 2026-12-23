package me.paluello.jade.jam

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import computer.iroh.Connection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.paluello.jade.JadeApp
import me.paluello.jade.MainActivity
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jam.JamOpening
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamStreamRequest
import me.paluello.jade.core.jam.JamSync
import me.paluello.jade.core.jam.JamTrack
import java.io.IOException

/**
 * Plays on a guest's phone the song the host is playing, at the same point. The audio comes from the host
 * through iroh: ExoPlayer reads it with [JamDataSource], which asks the host for the bytes it needs.
 * A small media session ([JamGuestService]) keeps it playing with the screen off, as on iPhone.
 */
@OptIn(UnstableApi::class)
class JamGuestPlayer(private val context: Context) {
    /** The guest turned the music off on their phone (they stay in the room and see the queue). */
    var isMuted by mutableStateOf(false); private set
    var isPlaying by mutableStateOf(false); private set
    /** Why the song doesn't play, when something went wrong (shown to the guest, to find the cause). */
    var problem by mutableStateOf<String?>(null); private set

    @Volatile private var connection: Connection? = null
    private var loadedTrackId: String? = null
    private var lastSeekAt = 0L
    private var controller: MediaController? = null

    /** True while Jade itself starts or stops the player. */
    private var driving = false
    private inline fun drive(action: () -> Unit) {
        driving = true
        try { action() } finally { driving = false }
    }

    private val listener = object : Player.Listener {
        // Play or pause from the notification or the headset, or another app taking the audio: it counts as
        // "paused only here", or the next sync with the host would undo it.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (driving || loadedTrackId == null) return
            isMuted = !playWhenReady
            if (playWhenReady) lastSeekAt = 0
        }
        override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_READY) problem = null }
        override fun onPlayerError(error: PlaybackException) {
            problem = tr("Il lettore non riesce a leggere il brano: %s", error.cause?.message ?: error.errorCodeName)
            loadedTrackId = null
        }
    }

    val exo: ExoPlayer by lazy {
        val source = DataSource.Factory { JamDataSource({ connection }) { message -> ContextCompat.getMainExecutor(context).execute { problem = message } } }
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(source, extractors))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { it.addListener(listener) }
    }

    fun connect(connection: Connection) {
        this.connection = connection
        if (controller == null) {
            val token = SessionToken(context, ComponentName(context, JamGuestService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener({ controller = runCatching { future.get() }.getOrNull() }, ContextCompat.getMainExecutor(context))
        }
    }

    fun stop() {
        exo.stop()
        exo.clearMediaItems()
        loadedTrackId = null
        connection = null
        isPlaying = false
        isMuted = false
        problem = null
        controller?.release()
        controller = null
    }

    fun toggleMute(state: JamRoomState?, hostNowMs: Long) {
        isMuted = !isMuted
        if (isMuted) {
            drive { exo.pause() }
        } else if (state != null) {
            // Back in: jump to where the host is now.
            lastSeekAt = 0
            follow(state, hostNowMs)
        }
    }

    /** Brings the player to the host's song and point. */
    fun follow(state: JamRoomState, hostNowMs: Long) {
        val track = state.current
        if (track == null || connection == null) {
            if (loadedTrackId != null) {
                exo.stop(); exo.clearMediaItems()
                loadedTrackId = null
            }
            return
        }
        val expected = state.expectedPosition(hostNowMs)
        if (track.id != loadedTrackId) {
            // A little ahead: the first piece of a song takes a moment to arrive.
            load(track, if (state.isPlaying) expected + 0.8 else expected)
        } else if (exo.playbackState == Player.STATE_READY && System.currentTimeMillis() - lastSeekAt > 3_000 &&
            JamSync.needsSeek(exo.currentPosition / 1000.0, expected)
        ) {
            seek(if (state.isPlaying) expected + 0.3 else expected)
        }
        if (state.isPlaying && !isMuted) {
            if (!exo.playWhenReady) drive { exo.play() }
        } else if (exo.playWhenReady) {
            drive { exo.pause() }
        }
    }

    private fun load(track: JamTrack, at: Double) {
        val item = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.Builder().scheme("jam").authority("audio").appendPath(track.id).build())
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(track.name).setArtist(track.artist).setAlbumTitle(track.album)
                    .setDurationMs(track.durationSeconds?.let { (it * 1000).toLong() }).build(),
            )
            .build()
        exo.setMediaItem(item, (at.coerceAtLeast(0.0) * 1000).toLong())
        exo.prepare()
        lastSeekAt = System.currentTimeMillis()
        loadedTrackId = track.id
        problem = null
    }

    private fun seek(seconds: Double) {
        lastSeekAt = System.currentTimeMillis()
        exo.seekTo((seconds.coerceAtLeast(0.0) * 1000).toLong())
    }

    /** The cover on the lock screen, once it has arrived. */
    fun setArtwork(trackId: String, data: ByteArray) {
        val item = exo.currentMediaItem ?: return
        if (item.mediaId != trackId || item.mediaMetadata.artworkData != null) return
        exo.replaceMediaItem(exo.currentMediaItemIndex, item.buildUpon().setMediaMetadata(
            item.mediaMetadata.buildUpon().setArtworkData(data, MediaMetadata.PICTURE_TYPE_FRONT_COVER).build(),
        ).build())
    }

    /** A whole small file from the host (a cover). */
    suspend fun fetch(request: JamStreamRequest): ByteArray? {
        val connection = connection ?: return null
        return try {
            val channel = JamChannel(connection.openBi())
            channel.write(JamOpening.Media(request))
            val response = channel.nextResponse()
            if (response == null || !response.ok) return null
            var data = ByteArray(0)
            while (true) {
                val piece = channel.nextRaw() ?: break
                data += piece
                if (data.size > 8 shl 20) return null
            }
            data
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Reads a song from the host, as ExoPlayer asks for it: each open() is one iroh stream for the bytes from
 * the wanted point on. Runs on ExoPlayer's loading thread, so waiting here is fine.
 */
@OptIn(UnstableApi::class)
private class JamDataSource(
    private val connection: () -> Connection?,
    private val onProblem: (String) -> Unit,
) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var channel: JamChannel? = null
    private var pending = ByteArray(0)
    private var pendingOffset = 0
    private var bytesRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val trackId = dataSpec.uri.lastPathSegment ?: throw IOException(tr("brano sconosciuto"))
        val connection = connection() ?: throw IOException(tr("non sei più nella stanza"))
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) null else dataSpec.length
        val (channel, response) = runBlocking {
            withTimeoutOrNull(20_000) {
                val channel = JamChannel(connection.openBi())
                channel.write(JamOpening.Media(JamStreamRequest(JamStreamRequest.Kind.AUDIO, trackId, dataSpec.position, length)))
                channel to channel.nextResponse()
            }
        } ?: throw IOException(tr("chi ospita non risponde")).also { onProblem(tr("Chi ospita non risponde: il brano non arriva.")) }
        this.channel = channel
        if (response == null || !response.ok || response.totalLength <= 0) {
            val reason = response?.message?.let { ": $it" } ?: "."
            onProblem(tr("Chi ospita non riesce a mandare il brano%s", reason))
            throw IOException("refused$reason")
        }
        val available = (response.totalLength - dataSpec.position).coerceAtLeast(0)
        bytesRemaining = if (length != null) minOf(length, available) else available
        pending = ByteArray(0); pendingOffset = 0
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        if (pendingOffset >= pending.size) {
            val next = try {
                runBlocking { channel?.nextRaw() }
            } catch (e: Exception) {
                onProblem(tr("Il brano si è interrotto: %s", e.message ?: e.javaClass.simpleName))
                throw IOException(e)
            } ?: return C.RESULT_END_OF_INPUT
            pending = next; pendingOffset = 0
        }
        val count = minOf(length.toLong(), (pending.size - pendingOffset).toLong(), bytesRemaining).toInt()
        pending.copyInto(buffer, offset, pendingOffset, pendingOffset + count)
        pendingOffset += count
        bytesRemaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val channel = channel
        this.channel = null
        if (channel != null) runBlocking { withTimeoutOrNull(2_000) { channel.stopReading(); channel.finish() } }
        pending = ByteArray(0); pendingOffset = 0
        uri = null
        if (opened) { opened = false; transferEnded() }
    }
}

/** Keeps a guest's music going with the screen off, with its notification. */
@OptIn(UnstableApi::class)
class JamGuestService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, JadeApp.model.jamGuest.player.exo).setId("jam").setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}
