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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.paluello.jade.BuildConfig
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.ServerAddress
import me.paluello.jade.core.logic.Format
import me.paluello.jade.data.SearchResults
import me.paluello.jade.ui.AppIconSection
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.FormSection
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LabeledRow
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.SectionHeader
import me.paluello.jade.ui.StatusDot
import me.paluello.jade.ui.TrackRow
import me.paluello.jade.ui.model
import me.paluello.jade.ui.server.JadeServerSection
import me.paluello.jade.ui.server.OnlineSearchButton

/** One field, results grouped by Artists, Albums, Songs. Searches the local library, so it works offline. */
@Composable
fun SearchScreen() {
    val navigator = LocalNavigator.current
    var text by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(SearchResults()) }
    var recent by remember { mutableStateOf(model.settings.recentSearches) }
    val connected = model.jadeServer.isConnected

    fun remember(term: String) {
        val clean = term.trim()
        if (clean.isEmpty()) return
        val list = listOf(clean) + recent.filter { !it.equals(clean, ignoreCase = true) }
        recent = list.take(8)
        model.settings.recentSearches = recent
    }

    LaunchedEffect(text) {
        delay(150)
        results = runCatching { model.library?.search(text) }.getOrNull() ?: SearchResults()
    }

    Page(tr("Ricerca")) { padding ->
        Column(Modifier.padding(padding)) {
            FilterField(text, { text = it }, tr("Artisti, album, brani, testi"), onSubmit = { remember(text) })
            LazyColumn(Modifier.fillMaxSize()) {
                if (text.isBlank()) {
                    if (recent.isNotEmpty()) {
                        item {
                            SectionHeader(tr("Ricerche recenti")) {
                                TextButton(onClick = { recent = emptyList(); model.settings.recentSearches = emptyList() }) { Text(tr("Cancella"), fontSize = 13.sp) }
                            }
                        }
                        items(recent) { term ->
                            Row(Modifier.fillMaxWidth().clickable { text = term }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.History, null, tint = Jade); Spacer(Modifier.width(12.dp)); Text(term)
                            }
                        }
                    }
                } else if (results.isEmpty) {
                    item {
                        EmptyState(
                            tr("Nessun risultato per “%s”", text), Icons.Filled.Search,
                            if (connected) tr("Non è nella tua libreria. Puoi cercarlo online e chiederlo a Jade-Server.")
                            else tr("Controlla come l'hai scritto, o prova con meno parole."),
                        ) {
                            if (connected) OnlineSearchButton(text) { remember(text) }
                        }
                    }
                } else {
                    if (connected) item { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { OnlineSearchButton(text) { remember(text) } } }
                    if (results.artists.isNotEmpty()) {
                        item { SectionHeader(tr("Artisti")) }
                        items(results.artists, key = { "ar" + it.id }) { a -> ArtistRow(a) { remember(text); navigator.push(Route.ArtistPage(a)) } }
                    }
                    if (results.albums.isNotEmpty()) {
                        item { SectionHeader(tr("Album")) }
                        items(results.albums, key = { "al" + it.id }) { album ->
                            Row(
                                Modifier.fillMaxWidth().clickable { remember(text); navigator.push(Route.AlbumPage(album)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Artwork(album.id, album.imageTag, Modifier.size(52.dp), cornerRadius = 6.dp, pixelSize = 120)
                                Column {
                                    Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(album.albumArtistName ?: "", style = MaterialTheme.typography.bodySmall, color = Secondary)
                                }
                            }
                        }
                    }
                    if (results.playlists.isNotEmpty()) {
                        item { SectionHeader(tr("Playlist")) }
                        items(results.playlists, key = { "pl" + it.id }) { p -> PlaylistRow(p) { remember(text); navigator.push(Route.PlaylistPage(p)) } }
                    }
                    if (results.tracks.isNotEmpty() || results.lyricMatches.isNotEmpty()) {
                        item { SectionHeader(tr("Brani")) }
                        items(results.tracks, key = { "tr" + it.id }) { TrackRow(it, listOf(it), showsCover = true) }
                        // Found inside the lyrics: the matching line instead of the artist, and a "Nel testo" tag.
                        items(results.lyricMatches, key = { "ly" + it.track.id }) { m ->
                            TrackRow(m.track, listOf(m.track), showsCover = true, subtitle = "“${m.line}”", tag = tr("Nel testo"))
                        }
                    }
                }
            }
        }
    }
}

/** Every setting lives here, not scattered across the other tabs. */
@Composable
fun AccountScreen() {
    val scope = rememberCoroutineScope()
    val downloads = model.downloads
    var confirmsDeleteDownloads by remember { mutableStateOf(false) }
    var confirmsSignOut by remember { mutableStateOf(false) }

    Page(tr("Account")) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            model.session?.let { session ->
                FormSection {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(56.dp).clip(CircleShape).background(Jade), contentAlignment = Alignment.Center) {
                            Text(session.userName.take(1).uppercase(), color = Color.Black, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            if (!model.isDemo) model.avatarUrl?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(session.userName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(ServerAddress.host(session.baseUrl), style = MaterialTheme.typography.bodySmall, color = Secondary)
                        }
                        StatusDot(!model.isOffline, tr("Online"), tr("Offline"))
                    }
                }
            }

            FormSection(tr("Libreria"), tr("La ricerca guarda anche dentro i testi delle canzoni, anche senza connessione.")) {
                FormButton(tr("Aggiorna libreria"), Icons.Filled.Refresh, enabled = !model.isSyncing) { model.syncInBackground(full = true) }
                if (model.isSyncing) SyncProgressRow()
                if (model.lyricsCount > 0) LabeledRow(tr("Testi sul dispositivo"), "${model.lyricsCount}")
            }

            FormSection(tr("Download"), tr("I brani scaricati si ascoltano anche senza connessione. Si scarica il file originale, nella qualità del server.")) {
                LabeledRow(tr("Spazio usato"), Format.bytes(downloads.downloadedBytes))
                if (downloads.activeCount > 0) LabeledRow(tr("In download"), "${downloads.activeCount}")
                if (downloads.failedCount > 0) FormButton(tr("Riprova i %s non riusciti", downloads.failedCount), Icons.Filled.Refresh) { downloads.retryFailed() }
                FormButton(tr("Elimina tutti i download"), Icons.Filled.Delete, destructive = true, enabled = downloads.states.isNotEmpty()) { confirmsDeleteDownloads = true }
            }

            JadeServerSection()

            AppIconSection()

            FormSection("Jade") { LabeledRow(tr("Versione"), BuildConfig.VERSION_NAME) }

            FormSection {
                FormButton(tr("Esci"), destructive = true) { confirmsSignOut = true }
            }
        }
    }

    if (confirmsDeleteDownloads) {
        AlertDialog(
            onDismissRequest = { confirmsDeleteDownloads = false },
            title = { Text(tr("Eliminare tutti i brani scaricati?")) },
            confirmButton = { TextButton(onClick = { confirmsDeleteDownloads = false; scope.launch { downloads.removeAll() } }) { Text(tr("Elimina"), color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmsDeleteDownloads = false }) { Text(tr("Annulla")) } },
        )
    }
    if (confirmsSignOut) {
        val done = downloads.doneCount
        AlertDialog(
            onDismissRequest = { confirmsSignOut = false },
            title = { Text(tr("Uscire da Jade?")) },
            text = {
                Text(
                    if (done > 0) tr("I %s brani scaricati (%s) verranno eliminati da questo telefono. Potrai riscaricarli dopo aver fatto di nuovo l'accesso.", done, Format.bytes(downloads.downloadedBytes))
                    else tr("La libreria locale viene cancellata; torna al prossimo accesso."),
                )
            },
            confirmButton = { TextButton(onClick = { confirmsSignOut = false; model.signOut() }) { Text(if (done > 0) tr("Esci ed elimina i download") else tr("Esci"), color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmsSignOut = false }) { Text(tr("Annulla")) } },
        )
    }
}

/** What the library sync is doing right now: the step, how far it is, and a bar. */
@Composable
fun SyncProgressRow() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(model.syncHeadline, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(model.syncDetail, style = MaterialTheme.typography.bodySmall, color = Secondary)
        val fraction = model.syncFraction
        if (fraction != null) LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth(), color = Jade)
        else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Jade)
        Text(tr("Puoi uscire dall'app: continua in sottofondo e, se si ferma, riprende da dove era arrivata."),
            style = MaterialTheme.typography.labelSmall, color = Secondary)
    }
}
