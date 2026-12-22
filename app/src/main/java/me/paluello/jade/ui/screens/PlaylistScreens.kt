package me.paluello.jade.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.data.Download
import me.paluello.jade.data.DownloadQueueItem
import me.paluello.jade.data.Playlist
import me.paluello.jade.data.Track
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.CollectionMoreButton
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.DownloadButton
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.PlayButtons
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.SectionHeader
import me.paluello.jade.ui.TrackRow
import me.paluello.jade.ui.libraryFlow
import me.paluello.jade.ui.model

@Composable
fun PlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Artwork(playlist.id, playlist.imageTag, Modifier.size(52.dp), cornerRadius = 6.dp, pixelSize = 120)
        Column {
            Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Format.songs(playlist.trackCount), style = MaterialTheme.typography.bodySmall, color = Secondary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val playlists by libraryFlow(initial = emptyList<Playlist>()) { it.dao.observePlaylists() }
    var refreshing by remember { mutableStateOf(false) }
    Page(tr("Playlist")) { padding ->
        PullToRefreshBox(refreshing, onRefresh = { scope.launch { refreshing = true; model.syncInBackground(); refreshing = false } }, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (playlists.isEmpty()) item {
                    EmptyState(tr("Nessuna playlist"), Icons.AutoMirrored.Filled.QueueMusic, tr("Le playlist che crei in Jellyfin compaiono qui dopo la sincronizzazione."))
                }
                items(playlists, key = { it.id }) { p -> PlaylistRow(p) { navigator.push(Route.PlaylistPage(p)) } }
            }
        }
    }
}

@Composable
fun PlaylistDetailScreen(playlist: Playlist) {
    val tracks by libraryFlow(playlist.id, initial = emptyList<Track>()) { it.dao.observeTracksOfPlaylist(playlist.id) }
    Page("", actions = { DownloadButton(tracks); CollectionMoreButton(tracks) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Artwork(playlist.id, playlist.imageTag, Modifier.widthIn(max = 260.dp).fillMaxWidth(), cornerRadius = 12.dp, pixelSize = 800)
                    Text(playlist.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    if (tracks.isNotEmpty()) {
                        Text("${Format.songs(tracks.size)} · ${Format.totalMinutes(tracks.map { it.durationSeconds })}", style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                    PlayButtons(tracks)
                }
            }
            // A song can appear twice in a playlist, so rows are keyed by position.
            itemsIndexed(tracks) { offset, track -> TrackRow(track, tracks, showsCover = true) { model.play(tracks, offset) } }
        }
    }
}

/** Songs kept on the device: what plays with no connection. */
@Composable
fun DownloadsScreen() {
    val tracks by libraryFlow(initial = emptyList<Track>()) { it.dao.observeDownloadedTracks() }
    val downloads = model.downloads
    Page(tr("Scaricati")) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (downloads.activeCount > 0) item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Downloading, null, tint = Jade); Spacer(Modifier.width(12.dp)); Text(tr("%s in download", downloads.activeCount))
                }
            }
            if (downloads.failedCount > 0) item {
                FormButton(tr("%s non riusciti, riprova", downloads.failedCount), Icons.Filled.Refresh) { downloads.retryFailed() }
            }
            if (tracks.isNotEmpty()) item { PlayButtons(tracks, Modifier.padding(16.dp)) }
            if (tracks.isEmpty() && downloads.activeCount == 0) item {
                EmptyState(tr("Niente di scaricato"), Icons.Outlined.ArrowCircleDown, tr("Scarica album, playlist o singoli brani per ascoltarli senza connessione."))
            }
            items(tracks, key = { it.id }) { TrackRow(it, tracks, showsCover = true) }
        }
    }
}

/** Download progress: what is coming down now, what waits, what failed. Finished songs are in Scaricati. */
@Composable
fun DownloadQueueScreen() {
    val navigator = LocalNavigator.current
    val items by libraryFlow(initial = emptyList<DownloadQueueItem>()) { it.dao.observeDownloadQueue() }
    val downloads = model.downloads
    val queued = items.filter { it.download.state == Download.QUEUED }
    val failed = items.filter { it.download.state == Download.FAILED }
    Page(tr("Download")) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (queued.isEmpty()) tr("Nessun download in corso") else tr("%s da scaricare", queued.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(Format.bytes(downloads.downloadedBytes), color = Secondary)
                    }
                    if (queued.isNotEmpty()) {
                        LinearProgressIndicator(progress = { downloads.overallProgress.toFloat() }, modifier = Modifier.fillMaxWidth())
                        if (model.isOffline) Text(tr("In pausa: riprende da solo quando torni online"), style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                }
                FormButton(tr("Scaricati (%s)", downloads.doneCount), Icons.Filled.DownloadForOffline) { navigator.push(Route.Downloads) }
            }
            if (queued.isNotEmpty()) {
                item { SectionHeader(tr("In corso")) }
                items(queued, key = { "q" + it.track.id }) { item ->
                    SwipeToRemove(onRemove = { downloads.remove(listOf(item.track)) }) {
                        DownloadQueueRow(item.track, downloads.progress[item.track.id])
                    }
                }
            }
            if (failed.isNotEmpty()) {
                item { SectionHeader(tr("Non riusciti")) { TextButton(onClick = { downloads.retryFailed() }) { Text(tr("Riprova tutti"), fontSize = 13.sp) } } }
                items(failed, key = { "f" + it.track.id }) { item ->
                    SwipeToRemove(onRemove = { downloads.remove(listOf(item.track)) }) {
                        DownloadQueueRow(item.track, null, item.download.error)
                    }
                }
            }
        }
    }
}

/** Swipe left to remove (cancel a download, hide a suggestion…). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToRemove(label: String = tr("Rimuovi"), background: Color = Color.Black, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        if (it == SwipeToDismissBoxValue.EndToStart) onRemove()
        false
    })
    SwipeToDismissBox(
        state, enableDismissFromStartToEnd = false,
        backgroundContent = {
            val active = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Row(
                Modifier.fillMaxSize().background(if (active) Danger else Color.Transparent).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active) Text(label, color = Color.White)
            }
        },
    ) {
        Box(Modifier.fillMaxWidth().background(background)) { content() }
    }
}

@Composable
fun DownloadQueueRow(track: Track, progress: Double?, error: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Artwork(track.albumId, null, Modifier.size(44.dp), cornerRadius = 4.dp, pixelSize = 120)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                error != null -> Text(error, color = Danger, fontSize = 12.sp, maxLines = 1)
                progress != null -> LinearProgressIndicator(progress = { progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                else -> Text(track.artistLine ?: tr("In attesa"), color = Secondary, fontSize = 12.sp, maxLines = 1)
            }
        }
        if (progress != null && error == null) Text("${(progress * 100).toInt()}%", color = Secondary, fontSize = 12.sp)
    }
}
