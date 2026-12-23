package me.paluello.jade.ui.player

import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.Lyrics
import me.paluello.jade.core.logic.Format
import me.paluello.jade.player.PlayerModel
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.MenuItem
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.TrackActionItems
import me.paluello.jade.ui.TrackRow
import me.paluello.jade.ui.jam.JamBadge
import me.paluello.jade.ui.jam.JamMiniPlayer
import me.paluello.jade.ui.jam.JamSymbol
import me.paluello.jade.ui.model

/** Above the tab bar. Tap opens the full player. */
@Composable
fun MiniPlayer(open: () -> Unit) {
    if (model.jamGuest.isActive) { JamMiniPlayer(open); return }
    val player = model.player
    val scope = rememberCoroutineScope()
    val track = player.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large)
            .background(Color(0xFF232325)).clickable(enabled = track != null, onClick = open).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Artwork(player.currentAlbum?.id, player.currentAlbum?.imageTag, Modifier.size(40.dp), cornerRadius = 6.dp, pixelSize = 120)
        Column(Modifier.weight(1f)) {
            Text(track?.name ?: tr("Niente in riproduzione"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            track?.artistLine?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (model.jamHost.isOpen) JamSymbol()
                    Text(it, fontSize = 12.sp, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        IconButton(onClick = { player.togglePlayPause() }, enabled = track != null) {
            Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (player.isPlaying) tr("Pausa") else tr("Riproduci"))
        }
        if (track != null) {
            IconButton(onClick = { scope.launch { model.toggleFavorite(track) } }) {
                Icon(if (player.currentLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (player.currentLiked) tr("Non mi piace più") else tr("Mi piace"),
                    tint = if (player.currentLiked) Jade else Color.White)
            }
        }
        IconButton(onClick = { player.next() }, enabled = player.hasNext) { Icon(Icons.Filled.SkipNext, tr("Successivo")) }
    }
}

enum class PlayerMode { SONG, QUEUE, LYRICS }

/** Full-screen player: the song (big cover), the queue and the lyrics share one screen. */
@Composable
fun PlayerScreen(initialMode: PlayerMode = PlayerMode.SONG, close: () -> Unit) {
    val player = model.player
    var mode by remember { mutableStateOf(initialMode) }
    var showsJam by remember { mutableStateOf(false) }
    val inJam = model.jamHost.isOpen
    fun toggle(target: PlayerMode) { mode = if (mode == target) PlayerMode.SONG else target }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Blurred cover behind everything (blur needs Android 12; older phones get the dimmed cover).
        Artwork(player.currentAlbum?.id, player.currentAlbum?.imageTag, Modifier.fillMaxSize().blur(60.dp).alpha(0.45f), cornerRadius = 0.dp, pixelSize = 200)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.2f), Color.Black.copy(alpha = 0.6f)))))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 28.dp).padding(bottom = 12.dp)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                IconButton(onClick = close, modifier = Modifier.align(if (inJam) Alignment.CenterStart else Alignment.Center)) {
                    Icon(Icons.Filled.KeyboardArrowDown, tr("Chiudi"), tint = Secondary)
                }
                if (inJam) JamBadge(model.jamHost.guests.size + 1) { showsJam = true }
            }
            if (mode == PlayerMode.SONG) {
                Spacer(Modifier.weight(1f))
                val scale by animateFloatAsState(if (player.isPlaying) 1f else 0.88f, spring(dampingRatio = 0.7f), label = "cover")
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Artwork(player.currentAlbum?.id, player.currentAlbum?.imageTag, Modifier.widthIn(max = 360.dp).fillMaxWidth().scale(scale), cornerRadius = 14.dp, pixelSize = 1000)
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.padding(bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    TitleMenu(compact = false, Modifier.weight(1f))
                    Heart()
                }
            } else {
                Row(Modifier.padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Artwork(player.currentAlbum?.id, player.currentAlbum?.imageTag, Modifier.size(64.dp), cornerRadius = 8.dp, pixelSize = 300)
                    TitleMenu(compact = true, Modifier.weight(1f))
                    Heart()
                }
                AnimatedContent(mode, transitionSpec = { (fadeIn() + slideInVertically { it / 4 }) togetherWith fadeOut() }, modifier = Modifier.weight(1f), label = "mode") { m ->
                    if (m == PlayerMode.QUEUE) QueueContent() else LyricsContent()
                }
            }
            Scrubber(Modifier.padding(top = if (mode == PlayerMode.SONG) 0.dp else 8.dp))
            Controls(large = mode == PlayerMode.SONG, Modifier.padding(vertical = if (mode == PlayerMode.SONG) 24.dp else 16.dp))
            if (mode == PlayerMode.SONG) Spacer(Modifier.heightIn(max = 44.dp).height(24.dp))
            BottomBar(mode, ::toggle)
        }
    }
    if (showsJam) me.paluello.jade.ui.jam.JamHostSheet { showsJam = false }
}

/** Tap the title for the song's menu: album, artist and the rest. */
@Composable
private fun TitleMenu(compact: Boolean, modifier: Modifier) {
    val player = model.player
    var menu by remember { mutableStateOf(false) }
    val track = player.current
    var showsJam by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(Modifier.fillMaxWidth().clickable { menu = true }, verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)) {
            Text(track?.name ?: tr("Niente in riproduzione"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (compact) 17.sp else 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track?.artistLine ?: "", color = Color.White.copy(alpha = 0.6f), fontSize = if (compact) 15.sp else 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (track != null) {
                if (track.albumId != null) MenuItem(tr("Vai all'album"), Icons.Filled.Album) { menu = false; model.openAlbum(track) }
                MenuItem(tr("Vai all'artista"), Icons.Filled.Mic) { menu = false; model.openArtist(track) }
                HorizontalDivider()
                TrackActionItems(track, onDismiss = { menu = false }, showsNavigation = false)
                HorizontalDivider()
            }
            val host = model.jamHost
            MenuItem(if (host.isOpen) tr("Ascolta insieme · %s", host.guests.size) else tr("Ascolta insieme"), Icons.Filled.Groups) { menu = false; showsJam = true }
        }
    }
    if (showsJam) me.paluello.jade.ui.jam.JamHostSheet { showsJam = false }
}

@Composable
private fun Heart() {
    val player = model.player
    val scope = rememberCoroutineScope()
    val track = player.current ?: return
    val liked = player.currentLiked
    IconButton(onClick = { scope.launch { model.toggleFavorite(track) } }, modifier = Modifier.size(44.dp)) {
        Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (liked) tr("Non mi piace più") else tr("Mi piace"), tint = Jade, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun Scrubber(modifier: Modifier) {
    val player = model.player
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val now = scrubbing?.toDouble() ?: player.currentTime
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Slider(
            value = now.toFloat().coerceIn(0f, maxOf(player.duration.toFloat(), 1f)),
            onValueChange = { scrubbing = it },
            onValueChangeFinished = { scrubbing?.let { player.seek(it.toDouble()) }; scrubbing = null },
            valueRange = 0f..maxOf(player.duration.toFloat(), 1f),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
        )
        Row {
            Text(Format.duration(now), fontSize = 12.sp, color = Secondary)
            Spacer(Modifier.weight(1f))
            Text("-" + Format.duration(maxOf(player.duration - now, 0.0)), fontSize = 12.sp, color = Secondary)
        }
    }
}

@Composable
private fun Controls(large: Boolean, modifier: Modifier) {
    val player = model.player
    val enabled = player.current != null
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        ShuffleButton()
        IconButton(onClick = { player.previous() }, enabled = enabled, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipPrevious, tr("Precedente"), tint = Color.White, modifier = Modifier.size(if (large) 44.dp else 36.dp))
        }
        IconButton(onClick = { player.togglePlayPause() }, enabled = enabled, modifier = Modifier.size(72.dp)) {
            Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (player.isPlaying) tr("Pausa") else tr("Riproduci"),
                tint = Color.White, modifier = Modifier.size(if (large) 60.dp else 48.dp))
        }
        IconButton(onClick = { player.next() }, enabled = enabled && player.canGoNext, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipNext, tr("Successivo"), tint = if (player.canGoNext) Color.White else Secondary, modifier = Modifier.size(if (large) 44.dp else 36.dp))
        }
        RepeatButton()
    }
}

/** Shuffle off → on → smart. Smart adds suggested songs from your library to the queue. */
@Composable
private fun ShuffleButton() {
    val mode = model.player.shuffleMode
    val label = when (mode) {
        PlayerModel.ShuffleMode.OFF -> tr("Casuale disattivato")
        PlayerModel.ShuffleMode.ON -> tr("Casuale")
        PlayerModel.ShuffleMode.SMART -> tr("Casuale intelligente")
    }
    IconButton(onClick = { model.player.cycleShuffle(!model.isOffline) }, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Shuffle, label, tint = if (mode == PlayerModel.ShuffleMode.OFF) Color.White.copy(alpha = 0.55f) else Jade)
            if (mode == PlayerModel.ShuffleMode.SMART) Icon(Icons.Filled.AutoAwesome, null, tint = Jade, modifier = Modifier.size(10.dp).offset(10.dp, (-10).dp))
            ActiveDot(mode != PlayerModel.ShuffleMode.OFF)
        }
    }
}

/** Repeat the whole queue → the song → off. */
@Composable
private fun RepeatButton() {
    val mode = model.player.repeatMode
    val label = when (mode) {
        PlayerModel.RepeatMode.OFF -> tr("Ripeti disattivato")
        PlayerModel.RepeatMode.ALL -> tr("Ripeti tutto")
        PlayerModel.RepeatMode.ONE -> tr("Ripeti il brano")
    }
    IconButton(onClick = { model.player.cycleRepeat() }, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (mode == PlayerModel.RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, label,
                tint = if (mode == PlayerModel.RepeatMode.OFF) Color.White.copy(alpha = 0.55f) else Jade)
            ActiveDot(mode != PlayerModel.RepeatMode.OFF)
        }
    }
}

@Composable
private fun ActiveDot(visible: Boolean) {
    Box(Modifier.offset(y = 16.dp).size(4.dp).alpha(if (visible) 1f else 0f).clip(CircleShape).background(Jade))
}

/** Lyrics on the left, the output picker in the middle under the source, queue on the right. */
@Composable
private fun BottomBar(mode: PlayerMode, toggle: (PlayerMode) -> Unit) {
    val player = model.player
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (player.isLocal) Icons.Filled.DownloadForOffline else Icons.Filled.Radio, null, tint = Secondary, modifier = Modifier.size(12.dp))
                Spacer(Modifier.size(4.dp))
                Text(if (player.isLocal) tr("Sul dispositivo") else tr("Streaming"), fontSize = 12.sp, color = Secondary)
            }
            IconButton(onClick = { showOutputSwitcher(context) }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Filled.SpeakerGroup, tr("Scegli dove ascoltare"), tint = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            ModeButton(mode == PlayerMode.LYRICS, Icons.Filled.FormatQuote, tr("Testo")) { toggle(PlayerMode.LYRICS) }
            Spacer(Modifier.weight(1f))
            ModeButton(mode == PlayerMode.QUEUE, Icons.AutoMirrored.Filled.FormatListBulleted, tr("In coda")) { toggle(PlayerMode.QUEUE) }
        }
    }
}

/** Android's own speaker and headphones picker (the AirPlay button on iPhone). */
internal fun showOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= 34) {
        if (MediaRouter2.getInstance(context).showSystemOutputSwitcher()) return
    }
    runCatching {
        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
internal fun ModeButton(active: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp).clip(CircleShape).background(if (active) Jade else Color.Transparent)) {
        Icon(icon, label, tint = if (active) Color.Black else Jade)
    }
}

/** The queue inside the player: what's next. Hold the handle to move a song; swipe to remove. */
@Composable
private fun QueueContent() {
    val player = model.player
    val upcoming = player.playQueue.upcoming
    val rowHeight = with(LocalDensity.current) { 64.dp.toPx() }
    var dragged by remember { mutableIntStateOf(-1) }
    var offset by remember { mutableFloatStateOf(0f) }
    LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
        item {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Text(tr("Prossimi brani"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                    Text(Format.totalMinutes(upcoming.map { it.durationSeconds }), color = Secondary)
                }
                if (player.shuffleMode == PlayerModel.ShuffleMode.SMART) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AutoAwesome, null, tint = Secondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(tr("Casuale intelligente: ogni tre brani uno consigliato dalla tua libreria. Scorri per toglierlo."), fontSize = 13.sp, color = Secondary)
                    }
                }
            }
        }
        if (upcoming.isEmpty()) item {
            EmptyState(tr("Nient'altro in coda"), Icons.AutoMirrored.Filled.FormatListBulleted, tr("Tieni premuto un brano o scorri verso destra per aggiungerlo."))
        }
        itemsIndexed(upcoming) { i, track ->
            val isDragged = i == dragged
            Row(
                Modifier.fillMaxWidth().height(64.dp)
                    .graphicsLayer { if (isDragged) { translationY = offset; shadowElevation = 8f } }
                    .background(if (isDragged) Color(0xFF2C2C2E) else Color.Transparent),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                me.paluello.jade.ui.screens.SwipeToRemove(background = if (isDragged) Color(0xFF2C2C2E) else Color.Black.copy(alpha = 0.001f), onRemove = { player.removeFromQueue(player.index + 1 + i) }) {
                    Box(Modifier.fillMaxWidth().background(Color.Transparent)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                TrackRow(track, player.queue, showsCover = true, swipes = false, showsMore = true,
                                    tag = if (track.id in player.suggestedIds) tr("Consigliato") else null,
                                    onTap = { player.jump(player.index + 1 + i) })
                            }
                            Icon(
                                Icons.Filled.DragHandle, tr("Sposta"), tint = Secondary,
                                modifier = Modifier.size(44.dp).padding(10.dp).pointerInput(upcoming.size) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { dragged = i; offset = 0f },
                                        onDragEnd = { dragged = -1; offset = 0f },
                                        onDragCancel = { dragged = -1; offset = 0f },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            offset += amount.y
                                            val from = dragged
                                            if (from < 0) return@detectDragGesturesAfterLongPress
                                            if (offset > rowHeight / 2 && from < player.playQueue.upcoming.lastIndex) {
                                                player.moveUpcoming(from, from + 1); dragged = from + 1; offset -= rowHeight
                                            } else if (offset < -rowHeight / 2 && from > 0) {
                                                player.moveUpcoming(from, from - 1); dragged = from - 1; offset += rowHeight
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Lyrics from Jellyfin. Synced lyrics follow the song: the current line lights up and scrolls up; tap a line to jump. */
@Composable
private fun LyricsContent() {
    val player = model.player
    var lyrics by remember { mutableStateOf<Lyrics?>(null) }
    var loading by remember { mutableStateOf(true) }
    // Jade-Server's opinion on these lyrics: a warning shows when they are probably another song's.
    var report by remember { mutableStateOf<me.paluello.jade.core.server.LyricsReport?>(null) }
    val currentId = player.current?.id
    LaunchedEffect(currentId) {
        loading = true
        report = null
        lyrics = model.lyrics(player.current)
        loading = false
        if (lyrics != null && currentId != null && model.jadeServer.isConnected && !model.isOffline) {
            report = runCatching { model.jadeServer.lyricsReport(currentId) }.getOrNull()
        }
    }
    // Lyrics opened and closed within a few seconds: Jade-Server is told, without asking the person. On its own
    // it means nothing; from two people, or on three days, the server checks the song again.
    val shownId = if (lyrics != null) currentId else null
    androidx.compose.runtime.DisposableEffect(shownId) {
        val shownAt = System.currentTimeMillis()
        onDispose {
            if (shownId != null && System.currentTimeMillis() - shownAt < QUICK_CLOSE_MS &&
                model.jadeServer.isConnected && !model.isOffline && !model.isDemo) {
                val server = model.jadeServer
                model.scope.launch { runCatching { server.sendLyricsSignal(shownId) } }
            }
        }
    }
    val l = lyrics
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        l == null -> EmptyState(tr("Nessun testo"), Icons.Filled.FormatQuote, if (model.isOffline) tr("I testi si caricano quando sei online.") else tr("Jellyfin non ha il testo di questo brano."))
        else -> {
            val active = l.activeLine(player.currentTime + 0.2)
            val state = rememberLazyListState()
            LaunchedEffect(active) {
                if (active != null) state.animateScrollToItem(active, scrollOffset = -(state.layoutInfo.viewportSize.height * 0.3f).toInt())
            }
            Column(Modifier.fillMaxSize()) {
            report?.takeIf { it.isDoubtful }?.let { DoubtfulLyricsNote(it.explanation) }
            LazyColumn(state = state, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 40.dp)) {
                itemsIndexed(l.lines) { index, line ->
                    val alpha = when {
                        !l.isSynced -> 1f
                        active == null -> 0.45f
                        index == active -> 1f
                        index < active -> 0.3f
                        else -> 0.45f
                    }
                    val scale by animateFloatAsState(if (!l.isSynced || index == active) 1f else 0.96f, label = "line")
                    Text(
                        line.text.ifEmpty { "♪" }, color = Color.White.copy(alpha = alpha), fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp,
                        modifier = Modifier.fillMaxWidth()
                            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                            .clickable(enabled = l.isSynced && line.start != null) { line.start?.let { player.seek(it) } },
                    )
                }
            }
            }
        }
    }
}

/** Lyrics closed sooner than this count as a hint that they may be wrong (the server needs several). */
private const val QUICK_CLOSE_MS = 4_000L

/** A small warning above lyrics that Jade-Server thinks belong to another song or version. */
@Composable
private fun DoubtfulLyricsNote(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.1f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Warning, null, tint = Jade)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("Forse non è il testo giusto"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        }
    }
}

