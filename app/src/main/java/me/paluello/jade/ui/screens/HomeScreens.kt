package me.paluello.jade.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.paluello.jade.data.Album
import me.paluello.jade.ui.AlbumGrid
import me.paluello.jade.ui.AlbumShelf
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.ShortcutTile
import me.paluello.jade.ui.TileFill
import me.paluello.jade.ui.libraryFlow
import me.paluello.jade.ui.model
import me.paluello.jade.ui.server.LearningCard
import me.paluello.jade.ui.server.SuggestedSong
import me.paluello.jade.ui.server.SuggestionShelf
import me.paluello.jade.ui.server.songs
import java.time.LocalTime

/** Offline and sync status, shown in the title bar of Home and Library. */
@Composable
fun SyncStatus() {
    if (model.isOffline) {
        Icon(Icons.Filled.WifiOff, "Offline", tint = Secondary, modifier = Modifier.padding(horizontal = 8.dp))
    } else if (model.isSyncing) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            CircularProgressIndicator(Modifier.padding(2.dp).width(16.dp), strokeWidth = 2.dp)
            val progress = model.syncProgress
            if (progress != null && progress.total > 0) {
                Spacer(Modifier.width(6.dp))
                Text("${progress.done}/${progress.total}", fontSize = 12.sp, color = Secondary)
            }
        }
    }
}

/** Top-right on Home: opens the download progress, with the number of songs still coming down. */
@Composable
fun DownloadsToolbarButton() {
    val navigator = LocalNavigator.current
    val active = model.downloads.activeCount
    IconButton(onClick = { navigator.push(Route.DownloadQueue) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Download, if (active > 0) "Download, $active in corso" else "Download", tint = if (active > 0) Jade else androidx.compose.ui.graphics.Color.White)
            if (active > 0) Text(if (active > 999) "999+" else "$active", color = Jade, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Home: shortcuts, suggestions, recently played, recently added. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val downloaded by libraryFlow(initial = emptyList<Album>()) { it.dao.observeDownloadedAlbums() }
    val recentlyPlayed by libraryFlow(initial = emptyList<Album>()) { it.dao.observeRecentlyPlayedAlbums(12) }
    val recentlyAdded by libraryFlow(initial = emptyList<Album>()) { it.dao.observeRecentlyAddedAlbums(16) }
    var forYou by remember { mutableStateOf(emptyList<SuggestedSong>()) }
    var rediscover by remember { mutableStateOf(emptyList<SuggestedSong>()) }
    var learning by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    val server = model.jadeServer

    suspend fun loadSuggestions() {
        if (!server.isConnected || model.isOffline) return
        runCatching { server.forYou() }.getOrNull()?.let { forYou = model.songs(it); learning = it.isLearning }
        runCatching { server.rediscover() }.getOrNull()?.let { rediscover = model.songs(it) }
    }

    fun hide(song: SuggestedSong, wholeArtist: Boolean) {
        val track = song.track
        val artist = track.albumArtistName ?: track.artistNames ?: ""
        if (wholeArtist) {
            val same = { s: SuggestedSong -> (s.track.albumArtistName ?: s.track.artistNames ?: "") == artist }
            forYou = forYou.filterNot(same); rediscover = rediscover.filterNot(same)
        } else {
            forYou = forYou.filterNot { it.track.id == track.id }; rediscover = rediscover.filterNot { it.track.id == track.id }
        }
        scope.launch {
            runCatching {
                if (wholeArtist) server.hide("artist", artist, artist) else server.hide("track", track.id, "${track.name} · $artist")
            }
        }
    }

    LaunchedEffect(server.isConnected && !model.isOffline) { loadSuggestions() }

    val greeting = when (LocalTime.now().hour) {
        in 5..12 -> "Buongiorno"
        in 13..17 -> "Buon pomeriggio"
        else -> "Buonasera"
    }

    Page(greeting, actions = { SyncStatus(); DownloadsToolbarButton() }) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch { refreshing = true; model.syncInBackground(); loadSuggestions(); refreshing = false }
            },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                if (model.isOffline) {
                    Row(
                        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TileFill).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Filled.AirplanemodeActive, null, tint = Jade)
                        Column(Modifier.weight(1f)) {
                            Text("Sei offline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Ascolti la musica scaricata sul dispositivo.", style = MaterialTheme.typography.bodyMedium, color = Secondary)
                        }
                        TextButton(onClick = { navigator.push(Route.Downloads) }) { Text("Tutti", fontWeight = FontWeight.SemiBold) }
                    }
                    AlbumShelf("Sul dispositivo", downloaded, 160.dp)
                    if (downloaded.isEmpty()) {
                        EmptyState("Niente da ascoltare offline", Icons.Filled.WifiOff,
                            "Quando torni online, scarica album e playlist con il tasto Scarica: qui li ritrovi anche senza connessione.")
                    }
                } else {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ShortcutTile("Brani piaciuti", Icons.Filled.Favorite, Modifier.weight(1f)) { navigator.push(Route.Liked) }
                            ShortcutTile("Album", Icons.Filled.LibraryMusic, Modifier.weight(1f)) { navigator.push(Route.Albums) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ShortcutTile("Artisti", Icons.Filled.Mic, Modifier.weight(1f)) { navigator.push(Route.Artists) }
                            ShortcutTile("Casuale", Icons.Filled.Shuffle, Modifier.weight(1f)) {
                                scope.launch {
                                    val tracks = model.library?.dao?.randomTracks(200).orEmpty()
                                    if (tracks.isNotEmpty()) model.play(tracks)
                                }
                            }
                        }
                    }
                    if (server.isConnected) {
                        if (learning && forYou.isEmpty()) LearningCard()
                        SuggestionShelf("Per te", "Un mix nuovo ogni giorno", forYou, ::hide)
                    }
                    AlbumShelf("Ascoltati di recente", recentlyPlayed, 160.dp)
                    AlbumShelf("Aggiunti di recente", recentlyAdded, 130.dp)
                    if (server.isConnected) {
                        SuggestionShelf("Riscopri", "Brani che ami e non senti da un po'", rediscover, ::hide)
                    }
                }
                if (!model.isOffline && recentlyPlayed.isEmpty() && recentlyAdded.isEmpty()) {
                    EmptyState("La libreria si sta caricando", Icons.Outlined.HomeWork,
                        "Gli album compaiono qui appena finisce la prima sincronizzazione.")
                }
            }
        }
    }
}

/** Library: six tiles on top, then the albums grid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryHomeScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val albums by libraryFlow(initial = emptyList<Album>()) { it.dao.observeRecentlyAddedAlbums(40) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.jadeServer.refreshSummary() }

    Page("Libreria", actions = { SyncStatus() }) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { scope.launch { refreshing = true; model.syncInBackground(); model.jadeServer.refreshSummary(); refreshing = false } },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShortcutTile("Playlist", Icons.AutoMirrored.Filled.QueueMusic, Modifier.weight(1f)) { navigator.push(Route.Playlists) }
                        ShortcutTile("Brani piaciuti", Icons.Filled.Favorite, Modifier.weight(1f)) { navigator.push(Route.Liked) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShortcutTile("Artisti", Icons.Filled.Mic, Modifier.weight(1f)) { navigator.push(Route.Artists) }
                        ShortcutTile("Album", Icons.Filled.LibraryMusic, Modifier.weight(1f)) { navigator.push(Route.Albums) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShortcutTile("Scaricati", Icons.Filled.DownloadForOffline, Modifier.weight(1f)) { navigator.push(Route.Downloads) }
                        ShortcutTile("Richieste", Icons.Filled.Inbox, Modifier.weight(1f), badge = model.jadeServer.summary.needsYou) { navigator.push(Route.Requests) }
                    }
                }
                Text("Aggiunti di recente", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                AlbumGrid(albums)
            }
        }
    }
}

