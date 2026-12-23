package me.paluello.jade.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import me.paluello.jade.AppModel
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.data.Album
import me.paluello.jade.data.Artist
import me.paluello.jade.data.Track
import me.paluello.jade.ui.AlbumGrid
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.CollectionMoreButton
import me.paluello.jade.ui.DemoArt
import me.paluello.jade.ui.DownloadButton
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.PlayButtons
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.TrackRow
import me.paluello.jade.ui.libraryFlow
import me.paluello.jade.ui.model

@Composable
fun AlbumDetailScreen(album: Album) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val tracks by libraryFlow(album.id, initial = emptyList<Track>()) { it.dao.observeTracksOfAlbum(album.id) }
    var artist by remember { mutableStateOf<Artist?>(null) }
    LaunchedEffect(album.id) { artist = runCatching { model.library?.artistForAlbum(album.id) }.getOrNull() }
    val hasDiscs = tracks.mapNotNull { it.discNumber }.toSet().size > 1

    fun number(track: Track): String {
        val n = track.trackNumber ?: return ""
        val disc = track.discNumber
        return if (hasDiscs && disc != null) "$disc.$n" else "$n"
    }

    val subtitle = buildList {
        album.year?.let { add(it.toString()) }
        if (tracks.isNotEmpty()) { add(Format.songs(tracks.size)); add(Format.totalMinutes(tracks.map { it.durationSeconds })) }
    }.joinToString(" · ")

    Page("", actions = {
        DownloadButton(tracks)
        CollectionMoreButton(tracks) { scope.launch { model.startRadio(AppModel.RadioSeed.FromAlbum(album)) } }
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Artwork(album.id, album.imageTag, Modifier.widthIn(max = 280.dp).fillMaxWidth(), cornerRadius = 12.dp, pixelSize = 800)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(album.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        val a = artist
                        val name = album.albumArtistName ?: a?.name
                        if (name != null) {
                            Text(
                                name, style = MaterialTheme.typography.titleLarge,
                                modifier = if (a != null) Modifier.clickable { navigator.push(Route.ArtistPage(a)) } else Modifier,
                            )
                        }
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                    PlayButtons(tracks)
                }
            }
            items(tracks, key = { it.id }) { TrackRow(it, tracks, leading = number(it)) }
        }
    }
}

/** Artist: a big photo with the name over it, your most played songs, four albums, then the discography. */
@Composable
fun ArtistDetailScreen(artist: Artist) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val albums by libraryFlow(artist.id, initial = emptyList<Album>()) { it.dao.observeAlbumsOfArtist(artist.id) }
    var looseTracks by remember { mutableStateOf(emptyList<Track>()) }
    var topTracks by remember { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(artist.id) { looseTracks = runCatching { model.library?.looseTracks(artist.id) }.getOrNull().orEmpty() }
    LaunchedEffect(artist.id, albums) { topTracks = runCatching { model.library?.topTracks(artist.id, 10) }.getOrNull().orEmpty() }
    val latest = albums.sortedByDescending { it.year ?: 0 }
    val albumNames = albums.associate { it.id to it.name }

    fun playAll(shuffled: Boolean) = scope.launch {
        val library = model.library ?: return@launch
        val all = mutableListOf<Track>()
        for (album in latest.reversed()) all += runCatching { library.dao.tracksOfAlbum(album.id) }.getOrDefault(emptyList())
        all += looseTracks
        model.play(all, shuffled = shuffled)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
            // Hero: the photo fills the width; the name sits on it, play buttons beside.
            Box(Modifier.fillMaxWidth().height(380.dp).background(Color(0xFF1F1F1F)), contentAlignment = Alignment.BottomStart) {
                if (model.isDemo) DemoArt(artist.id) else Icon(Icons.Filled.Mic, null, tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.size(60.dp).align(Alignment.Center))
                model.coverUrl(artist.id, artist.imageTag, 1200)?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 0.75f to Color.Black.copy(alpha = 0.15f), 1f to Color.Black.copy(alpha = 0.85f))))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 18.dp), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(artist.name, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 42.sp)
                        Text(if (albums.size == 1) tr("1 album") else tr("%s album", albums.size), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
                    }
                    val glass = IconButtonDefaults.iconButtonColors(containerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White)
                    if (!model.isOffline) {
                        IconButton(onClick = { scope.launch { model.startRadio(AppModel.RadioSeed.FromArtist(artist)) } }, colors = glass, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Radio, tr("Avvia radio"))
                        }
                        Spacer(Modifier.size(8.dp))
                    }
                    IconButton(onClick = { playAll(true) }, colors = glass, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.Shuffle, tr("Casuale")) }
                    Spacer(Modifier.size(8.dp))
                    IconButton(
                        onClick = { playAll(false) },
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Jade, contentColor = Color.Black),
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Filled.PlayArrow, tr("Riproduci"), modifier = Modifier.size(32.dp)) }
                }
            }

            if (topTracks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("Brani più ascoltati"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
                    topTracks.forEachIndexed { i, track ->
                        val album = track.albumId?.let { albumNames[it] } ?: tr("Singolo")
                        TrackRow(track, topTracks, showsCover = true, subtitle = "$album · ${track.artistLine ?: artist.name}", showsMore = true)
                        if (i < topTracks.lastIndex) HorizontalDivider(Modifier.padding(start = 72.dp), color = Color.White.copy(alpha = 0.08f))
                    }
                }
            }

            if (albums.isNotEmpty()) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Album"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (albums.size > 4 || looseTracks.isNotEmpty()) {
                            TextButton(onClick = { navigator.push(Route.Discography(artist)) }) { Text(tr("Vedi tutto"), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    AlbumGrid(latest.take(4), showsArtist = false)
                }
            }

            if (albums.isEmpty() && looseTracks.isNotEmpty() && topTracks.isEmpty()) {
                Column { looseTracks.forEach { TrackRow(it, looseTracks, showsCover = true, showsMore = true) } }
            }

            if (albums.isEmpty() && looseTracks.isEmpty()) {
                EmptyState(tr("Ancora niente qui"), Icons.Filled.Mic, tr("Gli album di %s compaiono dopo la sincronizzazione.", artist.name))
            }
        }
        IconButton(
            onClick = { navigator.pop() },
            colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.35f), contentColor = Color.White),
            modifier = Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Indietro")) }
    }
}

/** Every album of the artist, then songs that belong to no album. */
@Composable
fun DiscographyScreen(artist: Artist) {
    var albums by remember { mutableStateOf(emptyList<Album>()) }
    var looseTracks by remember { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(artist.id) {
        looseTracks = runCatching { model.library?.looseTracks(artist.id) }.getOrNull().orEmpty()
        albums = runCatching { model.library?.dao?.albumsOfArtist(artist.id) }.getOrNull().orEmpty()
    }
    Page(tr("Discografia")) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            AlbumGrid(albums.sortedByDescending { it.year ?: 0 }, Modifier.padding(horizontal = 16.dp), showsArtist = false)
            if (looseTracks.isNotEmpty()) {
                Text(tr("Brani"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
                Column { looseTracks.forEach { TrackRow(it, looseTracks, showsCover = true) } }
            }
        }
    }
}
