package me.paluello.jade.ui.jam

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jam.JamEdit
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamTrack
import me.paluello.jade.core.logic.Format
import me.paluello.jade.jam.JamGuestModel
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.DemoArt
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.MenuItem
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model
import me.paluello.jade.ui.player.ModeButton
import me.paluello.jade.ui.player.showOutputSwitcher
import me.paluello.jade.ui.screens.SwipeToRemove
import me.paluello.jade.ui.settings.SetupButton

/** The small sign that a Jam is on: next to the song in the mini player. */
@Composable
fun JamSymbol(size: Dp = 16.dp) {
    Icon(Icons.Filled.Groups, tr("Jam attiva"), tint = Jade, modifier = Modifier.size(size))
}

/** The same sign at the top of the player. Tap for who is in and the invite. [count]: everyone, host included. */
@Composable
fun JamBadge(count: Int, onClick: () -> Unit) {
    Box(Modifier.height(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Filled.Groups, null, tint = Jade, modifier = Modifier.size(18.dp))
            Text(tr("Jam attiva"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text("$count", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

/** A cover received from the host (the guest may have no server at all). */
@Composable
fun JamArtwork(albumId: String?, modifier: Modifier = Modifier, cornerRadius: Dp = 8.dp) {
    val guest = model.jamGuest
    LaunchedEffect(albumId) { albumId?.let { guest.askCover(it) } }
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(cornerRadius)).background(Color(0xFF3A3A3C)),
        contentAlignment = Alignment.Center,
    ) {
        val data = albumId?.let { guest.covers[it] }
        when {
            data != null -> AsyncImage(model = data, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            model.isDemo -> DemoArt(albumId ?: "")
            else -> Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.6f))
        }
    }
}

/** The mini player while in someone else's Jam: the same as always, with the room's song and the sign. */
@Composable
fun JamMiniPlayer(open: () -> Unit) {
    val state = model.jamGuest.state
    val track = state?.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large)
            .background(Color(0xFF232325)).clickable(onClick = open).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        JamArtwork(track?.albumId, Modifier.size(40.dp), 6.dp)
        Column(Modifier.weight(1f)) {
            Text(track?.name ?: if (state == null) tr("Mi collego…") else tr("Niente in riproduzione"),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                JamSymbol()
                Text(track?.artist ?: state?.let { tr("Con %s", it.hostName) } ?: tr("Jam"), fontSize = 12.sp, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        JamPlayButton(48.dp, 24.dp)
    }
}

/** Play and pause for this phone only: the room goes on, and playing again catches up with it. */
@Composable
private fun JamPlayButton(size: Dp, icon: Dp) {
    val guest = model.jamGuest
    // Paused by the host: only the host can start it again.
    val enabled = guest.state?.isPlaying == true || guest.player.isMuted
    IconButton(onClick = { guest.togglePlayHere() }, enabled = enabled, modifier = Modifier.size(size)) {
        Icon(
            if (guest.isSounding) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (guest.isSounding) tr("Pausa su questo telefono") else tr("Riproduci"),
            tint = if (enabled) Color.White else Secondary, modifier = Modifier.size(icon),
        )
    }
}

/**
 * The full player while in someone else's Jam. Same layout as the usual player; what only the host can do
 * (skip, seek, shuffle) is left out. [close] is null without an account: there is nothing behind it.
 */
@Composable
fun JamGuestScreen(startsOnQueue: Boolean = false, close: (() -> Unit)?) {
    val guest = model.jamGuest
    var showsQueue by remember { mutableStateOf(startsOnQueue) }
    var showsRoom by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    val state = guest.state
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (state != null) {
            JamArtwork(state.current?.albumId, Modifier.fillMaxSize().blur(60.dp).alpha(0.45f), 0.dp)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.2f), Color.Black.copy(alpha = 0.6f)))))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp).padding(bottom = 12.dp)) {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                if (close != null) IconButton(onClick = close, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Filled.KeyboardArrowDown, tr("Chiudi"), tint = Secondary)
                }
                if (state != null) JamBadge(state.guests.size + 1) { showsRoom = true }
            }
            val status = guest.status
            when {
                status is JamGuestModel.Status.Ended -> Centered {
                    Icon(Icons.Filled.PersonOff, null, tint = Secondary, modifier = Modifier.size(48.dp))
                    Text(tr("Jam finita"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(status.reason, color = Secondary, textAlign = TextAlign.Center)
                    SetupButton(tr("Chiudi")) { if (close != null) close() else guest.dismiss() }
                }
                state == null -> Centered {
                    CircularProgressIndicator(color = Jade)
                    val host = (status as? JamGuestModel.Status.Connecting)?.hostName
                    Text(tr("Mi collego a %s…", host ?: tr("chi ti ha invitato")), color = Secondary, textAlign = TextAlign.Center)
                    TextButton(onClick = { guest.leave() }) { Text(tr("Annulla"), color = Jade) }
                }
                else -> {
                    if (showsQueue) {
                        Row(Modifier.padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            JamArtwork(state.current?.albumId, Modifier.size(64.dp), 8.dp)
                            Title(state, compact = true, Modifier.weight(1f))
                            AddButton { searching = true }
                        }
                        Box(Modifier.weight(1f)) { JamQueue(state) { searching = true } }
                    } else {
                        Spacer(Modifier.weight(1f))
                        val scale by animateFloatAsState(if (guest.isSounding) 1f else 0.88f, spring(dampingRatio = 0.7f), label = "cover")
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            JamArtwork(state.current?.albumId, Modifier.widthIn(max = 360.dp).fillMaxWidth().scale(scale), 14.dp)
                        }
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Title(state, compact = false, Modifier.weight(1f))
                            AddButton { searching = true }
                        }
                    }
                    Progress(state, Modifier.padding(top = if (showsQueue) 8.dp else 0.dp))
                    Box(Modifier.fillMaxWidth().padding(vertical = if (showsQueue) 16.dp else 24.dp), contentAlignment = Alignment.Center) {
                        JamPlayButton(72.dp, if (showsQueue) 48.dp else 60.dp)
                    }
                    if (!showsQueue) Spacer(Modifier.height(24.dp))
                    BottomBar(state, showsQueue) { showsQueue = !showsQueue }
                }
            }
        }
    }
    if (searching) JamSearchSheet { searching = false }
    if (showsRoom && state != null) JamRoomSheet(state) { showsRoom = false }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) { content() }
}

@Composable
private fun Title(state: JamRoomState, compact: Boolean, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
        Text(state.current?.name ?: tr("Niente in riproduzione"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (compact) 17.sp else 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(state.current?.artist ?: "", color = Color.White.copy(alpha = 0.6f), fontSize = if (compact) 15.sp else 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AddButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(Icons.Filled.Add, tr("Aggiungi un brano alla coda"), tint = Jade, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun Progress(state: JamRoomState, modifier: Modifier) {
    val guest = model.jamGuest
    val duration = state.current?.durationSeconds ?: 0.0
    var now by remember { mutableLongStateOf(guest.hostTimeNowMs) }
    LaunchedEffect(state) { while (true) { now = guest.hostTimeNowMs; delay(1_000) } }
    val position = state.expectedPosition(now).coerceIn(0.0, maxOf(duration, 0.0))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LinearProgressIndicator(
            progress = { (position / maxOf(duration, 1.0)).toFloat() }, color = Color.White, trackColor = Color.White.copy(alpha = 0.25f),
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            Text(Format.duration(position), fontSize = 12.sp, color = Secondary)
            Spacer(Modifier.weight(1f))
            Text("-" + Format.duration(maxOf(duration - position, 0.0)), fontSize = 12.sp, color = Secondary)
        }
    }
}

@Composable
private fun BottomBar(state: JamRoomState, showsQueue: Boolean, toggle: () -> Unit) {
    val context = LocalContext.current
    val player = model.jamGuest.player
    val problem = player.problem
    // One quiet line: whose music it is, or why it isn't heard.
    val note = when {
        problem != null -> problem
        player.isMuted -> tr("In pausa solo qui")
        state.current != null && !state.isPlaying -> tr("%s ha messo in pausa", state.hostName)
        else -> tr("Con %s", state.hostName)
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(note, fontSize = 12.sp, color = if (problem != null) StatusOrange else Secondary, textAlign = TextAlign.Center)
            IconButton(onClick = { showOutputSwitcher(context) }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Filled.SpeakerGroup, tr("Scegli dove ascoltare"), tint = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            ModeButton(showsQueue, Icons.AutoMirrored.Filled.FormatListBulleted, tr("In coda"), toggle)
        }
    }
}

/** The room's queue, drawn like the usual one: swipe to remove, "⋮" to move. */
@Composable
private fun JamQueue(state: JamRoomState, onAdd: () -> Unit) {
    val base = (state.currentIndex ?: -1) + 1
    val upcoming = state.upcoming
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(tr("Prossimi brani"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (upcoming.isEmpty()) item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(tr("Nient'altro in coda"), Icons.AutoMirrored.Filled.FormatListBulleted, tr("Aggiungi un brano dalla musica di %s.", state.hostName))
                TextButton(onClick = onAdd) { Text(tr("Aggiungi un brano"), color = Jade) }
            }
        }
        itemsIndexed(upcoming, key = { i, t -> "${base + i}-${t.id}" }) { offset, track ->
            UpcomingRow(track, state.addedBy.getOrNull(base + offset), offset, upcoming.size, base + offset)
        }
    }
}

/** A song after the one playing: the same moves as in your own queue. */
@Composable
private fun UpcomingRow(track: JamTrack, addedBy: String?, offset: Int, count: Int, position: Int) {
    val guest = model.jamGuest
    var menu by remember { mutableStateOf(false) }
    SwipeToRemove(background = Color.Black.copy(alpha = 0.001f), onRemove = { guest.send(JamEdit.Remove(position, track.id)) }) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            JamTrackRow(track, Modifier.weight(1f), addedBy)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("Altro"), tint = Secondary) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (offset > 0) {
                        MenuItem(tr("Suona dopo questo")) { menu = false; guest.send(JamEdit.Move(offset, 0, track.id)) }
                        MenuItem(tr("Sposta su")) { menu = false; guest.send(JamEdit.Move(offset, offset - 1, track.id)) }
                    }
                    if (offset < count - 1) MenuItem(tr("Sposta giù")) { menu = false; guest.send(JamEdit.Move(offset, offset + 2, track.id)) }
                    MenuItem(tr("Togli dalla coda"), destructive = true) { menu = false; guest.send(JamEdit.Remove(position, track.id)) }
                }
            }
        }
    }
}

@Composable
internal fun JamTrackRow(track: JamTrack, modifier: Modifier = Modifier, addedBy: String? = null) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        JamArtwork(track.albumId, Modifier.size(44.dp), 4.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            track.artist?.let { Text(it, fontSize = 13.sp, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            addedBy?.let { Text(tr("Aggiunto da %s", it), fontSize = 12.sp, color = Jade, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Who is in the room, how the phones are connected, and the way out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JamRoomSheet(state: JamRoomState, onDismiss: () -> Unit) {
    val guest = model.jamGuest
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF1C1C1E)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(tr("In ascolto"), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
            PersonRow(tr("%s (ospita)", state.hostName), Icons.Filled.Home)
            state.guests.forEach { person ->
                PersonRow(if (person.id == guest.myId) tr("%s (tu)", person.name) else person.name, Icons.Filled.Person)
            }
            Text(
                tr("Play, pausa e salti per tutti li decide %s. Tu puoi cambiare la coda, e mettere in pausa solo qui.", state.hostName),
                fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(vertical = 10.dp),
            )
            guest.linkInfo?.let { Text(tr("Collegamento: %s", it), fontSize = 13.sp, color = Secondary) }
            TextButton(onClick = { onDismiss(); guest.leave() }, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)) {
                Text(tr("Esci dalla Jam"), color = Danger)
            }
        }
    }
}

@Composable
private fun PersonRow(name: String, icon: ImageVector) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = Jade, modifier = Modifier.size(20.dp))
        Text(name)
    }
}
