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
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.i18n.trKey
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

/** Shown in Home while Jade-Server doesn't know enough of your plays yet. */
@Composable
fun LearningCard() {
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(TileFill).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.AutoAwesome, null, tint = Jade)
        Column {
            Text(tr("Per te"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(tr("Jade sta imparando i tuoi gusti. Ascolta un po' di musica e qui compariranno i suggerimenti."), style = MaterialTheme.typography.bodyMedium, color = Secondary)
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

    Page(tr("Suggerimenti")) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                FormSection(tr("I tuoi ascolti"), tr("Contano gli ascolti di almeno 30 secondi e di metà brano (o 4 minuti). Restano sul tuo Jade-Server e non vengono mandati a nessuno.")) {
                    val s = summary
                    if (s == null) Loading() else {
                        LabeledRow(tr("Ascolti ricevuti"), "${s.counted}")
                        LabeledRow(tr("Nelle ultime 24 ore"), "${s.countedLast24h}")
                        LabeledRow(tr("Saltati"), "${s.skipped}")
                    }
                }
            }
            item {
                FormSection(tr("Salute della libreria"), tr("I suggerimenti collegano gli artisti grazie agli ID MusicBrainz nei tag dei brani. Gli album arrivati da Jade-Server li hanno già; per gli altri puoi usare MusicBrainz Picard. La libreria viene riletta ogni 6 ore.")) {
                    val h = health
                    if (h == null) Loading() else {
                        LabeledRow(tr("Brani collegati a MusicBrainz"), "${(h.linkedShare * 100).roundToInt()}%")
                        LabeledRow(tr("Brani nella libreria"), "${h.tracks}")
                        LabeledRow(tr("Artisti conosciuti"), tr("%s su %s", h.artists.profiled, h.artists.total))
                        if (h.indexing || indexStarted) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Sync, null, tint = Secondary); Spacer(Modifier.width(10.dp)); Text(tr("Sto rileggendo la libreria…"), color = Secondary)
                            }
                        } else if (server.link?.user?.isAdmin == true) {
                            FormButton(tr("Rileggi la libreria adesso"), Icons.Filled.Sync) {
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
                FormSection(tr("Album senza ID MusicBrainz")) {
                    albums.forEach { a ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(a.album.ifEmpty { tr("Senza album") })
                            Text(tr("%s · %s brani", a.albumArtist, a.tracks), style = MaterialTheme.typography.bodySmall, color = Secondary)
                        }
                    }
                }
            }
            item {
                FormSection(tr("Non mi interessano"), if (hidden.isNotEmpty()) tr("Scorri verso sinistra per farli tornare nei suggerimenti.") else null) {
                    if (hidden.isEmpty()) {
                        Text(tr("Niente. Nei suggerimenti tieni premuto un brano e scegli \"Non mi interessa\"."), color = Secondary, modifier = Modifier.padding(16.dp))
                    }
                    hidden.forEach { item ->
                        androidx.compose.runtime.key(item.id) {
                            SwipeToRemove(tr("Mostra di nuovo"), onRemove = {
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
            confirmButton = { TextButton(onClick = { error = null }) { Text(tr("Ok")) } },
        )
    }
}

private fun kindName(kind: String) = when (kind) {
    "artist" -> tr("Artista")
    "album" -> trKey("one.album", "Album")
    else -> tr("Brano")
}
