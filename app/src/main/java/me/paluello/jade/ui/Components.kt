package me.paluello.jade.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowCircleDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import me.paluello.jade.AppModel
import me.paluello.jade.JadeApp
import me.paluello.jade.core.covers.CoverRef
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.data.Album
import me.paluello.jade.data.Download
import me.paluello.jade.data.Library
import me.paluello.jade.data.Track
import me.paluello.jade.downloads.DownloadManager
import java.io.File

val model: AppModel get() = JadeApp.model

/** Collects a flow of the open library; `initial` until the first value (or when signed out). */
@Composable
fun <T> libraryFlow(vararg keys: Any?, initial: T, flow: (Library) -> Flow<T>): State<T> {
    val library = model.library
    val source = remember(library, *keys) { library?.let(flow) ?: emptyFlow() }
    return source.collectAsState(initial)
}

/** True for a tab's own first screen, which has no back arrow. */
val LocalIsRoot = compositionLocalOf { false }

/** A page with a title bar: the back arrow on pushed pages, and actions on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    actions: @Composable RowScope.() -> Unit = {},
    showsTitleBar: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    val navigator = LocalNavigator.current
    val isRoot = LocalIsRoot.current
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Color.Black,
        topBar = {
            if (showsTitleBar) {
                TopAppBar(
                    title = {
                        Text(
                            title,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (isRoot) 28.sp else 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (!isRoot) {
                            IconButton(onClick = { navigator.pop() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Indietro"))
                            }
                        }
                    },
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black, scrolledContainerColor = Color.Black),
                )
            }
        },
        content = content,
    )
}

/** Centered message for empty screens (iOS ContentUnavailableView). */
@Composable
fun EmptyState(title: String, icon: ImageVector, description: String? = null, modifier: Modifier = Modifier, actions: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Secondary, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodyMedium, color = Secondary, textAlign = TextAlign.Center)
        }
        actions()
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

// region Artwork

object ArtColors {
    private val palette = listOf(
        Color(0.31f, 0.43f, 0.48f), Color(0.79f, 0.64f, 0.15f),
        Color(0.71f, 0.33f, 0.24f), Color(0.18f, 0.24f, 0.27f),
        Color(0.85f, 0.70f, 0.43f), Color(0.63f, 0.32f, 0.18f),
        Color(0.42f, 0.31f, 0.44f), Color(0.05f, 0.42f, 0.32f),
    )

    /** A muted colour picked from the id, so covers stay distinguishable while loading or when missing. */
    fun color(id: String, offset: Int = 0): Color {
        var sum = 0
        id.codePoints().forEach { sum = (sum * 31 + it) and 0xFFFF }
        return palette[(sum + offset) % palette.size]
    }

    fun seed(id: String): Int {
        var sum = 0
        id.codePoints().forEach { sum = (sum * 17 + it) and 0xFFFF }
        return sum
    }
}

/** A cover from Jellyfin, with a quiet placeholder while it loads or when there is none. */
@Composable
fun Artwork(itemId: String?, tag: String?, modifier: Modifier = Modifier, cornerRadius: Dp = 8.dp, pixelSize: Int = 400) {
    val id = itemId ?: ""
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(cornerRadius)).background(ArtColors.color(id)),
        contentAlignment = Alignment.Center,
    ) {
        if (model.isDemo) DemoArt(id) else Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.6f))
        CoverImage(itemId, tag, pixelSize)
    }
}

/** An image of the library filling the space it is given, from the device (see CoverLibrary); nothing while there is none. */
@Composable
fun CoverImage(itemId: String?, tag: String?, pixels: Int) {
    if (itemId == null || model.isDemo) return
    val covers = model.covers
    val ref = CoverRef(itemId, tag)
    // What is on the device shows at once, even if smaller or older; the right one goes over it when it is here.
    val early = remember(itemId) { covers.closest(ref, pixels) }
    var right by remember(itemId) { mutableStateOf<File?>(null) }
    // Asks again when Jellyfin is back or is reached another way.
    LaunchedEffect(ref, pixels, model.isOffline, model.session?.baseUrl) { covers.file(ref, pixels)?.let { right = it } }
    for (file in listOfNotNull(early, right).distinct()) {
        AsyncImage(model = file, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** A cover from a plain URL (catalog albums not in the library yet). */
@Composable
fun RemoteCover(url: String?, seed: String, modifier: Modifier = Modifier, cornerRadius: Dp = 8.dp) {
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(cornerRadius)).background(ArtColors.color(seed)),
        contentAlignment = Alignment.Center,
    ) {
        if (model.isDemo) DemoArt(seed) else Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.6f))
        if (url != null) AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/**
 * Abstract cover art for the demo library (screenshots and the website), so no real artwork is needed.
 * Saturated colours and a different composition for each id, so a shelf of covers looks varied.
 * The same rules are in the iPhone app, so both draw the same cover for the same id.
 */
@Composable
fun DemoArt(id: String, modifier: Modifier = Modifier) {
    val seed = DemoCovers.seed(id)
    val (bg, fg) = DemoCovers.palette[seed % DemoCovers.palette.size]
    val shape = (seed shr 4) % 6
    BoxWithConstraints(
        modifier.fillMaxSize().clipToBounds().drawBehind {
            val s = minOf(size.width, size.height)
            val c = Offset(size.width / 2, size.height / 2)
            drawRect(bg)
            when (shape) {
                0 -> { // a sun over the horizon
                    drawCircle(fg, radius = s * 0.25f, center = Offset(c.x, c.y - s * 0.08f))
                    drawRect(fg, topLeft = Offset(0f, size.height - s * 0.3f), size = Size(size.width, s * 0.3f))
                }
                1 -> { // a grid of dots
                    val d = s * 0.13f
                    val gap = s * 0.09f
                    val total = 4 * d + 3 * gap
                    for (r in 0 until 4) for (k in 0 until 4) {
                        drawCircle(fg, radius = d / 2, center = Offset(c.x - total / 2 + d / 2 + k * (d + gap), c.y - total / 2 + d / 2 + r * (d + gap)))
                    }
                }
                3 -> { // rings from a corner
                    for (i in 1 until 6) {
                        drawCircle(fg, radius = s * 0.18f * i, center = Offset(c.x - s * 0.5f, c.y + s * 0.5f), style = Stroke(width = s * 0.055f))
                    }
                }
                4 -> rotate(35f, pivot = c) { // slanted stripes
                    val w = s * 0.07f
                    val total = 19 * w
                    for (i in 0 until 10) {
                        drawRect(fg, topLeft = Offset(c.x - total / 2 + i * 2 * w, c.y - s * 0.8f), size = Size(w, s * 1.6f))
                    }
                }
                5 -> drawCircle(fg, radius = s * 0.75f, center = Offset(c.x + s * 0.5f, c.y + s * 0.5f)) // a quarter circle
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (shape == 2) { // one big letter
            val s = minOf(maxWidth, maxHeight)
            Text(
                DemoCovers.letters[seed % DemoCovers.letters.length].toString(),
                color = fg,
                fontWeight = FontWeight.Black,
                fontSize = (s.value * 0.95f).sp,
                lineHeight = (s.value * 0.95f).sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.offset(x = s * 0.12f, y = s * 0.1f),
            )
        }
    }
}

private object DemoCovers {
    val palette = listOf(
        Color(1.00f, 0.79f, 0.24f) to Color(0.08f, 0.08f, 0.08f),
        Color(0.15f, 0.28f, 1.00f) to Color(1.00f, 0.44f, 0.71f),
        Color(0.95f, 0.22f, 0.17f) to Color(0.96f, 0.92f, 0.84f),
        Color(0.71f, 0.95f, 0.29f) to Color(0.15f, 0.28f, 1.00f),
        Color(1.00f, 0.44f, 0.71f) to Color(1.00f, 0.79f, 0.24f),
        Color(0.07f, 0.71f, 0.65f) to Color(1.00f, 0.48f, 0.10f),
        Color(0.48f, 0.23f, 1.00f) to Color(0.71f, 0.95f, 0.29f),
        Color(1.00f, 0.48f, 0.10f) to Color(0.08f, 0.08f, 0.08f),
        Color(0.96f, 0.92f, 0.84f) to Color(0.95f, 0.22f, 0.17f),
        Color(0.08f, 0.08f, 0.08f) to Color(1.00f, 0.79f, 0.24f),
    )
    const val letters = "AJMRSKOWEZ"

    fun seed(id: String): Int {
        var sum = 0
        id.codePoints().forEach { sum = (sum * 59 + it) and 0xFFFF }
        return sum
    }
}

// endregion

/** Square album cover with title and artist underneath, as in the Library grid. */
@Composable
fun AlbumCard(album: Album, modifier: Modifier = Modifier, showsArtist: Boolean = true) {
    val navigator = LocalNavigator.current
    Column(modifier.clickable { navigator.push(Route.AlbumPage(album)) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Artwork(album.id, album.imageTag, Modifier.fillMaxWidth())
        Text(album.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val artist = album.albumArtistName
        if (showsArtist && artist != null) {
            Text(artist, style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else if (album.year != null) {
            Text(album.year.toString(), style = MaterialTheme.typography.bodySmall, color = Secondary)
        }
    }
}

/** Horizontal shelf of album cards, used on Home. */
@Composable
fun AlbumShelf(title: String, albums: List<Album>, cardWidth: Dp = 150.dp) {
    if (albums.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(albums, key = { it.id }) { AlbumCard(it, Modifier.width(cardWidth)) }
        }
    }
}

/** A grid of album cards that adapts to the width (about 150 dp each), for use inside a scrolling column. */
@Composable
fun AlbumGrid(albums: List<Album>, modifier: Modifier = Modifier, showsArtist: Boolean = true) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = maxOf(2, ((maxWidth + 14.dp) / (164.dp)).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            albums.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { AlbumCard(it, Modifier.weight(1f), showsArtist) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Big tile with icon and title (Home shortcuts, Library tiles). */
@Composable
fun ShortcutTile(title: String, icon: ImageVector, modifier: Modifier = Modifier, badge: Int = 0, onClick: () -> Unit) {
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(12.dp)).background(TileFill).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = Jade, modifier = Modifier.width(28.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        if (badge > 0) {
            Box(Modifier.clip(CircleShape).background(Jade).widthIn(min = 22.dp).height(22.dp).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                Text("$badge", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** "Riproduci" and "Casuale", side by side. */
@Composable
fun PlayButtons(tracks: List<Track>, modifier: Modifier = Modifier, context: String? = null) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(onClick = { model.play(tracks, context = context) }, modifier = Modifier.weight(1f).height(48.dp), enabled = tracks.isNotEmpty()) {
            Icon(Icons.Filled.PlayArrow, null, tint = Jade); Spacer(Modifier.width(6.dp)); Text(tr("Riproduci"), color = Jade, fontWeight = FontWeight.SemiBold)
        }
        FilledTonalButton(onClick = { model.play(tracks, shuffled = true, context = context) }, modifier = Modifier.weight(1f).height(48.dp), enabled = tracks.isNotEmpty()) {
            Icon(Icons.Filled.Shuffle, null, tint = Jade); Spacer(Modifier.width(6.dp)); Text(tr("Casuale"), color = Jade, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * One song in a list: tap plays it within `queue`. Long press for every action;
 * swipe right to play it next, swipe left to like it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    queue: List<Track>,
    modifier: Modifier = Modifier,
    showsCover: Boolean = false,
    leading: String? = null,
    swipes: Boolean = true,
    subtitle: String? = null,
    showsMore: Boolean = false,
    tag: String? = null,
    onTap: (() -> Unit)? = null,
    /** A third line in yellow: why the song is in a mix. */
    note: String? = null,
    /** "Non mi interessa" in the long-press menu: true hides the whole artist. */
    onHide: ((Boolean) -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val playable = model.isPlayable(track)
    val row: @Composable () -> Unit = {
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (swipes) Color.Black else Color.Transparent)
                    .combinedClickable(
                        onClick = {
                            if (playable) {
                                if (onTap != null) onTap() else model.play(queue, queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0))
                            }
                        },
                        onLongClick = { menu = true },
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TrackRowContent(track, showsCover, leading, subtitle, tag, Modifier.weight(1f), playable, note)
                if (showsMore) {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.MoreHoriz, tr("Altre azioni"))
                    }
                }
            }
            TrackActionsMenu(track, expanded = menu, onDismiss = { menu = false }) {
                if (onHide != null) {
                    HorizontalDivider()
                    MenuItem(tr("Non mi interessa questo brano"), Icons.Filled.ThumbDown) { menu = false; onHide(false) }
                    val artist = track.albumArtistName ?: track.artistNames
                    if (artist != null) MenuItem(tr("Non suggerirmi più %s", artist), Icons.Filled.PersonOff) { menu = false; onHide(true) }
                }
            }
        }
    }
    if (swipes) TrackSwipes(track, modifier, row) else Box(modifier) { row() }
}

@Composable
private fun TrackRowContent(track: Track, showsCover: Boolean, leading: String?, subtitle: String?, tag: String?, modifier: Modifier, playable: Boolean, note: String? = null) {
    val state = model.downloads.states[track.id]
    val isCurrent = model.player.current?.id == track.id
    Row(modifier.then(if (playable) Modifier else Modifier.background(Color.Transparent)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val alpha = if (playable) 1f else 0.4f
        if (showsCover) {
            Artwork(track.albumId, null, Modifier.size(44.dp), cornerRadius = 4.dp, pixelSize = 120)
        } else if (leading != null) {
            Text(leading, color = Secondary.copy(alpha = alpha), textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    track.name,
                    color = (if (isCurrent) Jade else Color.White).copy(alpha = alpha),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (tag != null) {
                    Text(
                        tag, color = Jade, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.clip(CircleShape).background(Jade.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            val line = subtitle ?: track.artistLine
            if (line != null) Text(line, style = MaterialTheme.typography.bodySmall, color = Secondary.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, fontSize = 12.sp, color = Jade.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (track.isFavorite) Icon(Icons.Filled.Favorite, tr("Piaciuto"), tint = Jade, modifier = Modifier.size(14.dp))
        when (state) {
            Download.DONE -> Icon(Icons.Filled.ArrowCircleDown, tr("Scaricato"), tint = Secondary, modifier = Modifier.size(14.dp))
            Download.QUEUED -> {
                val p = model.downloads.progress[track.id] ?: 0.0
                CircularProgressIndicator(progress = { p.toFloat() }, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }
        Text(Format.duration(track.durationSeconds), style = MaterialTheme.typography.bodySmall, color = Secondary.copy(alpha = alpha))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackSwipes(track: Track, modifier: Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        when (value) {
            SwipeToDismissBoxValue.StartToEnd -> model.playNext(listOf(track))
            SwipeToDismissBoxValue.EndToStart -> scope.launch { model.toggleFavorite(track) }
            SwipeToDismissBoxValue.Settled -> {}
        }
        false
    })
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        backgroundContent = {
            val start = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val end = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Box(
                Modifier.fillMaxSize().background(
                    when {
                        start -> Jade
                        end -> Color(0xFFFF375F)
                        else -> Color.Transparent
                    },
                ).padding(horizontal = 20.dp),
                contentAlignment = if (start) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (start) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = Color.Black); Spacer(Modifier.width(8.dp)); Text(tr("Riproduci dopo"), color = Color.Black)
                }
                if (end) Icon(if (track.isFavorite) Icons.Filled.HeartBroken else Icons.Filled.Favorite, if (track.isFavorite) tr("Non mi piace più") else tr("Mi piace"), tint = Color.White)
            }
        },
        content = { content() },
    )
}

/** Everything you can do with a song: the long-press menu, also used by the player. */
@Composable
fun TrackActionsMenu(track: Track, expanded: Boolean, onDismiss: () -> Unit, showsNavigation: Boolean = true, extra: @Composable ColumnScope.() -> Unit = {}) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        TrackActionItems(track, onDismiss, showsNavigation)
        extra()
    }
}

@Composable
fun TrackActionItems(track: Track, onDismiss: () -> Unit, showsNavigation: Boolean = true) {
    val scope = rememberCoroutineScope()
    val state = model.downloads.states[track.id]
    fun act(block: () -> Unit) { onDismiss(); block() }
    MenuItem(tr("Riproduci dopo"), Icons.AutoMirrored.Filled.QueueMusic) { act { model.playNext(listOf(track)) } }
    MenuItem(tr("Aggiungi in coda"), Icons.AutoMirrored.Filled.PlaylistAdd) { act { model.addToQueue(listOf(track)) } }
    if (!model.isOffline) {
        MenuItem(tr("Avvia radio"), Icons.Filled.Radio) { act { scope.launch { model.startRadio(AppModel.RadioSeed.FromTrack(track)) } } }
    }
    HorizontalDivider()
    MenuItem(if (track.isFavorite) tr("Non mi piace più") else tr("Mi piace"), if (track.isFavorite) Icons.Filled.HeartBroken else Icons.Filled.FavoriteBorder) {
        act { scope.launch { model.toggleFavorite(track) } }
    }
    if (state == null || state == Download.FAILED) {
        MenuItem(tr("Scarica"), Icons.Outlined.ArrowCircleDown) { act { model.downloads.download(listOf(track)) } }
    } else {
        MenuItem(if (state == Download.DONE) tr("Rimuovi download") else tr("Annulla download"), Icons.Filled.Delete, destructive = true) {
            act { model.downloads.remove(listOf(track)) }
        }
    }
    if (showsNavigation) {
        HorizontalDivider()
        if (track.albumId != null) MenuItem(tr("Vai all'album"), Icons.Filled.Album) { act { model.openAlbum(track) } }
        MenuItem(tr("Vai all'artista"), Icons.Filled.Mic) { act { model.openArtist(track) } }
    }
}

@Composable
fun MenuItem(text: String, icon: ImageVector? = null, destructive: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (destructive) Danger else Color.White
    DropdownMenuItem(
        text = { Text(text, color = color) },
        leadingIcon = icon?.let { { Icon(it, null, tint = color) } },
        enabled = enabled,
        onClick = onClick,
    )
}

/** Download control for a group of songs (album, playlist, liked songs). */
@Composable
fun DownloadButton(tracks: List<Track>) {
    var menu by remember { mutableStateOf(false) }
    val state = model.downloads.state(tracks)
    Box {
        when (state) {
            DownloadManager.CollectionState.NONE ->
                IconButton(onClick = { model.downloads.download(tracks) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Outlined.ArrowCircleDown, tr("Scarica")) }
            DownloadManager.CollectionState.DOWNLOADING ->
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Downloading, tr("Download in corso"), tint = Jade) }
            DownloadManager.CollectionState.DONE ->
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.DownloadForOffline, tr("Scaricato"), tint = Jade) }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (state == DownloadManager.CollectionState.DOWNLOADING) {
                MenuItem(tr("Annulla download"), Icons.Filled.Close, destructive = true) { menu = false; model.downloads.remove(tracks) }
            } else {
                MenuItem(tr("Rimuovi download"), Icons.Filled.Delete, destructive = true) { menu = false; model.downloads.remove(tracks) }
            }
        }
    }
}

/** The "…" menu of albums and playlists: play next, add to queue, and optionally a radio. */
@Composable
fun CollectionMoreButton(tracks: List<Track>, radio: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }, enabled = tracks.isNotEmpty()) { Icon(Icons.Filled.MoreHoriz, tr("Altro")) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            MenuItem(tr("Riproduci dopo"), Icons.AutoMirrored.Filled.QueueMusic) { menu = false; model.playNext(tracks) }
            MenuItem(tr("Aggiungi in coda"), Icons.AutoMirrored.Filled.PlaylistAdd) { menu = false; model.addToQueue(tracks) }
            if (radio != null && !model.isOffline) MenuItem(tr("Avvia radio"), Icons.Filled.Radio) { menu = false; radio() }
        }
    }
}

/** Small rounded label, such as "In libreria" or "Richiesto". */
@Composable
fun Pill(text: String, color: Color, background: Color, modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(CircleShape).background(background).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** A row of a settings list: title on the left, value on the right. */
@Composable
fun LabeledRow(title: String, value: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        if (value != null) Text(value, color = Secondary)
        trailing()
    }
}

/** Green "Ok" or orange "Non raggiungibile". */
@Composable
fun StatusDot(ok: Boolean, okText: String = tr("Ok"), badText: String = tr("Non raggiungibile")) {
    val color = if (ok) StatusGreen else StatusOrange
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(if (ok) okText else badText, color = color, fontSize = 12.sp)
    }
}

/** A rounded group of rows, like an iOS inset list section. */
@Composable
fun FormSection(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (header != null) Text(header.uppercase(), color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF1C1C1E)), content = content)
        if (footer != null) Text(footer, color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

/** A tappable row inside a FormSection. */
@Composable
fun FormButton(text: String, icon: ImageVector? = null, destructive: Boolean = false, enabled: Boolean = true, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    val color = when {
        !enabled -> Secondary
        destructive -> Danger
        else -> Jade
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, color = color, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** The yellow-bordered card, such as "Cerca online". */
@Composable
fun HighlightCard(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Jade.copy(alpha = 0.14f))
            .border(1.dp, Jade.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

