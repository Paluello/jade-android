package me.paluello.jade.ui.server

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.paluello.jade.AppModel
import me.paluello.jade.core.server.HiddenSuggestion
import me.paluello.jade.core.server.LibraryHealth
import me.paluello.jade.core.server.PlaysSummary
import me.paluello.jade.core.server.SuggestionList
import me.paluello.jade.core.server.SuggestionReason
import me.paluello.jade.core.server.jadeServerMessage
import me.paluello.jade.data.Track
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.FormSection
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LabeledRow
import me.paluello.jade.ui.Loading
import me.paluello.jade.ui.MenuItem
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.TileFill
import me.paluello.jade.ui.TrackActionItems
import me.paluello.jade.ui.model
import me.paluello.jade.ui.screens.SwipeToRemove
import kotlin.math.roundToInt

/** A suggested song as shown in the app: the song from the local library and why it was picked. */
data class SuggestedSong(val track: Track, val reason: SuggestionReason)

/** Matches suggestions to songs in the local library (songs not synced yet are left out). */
suspend fun AppModel.songs(list: SuggestionList): List<SuggestedSong> {
    val reasons = mutableMapOf<String, SuggestionReason>()
    list.tracks.forEach { reasons.putIfAbsent(it.trackId, it.because) }
    val tracks = runCatching { library?.tracks(list.tracks.map { it.trackId }) }.getOrNull().orEmpty()
    return tracks.mapNotNull { t -> reasons[t.id]?.let { SuggestedSong(t, it) } }
}

/** Home's "Per te" and "Riscopri": a row of songs with the reason under each. Tap plays the row from that song. */
@Composable
fun SuggestionShelf(title: String, subtitle: String, songs: List<SuggestedSong>, onHide: (SuggestedSong, Boolean) -> Unit) {
    if (songs.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Secondary)
            }
            OutlinedButton(onClick = { model.play(songs.map { it.track }) }) {
                Icon(Icons.Filled.PlayArrow, null, tint = Jade, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Riproduci", color = Jade, fontWeight = FontWeight.SemiBold)
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(songs, key = { _, s -> s.track.id }) { index, song ->
                SuggestionCard(song, onTap = { model.play(songs.map { it.track }, index) }, onHide = onHide)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionCard(song: SuggestedSong, onTap: () -> Unit, onHide: (SuggestedSong, Boolean) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val track = song.track
    Box {
        Column(Modifier.width(150.dp).combinedClickable(onClick = onTap, onLongClick = { menu = true }), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Artwork(track.albumId, null, Modifier.size(150.dp), cornerRadius = 10.dp, pixelSize = 320)
            Text(track.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (model.player.current?.id == track.id) Jade else Color.White)
            Text(track.artistLine ?: "", style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            song.reason.text?.let { Text(it, fontSize = 12.sp, color = Jade, maxLines = 2) }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            TrackActionItems(track, onDismiss = { menu = false })
            HorizontalDivider()
            MenuItem("Non mi interessa questo brano", Icons.Filled.ThumbDown) { menu = false; onHide(song, false) }
            val artist = track.albumArtistName ?: track.artistNames
            if (artist != null) MenuItem("Non suggerirmi più $artist", Icons.Filled.PersonOff) { menu = false; onHide(song, true) }
        }
    }
}

/** Shown in Home while Jade-Server doesn't know enough of your plays yet. */
@Composable
fun LearningCard() {
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TileFill).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.AutoAwesome, null, tint = Jade)
        Column {
            Text("Per te", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Jade sta imparando i tuoi gusti. Ascolta un po' di musica e qui compariranno i suggerimenti.", style = MaterialTheme.typography.bodyMedium, color = Secondary)
        }
    }
}

/** Account › Jade-Server › Suggerimenti: what the server has received and knows, and what you hid. */
@Composable
fun SuggestionSettingsScreen() {
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var summary by remember { mutableStateOf<PlaysSummary?>(null) }
    var health by remember { mutableStateOf<LibraryHealth?>(null) }
    var hidden by remember { mutableStateOf(emptyList<HiddenSuggestion>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var indexStarted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            summary = server.playsSummary()
            health = server.libraryHealth()
            hidden = server.hidden()
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
    }

    Page("Suggerimenti") { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                FormSection("I tuoi ascolti", "Contano gli ascolti di almeno 30 secondi e di metà brano (o 4 minuti). Restano sul tuo Jade-Server e non vengono mandati a nessuno.") {
                    val s = summary
                    if (s == null) Loading() else {
                        LabeledRow("Ascolti ricevuti", "${s.counted}")
                        LabeledRow("Nelle ultime 24 ore", "${s.countedLast24h}")
                        LabeledRow("Saltati", "${s.skipped}")
                    }
                }
            }
            item {
                FormSection("Salute della libreria", "I suggerimenti collegano gli artisti grazie agli ID MusicBrainz nei tag dei brani. Gli album arrivati da Jade-Server li hanno già; per gli altri puoi usare MusicBrainz Picard. La libreria viene riletta ogni 6 ore.") {
                    val h = health
                    if (h == null) Loading() else {
                        LabeledRow("Brani collegati a MusicBrainz", "${(h.linkedShare * 100).roundToInt()}%")
                        LabeledRow("Brani nella libreria", "${h.tracks}")
                        LabeledRow("Artisti conosciuti", "${h.artists.profiled} su ${h.artists.total}")
                        if (h.indexing || indexStarted) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Sync, null, tint = Secondary); Spacer(Modifier.width(10.dp)); Text("Sto rileggendo la libreria…", color = Secondary)
                            }
                        } else if (server.link?.user?.isAdmin == true) {
                            FormButton("Rileggi la libreria adesso", Icons.Filled.Sync) {
                                scope.launch {
                                    try { server.indexLibrary(); indexStarted = true } catch (e: Exception) { error = e.jadeServerMessage }
                                }
                            }
                        }
                    }
                }
            }
            val albums = health?.unlinkedAlbums.orEmpty()
            if (albums.isNotEmpty()) item {
                FormSection("Album senza ID MusicBrainz") {
                    albums.forEach { a ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(a.album.ifEmpty { "Senza album" })
                            Text("${a.albumArtist} · ${a.tracks} brani", style = MaterialTheme.typography.bodySmall, color = Secondary)
                        }
                    }
                }
            }
            item {
                FormSection("Non mi interessano", if (hidden.isNotEmpty()) "Scorri verso sinistra per farli tornare nei suggerimenti." else null) {
                    if (hidden.isEmpty()) {
                        Text("Niente. Nei suggerimenti tieni premuto un brano e scegli \"Non mi interessa\".", color = Secondary, modifier = Modifier.padding(16.dp))
                    }
                    hidden.forEach { item ->
                        androidx.compose.runtime.key(item.id) {
                            SwipeToRemove("Mostra di nuovo", onRemove = {
                                scope.launch {
                                    try { server.unhide(item); hidden = hidden - item } catch (e: Exception) { error = e.jadeServerMessage }
                                }
                            }) {
                                Column(Modifier.fillMaxWidth().background(Color(0xFF1C1C1E)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(item.label.ifEmpty { item.key })
                                    Text(kindName(item.kind), style = MaterialTheme.typography.bodySmall, color = Secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    error?.let {
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Jade-Server") },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("Ok") } },
        )
    }
}

private fun kindName(kind: String) = when (kind) {
    "artist" -> "Artista"
    "album" -> "Album"
    else -> "Brano"
}
