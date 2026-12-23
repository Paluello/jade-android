package me.paluello.jade.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.paluello.jade.JadeApp
import me.paluello.jade.MainActivity
import me.paluello.jade.R
import me.paluello.jade.core.i18n.tr

/**
 * Keeps music going with the app in the background, and gives the notification, lock screen and headset their
 * controls. Like on iPhone, the lock screen has a heart to like the song that is playing.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val likeCommand = SessionCommand(ACTION_LIKE, Bundle.EMPTY)

    private fun heart(liked: Boolean) = CommandButton.Builder()
        .setDisplayName(if (liked) tr("Non mi piace più") else tr("Mi piace"))
        .setIconResId(if (liked) R.drawable.ic_heart else R.drawable.ic_heart_outline)
        .setSessionCommand(likeCommand)
        .build()

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val player = JadeApp.model.player
        val built = MediaSession.Builder(this, player.sessionPlayer)
            .setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(likeCommand).build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(commands)
                        .setCustomLayout(listOf(heart(player.currentLiked)))
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
                ): ListenableFuture<SessionResult> {
                    if (customCommand.customAction == ACTION_LIKE) player.onToggleLike()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()
        session = built
        // The heart follows the song: filled when it is liked, from the app or from the lock screen.
        scope.launch {
            snapshotFlow { player.currentLiked }.collect { liked -> built.setCustomLayout(listOf(heart(liked))) }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away stops the service only when nothing is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run { release() }
        session = null
        super.onDestroy()
    }

    private companion object {
        const val ACTION_LIKE = "me.paluello.jade.LIKE"
    }
}
