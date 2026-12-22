package me.paluello.jade.ui.server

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.ServerAddress
import me.paluello.jade.core.logic.Format
import me.paluello.jade.core.server.CatalogAlbum
import me.paluello.jade.core.server.CatalogAlbumDetail
import me.paluello.jade.core.server.CatalogArtist
import me.paluello.jade.core.server.CatalogSong
import me.paluello.jade.core.server.CatalogTrack
import me.paluello.jade.core.server.JadeServerError
import me.paluello.jade.core.server.JadeServerLink
import me.paluello.jade.core.server.OwnedAlbum
import me.paluello.jade.core.server.jadeServerMessage
import me.paluello.jade.server.JadeServerModel
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.FormSection
import me.paluello.jade.ui.HighlightCard
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LabeledRow
import me.paluello.jade.ui.Loading
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.MenuItem
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Pill
import me.paluello.jade.ui.RemoteCover
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.SectionHeader
import me.paluello.jade.ui.StatusDot
import me.paluello.jade.ui.StatusGreen
import me.paluello.jade.ui.TileFill
import me.paluello.jade.ui.model

val responsibleUse: String get() = tr("Richiedi solo musica che hai il diritto di avere, come album che hai comprato o con licenza libera. Da dove arriva la decide il tuo Jade-Server, e chi lo gestisce ne è responsabile.")

/** The big yellow "Cerca online" card: in Search, above the library results and when there are none. */
@Composable
fun OnlineSearchButton(query: String, onOpen: () -> Unit = {}) {
    val navigator = LocalNavigator.current
    HighlightCard(onClick = { onOpen(); navigator.push(Route.OnlineSearch(query)) }) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Jade), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Language, null, tint = Color.Black)
        }
        Column(Modifier.weight(1f)) {
            Text(tr("Cerca online"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(tr("Artisti, album e brani da richiedere"), style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Secondary)
    }
}

/** "Richiedi", "Richiesto" or "In libreria" next to an album from the catalog. */
@Composable
fun RequestBadge(inLibrary: Boolean, isRequested: Boolean, isSending: Boolean, request: () -> Unit) {
    when {
        inLibrary -> Pill(tr("In libreria"), Secondary, TileFill)
        isRequested -> Pill(tr("Richiesto"), Jade, Jade.copy(alpha = 0.15f))
        isSending -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else -> Button(onClick = request, colors = ButtonDefaults.buttonColors(containerColor = Jade, contentColor = Color.Black),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp), modifier = Modifier.padding(0.dp)) {
            Text(tr("Richiedi"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CatalogRow(onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

/** Results from MusicBrainz for a search that found nothing (or not enough) in the library. */
@Composable
fun OnlineSearchScreen(query: String) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var albums by remember { mutableStateOf(emptyList<CatalogAlbum>()) }
    var artists by remember { mutableStateOf(emptyList<CatalogArtist>()) }
    var songs by remember { mutableStateOf(emptyList<CatalogSong>()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(setOf<String>()) }
    var requested by remember { mutableStateOf(setOf<String>()) }
    // Albums the server said are already in the library when asked for.
    var owned by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(query) {
        isLoading = true
        try {
            artists = runCatching { server.perform { it.searchArtists(query) } }.getOrDefault(emptyList()).take(4)
            albums = server.perform { it.searchAlbums(query) }
            isLoading = false
            songs = runCatching { server.perform { it.searchSongs(query) } }.getOrDefault(emptyList())
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
        isLoading = false
    }

    fun request(album: CatalogAlbum) = scope.launch {
        sending = sending + album.id
        try {
            server.perform { it.requestAlbum(album.id, null) }
            requested = requested + album.id
            server.refreshSummary()
        } catch (e: JadeServerError.AlreadyInLibrary) {
            // The server found it under another name: no download. "Richiedi comunque" is in the album page.
            owned = owned + album.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The badge goes back to "Richiedi" and the person can try again.
        }
        sending = sending - album.id
    }

    Page(tr("Online")) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            when {
                isLoading -> item { Loading() }
                error != null -> item { EmptyState(tr("Ricerca non riuscita"), Icons.Filled.Error, error) }
                albums.isEmpty() && artists.isEmpty() && songs.isEmpty() -> item { EmptyState(tr("Nessun risultato per “%s”", query), Icons.Filled.Search) }
                else -> {
                    if (artists.isNotEmpty()) {
                        item { SectionHeader(tr("Artisti")) }
                        items(artists, key = { "a" + it.id }) { artist ->
                            CatalogRow({ navigator.push(Route.CatalogArtistPage(artist.id, artist.name)) }) {
                                RemoteCover(artist.imageUrl, artist.id, Modifier.size(44.dp), cornerRadius = 22.dp)
                                Column {
                                    Text(artist.name)
                                    listOfNotNull(artist.disambiguation, artist.country).firstOrNull()?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    if (songs.isNotEmpty()) {
                        item { SectionHeader(tr("Brani")) }
                        items(songs.take(6), key = { "s" + it.id }) { song ->
                            CatalogRow({ navigator.push(Route.CatalogAlbumPage(song.album.id, song.album.title)) }) {
                                RemoteCover(song.album.coverUrl, song.album.id, Modifier.size(44.dp), cornerRadius = 6.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${song.artist} · ${song.album.title}", style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (song.album.inLibrary == true) Icon(Icons.Filled.CheckCircle, tr("Album in libreria"), tint = Jade)
                                else if (song.album.isRequested) Icon(Icons.Filled.Schedule, tr("Album richiesto"), tint = Jade)
                            }
                        }
                    }
                    if (albums.isNotEmpty()) {
                        item { SectionHeader(tr("Album")) }
                        items(albums, key = { "l" + it.id }) { album ->
                            CatalogRow({ navigator.push(Route.CatalogAlbumPage(album.id, album.title)) }) {
                                RemoteCover(album.coverUrl, album.id, Modifier.size(56.dp), cornerRadius = 6.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(album.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(album.artist, album.year?.toString(), album.kind).filter { it.isNotEmpty() }.joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                RequestBadge(album.inLibrary == true || album.id in owned, album.isRequested || album.id in requested, album.id in sending) { request(album) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackList(tracks: List<CatalogTrack>) {
    tracks.forEach { track ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${track.position}", color = Secondary, textAlign = TextAlign.End, modifier = Modifier.width(24.dp))
            Spacer(Modifier.width(12.dp))
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(Format.duration(track.durationSeconds), color = Secondary)
        }
    }
}

/** An album from the catalog: editions, track list, and the button to request it. */
@Composable
fun OnlineAlbumScreen(route: Route.CatalogAlbumPage) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var album by remember { mutableStateOf<CatalogAlbumDetail?>(null) }
    var editionId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var isSending by remember { mutableStateOf(false) }
    var sentRequestId by remember { mutableStateOf<Int?>(null) }
    var editionMenu by remember { mutableStateOf(false) }
    var owned by remember { mutableStateOf<OwnedAlbum?>(null) }
    var confirmsForce by remember { mutableStateOf(false) }

    fun request(a: CatalogAlbumDetail, chosen: String?, force: Boolean = false) = scope.launch {
        isSending = true
        try {
            sentRequestId = server.perform { it.requestAlbum(a.id, chosen, force) }.request.id
            error = null
            server.refreshSummary()
        } catch (e: JadeServerError.AlreadyInLibrary) {
            owned = e.album
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
        isSending = false
    }

    LaunchedEffect(route.id) {
        try { album = server.perform { it.album(route.id) } } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.jadeServerMessage }
    }

    Page(route.title) { padding ->
        val a = album
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (a == null) {
                item { if (error != null) EmptyState(tr("Album non disponibile"), Icons.Filled.Error, error) else Loading() }
                return@LazyColumn
            }
            val edition = a.editions.firstOrNull { it.id == editionId } ?: a.defaultEdition
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RemoteCover(a.coverUrl, a.id, Modifier.size(120.dp), cornerRadius = 10.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(a.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(a.artist)
                        a.year?.let { Text("$it", style = MaterialTheme.typography.bodySmall, color = Secondary) }
                    }
                }
            }
            item {
                FormSection {
                    val requestId = sentRequestId ?: a.requestId
                    val found = owned
                    when {
                        requestId != null -> FormButton(tr("Richiesto: vedi lo stato"), Icons.Filled.Schedule) { navigator.push(Route.RequestPage(requestId)) }
                        a.inLibrary == true || found != null -> {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CheckCircle, null, tint = Secondary); Spacer(Modifier.width(10.dp)); Text(tr("È già nella tua libreria"), color = Secondary)
                                }
                                if (found != null && (found.name != a.title || found.artist != a.artist)) {
                                    Text(tr("Come «%s» di %s", found.name, found.artist), style = MaterialTheme.typography.bodySmall, color = Secondary, modifier = Modifier.padding(start = 34.dp))
                                }
                            }
                            FormButton(tr("Richiedi comunque…"), Icons.Filled.AddCircle, enabled = !isSending && edition != null) { confirmsForce = true }
                        }
                        else -> FormButton(tr("Richiedi questo album"), Icons.Filled.AddCircle, enabled = !isSending && edition != null, trailing = {
                            if (isSending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        }) { request(a, edition?.id) }
                    }
                    error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                }
            }
            if (a.editions.size > 1) item {
                FormSection(footer = tr("Di solito va bene quella proposta: è l'edizione più diffusa.")) {
                    Box {
                        LabeledRow(tr("Edizione"), edition?.summary, Modifier.clickable { editionMenu = true })
                        DropdownMenu(expanded = editionMenu, onDismissRequest = { editionMenu = false }) {
                            a.editions.forEach { e ->
                                MenuItem(e.summary, if (e.id == edition?.id) Icons.Filled.Check else null) { editionId = e.id; editionMenu = false }
                            }
                        }
                    }
                }
            }
            if (edition != null) item {
                SectionHeader(tr("Brani"))
                TrackList(edition.tracks)
            }
        }
    }

    val current = album
    if (confirmsForce && current != null) {
        AlertDialog(
            onDismissRequest = { confirmsForce = false },
            title = { Text(tr("Ce l'hai già. Richiederlo comunque?")) },
            text = { Text(tr("Avrai due copie dello stesso album. Ha senso solo se vuoi un'altra edizione; i doppioni li trovi poi in Account › Jade-Server › Controllo libreria.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmsForce = false
                    val chosen = (current.editions.firstOrNull { it.id == editionId } ?: current.defaultEdition)?.id
                    request(current, chosen, force = true)
                }) { Text(tr("Richiedi comunque")) }
            },
            dismissButton = { TextButton(onClick = { confirmsForce = false }) { Text(tr("Annulla")) } },
        )
    }
}

/** An artist from the catalog: their albums, studio albums first, and a button to request them all. */
@Composable
fun OnlineArtistScreen(route: Route.CatalogArtistPage) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var albums by remember { mutableStateOf(emptyList<CatalogAlbum>()) }
    var photo by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmsAll by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var requested by remember { mutableStateOf(setOf<String>()) }
    // Albums the server found in the library when asked for (under another name, say).
    var owned by remember { mutableStateOf(setOf<String>()) }
    var notice by remember { mutableStateOf<String?>(null) }

    // Studio albums (no Live, Compilation...) not in the library and not requested yet.
    val missing = albums.filter {
        it.type == "Album" && it.secondaryTypes.isNullOrEmpty() && it.inLibrary != true && it.id !in owned && !it.isRequested && it.id !in requested
    }

    LaunchedEffect(route.id) {
        try {
            val detail = server.perform { it.artist(route.id) }
            albums = detail.albums
            photo = detail.imageUrl
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
        isLoading = false
    }

    fun requestAll() = scope.launch {
        val list = missing
        error = null
        notice = null
        progress = 0 to list.size
        var failed = 0
        var skipped = 0
        list.forEachIndexed { index, album ->
            try {
                server.perform { it.requestAlbum(album.id, null) }
                requested = requested + album.id
            } catch (e: JadeServerError.AlreadyInLibrary) {
                skipped++
                owned = owned + album.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
            progress = (index + 1) to list.size
        }
        progress = null
        if (skipped > 0) notice = tr("%s li avevi già e li ho saltati.", skipped)
        if (failed > 0) error = tr("%s album non sono stati richiesti. Riprova tra poco.", failed)
        server.refreshSummary()
    }

    Page(route.name) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (isLoading) item { Loading() }
            else if (error != null && albums.isEmpty()) item { EmptyState(tr("Artista non disponibile"), Icons.Filled.Error, error) }
            if (!isLoading && albums.isNotEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RemoteCover(photo, route.id, Modifier.size(140.dp), cornerRadius = 70.dp)
                        Text(route.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        val ownedCount = albums.count { it.inLibrary == true || it.id in owned }
                        if (ownedCount > 0) Text(tr("Ne hai già %s in libreria", ownedCount), style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                }
                item {
                    val p = progress
                    FormSection(footer = if (p == null && missing.isNotEmpty()) tr("%s album in studio che non hai. Live e raccolte li puoi chiedere uno per uno.", missing.size) else null) {
                        when {
                            p != null -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("Richiedo %s di %s…", p.first, p.second), modifier = Modifier.weight(1f)); CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                            missing.isEmpty() -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CheckCircle, null, tint = Secondary); Spacer(Modifier.width(10.dp)); Text(tr("Hai già (o hai chiesto) tutti gli album in studio"), color = Secondary)
                            }
                            else -> FormButton(tr("Richiedi tutta la discografia"), Icons.Filled.LibraryAdd) { confirmsAll = true }
                        }
                        notice?.let { Text(it, color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                        error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    }
                }
            }
            items(albums, key = { it.id }) { album ->
                CatalogRow({ navigator.push(Route.CatalogAlbumPage(album.id, album.title)) }) {
                    RemoteCover(album.coverUrl, album.id, Modifier.size(56.dp), cornerRadius = 6.dp)
                    Column(Modifier.weight(1f)) {
                        Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(album.year?.toString(), album.kind).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                    if (album.inLibrary == true || album.id in owned) Icon(Icons.Filled.CheckCircle, tr("In libreria"), tint = Jade)
                    else if (album.isRequested || album.id in requested) Icon(Icons.Filled.Schedule, tr("Richiesto"), tint = Jade)
                }
            }
        }
    }

    if (confirmsAll) {
        AlertDialog(
            onDismissRequest = { confirmsAll = false },
            title = { Text(tr("Richiedere %s album di %s?", missing.size, route.name)) },
            text = { Text(tr("Jade-Server li scarica due alla volta. Ognuno arriva in Richieste da controllare.")) },
            confirmButton = { TextButton(onClick = { confirmsAll = false; requestAll() }) { Text(tr("Richiedi tutti")) } },
            dismissButton = { TextButton(onClick = { confirmsAll = false }) { Text(tr("Annulla")) } },
        )
    }
}

/** Account › Jade-Server: finds the server by itself, connects with one tap, or takes an address. */
@Composable
fun JadeServerSection() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var address by remember { mutableStateOf("") }
    var showsAddressField by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmsDisconnect by remember { mutableStateOf(false) }
    var responsibleUseSeen by remember { mutableStateOf(model.settings.responsibleUseSeen) }

    LaunchedEffect(Unit) {
        if (!server.isConnected && server.discovery == JadeServerModel.Discovery.Idle) server.discover()
        if (server.isConnected) server.refreshHealth()
    }

    fun connect(action: suspend () -> Unit) = scope.launch {
        isConnecting = true
        error = null
        try { action() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.jadeServerMessage }
        isConnecting = false
    }

    val link = server.link
    FormSection(
        "Jade-Server",
        if (server.isConnected) responsibleUse
        else tr("Jade-Server è facoltativo: aggiunge la ricerca online e le richieste di album. Si installa accanto a Jellyfin, e l'accesso è lo stesso di Jellyfin."),
    ) {
        if (link != null) {
            Connected(link, onSuggestions = { navigator.push(Route.Suggestions) }, onCheckup = { navigator.push(Route.Checkup) }, onDisconnect = { confirmsDisconnect = true })
        } else {
            when (val d = server.discovery) {
                JadeServerModel.Discovery.Idle, JadeServerModel.Discovery.Searching -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Cerco Jade-Server…"), color = Secondary, modifier = Modifier.weight(1f)); CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                is JadeServerModel.Discovery.Found -> {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, null, tint = StatusGreen); Spacer(Modifier.width(8.dp)); Text(tr("Jade-Server trovato"), color = StatusGreen)
                        }
                        Text(ServerAddress.host(d.url), style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                    FormButton(tr("Collega"), enabled = !isConnecting, trailing = { if (isConnecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }) {
                        connect { server.connectTo(d.url) }
                    }
                }
                JadeServerModel.Discovery.NotFound -> {
                    Text(tr("Non ho trovato Jade-Server accanto a Jellyfin."), color = Secondary, modifier = Modifier.padding(16.dp))
                    FormButton(tr("Cerca di nuovo"), Icons.Filled.Refresh) { scope.launch { server.discover() } }
                }
            }
            if (showsAddressField || server.discovery == JadeServerModel.Discovery.NotFound) {
                OutlinedTextField(
                    value = address, onValueChange = { address = it },
                    placeholder = { Text(tr("Indirizzo, per esempio 192.168.1.10:8484")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                )
                FormButton(tr("Collega a questo indirizzo"), enabled = address.isNotBlank() && !isConnecting, trailing = {
                    if (isConnecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }) { val typed = address; connect { server.connect(typed) } }
            } else {
                FormButton(tr("Inserisci l'indirizzo a mano")) { showsAddressField = true }
            }
            error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }
    }

    if (server.isConnected && !responsibleUseSeen && !model.isDemo) {
        AlertDialog(
            onDismissRequest = { responsibleUseSeen = true; model.settings.responsibleUseSeen = true },
            title = { Text(tr("Prima di richiedere")) },
            text = { Text(responsibleUse) },
            confirmButton = { TextButton(onClick = { responsibleUseSeen = true; model.settings.responsibleUseSeen = true }) { Text(tr("Ho capito")) } },
        )
    }
    if (confirmsDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmsDisconnect = false },
            title = { Text(tr("Scollegare Jade-Server?")) },
            text = { Text(tr("Le richieste restano sul server; puoi ricollegarti quando vuoi.")) },
            confirmButton = { TextButton(onClick = { confirmsDisconnect = false; server.disconnect() }) { Text(tr("Scollega"), color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmsDisconnect = false }) { Text(tr("Annulla")) } },
        )
    }
}

@Composable
private fun Connected(link: JadeServerLink, onSuggestions: () -> Unit, onCheckup: () -> Unit, onDisconnect: () -> Unit) {
    val health = model.jadeServer.health
    LabeledRow(tr("Collegato a"), ServerAddress.host(link.baseUrl))
    if (health != null) {
        LabeledRow(tr("Versione"), health.version)
        LabeledRow("Jellyfin") { StatusDot(health.jellyfinOk) }
        val sources = health.sources
        if (sources != null) {
            if (sources.isEmpty()) LabeledRow(tr("Sorgenti")) { StatusDot(false) }
            sources.forEach { s -> LabeledRow(s.name) { StatusDot(s.ok) } }
        } else {
            LabeledRow(tr("Sorgente")) { StatusDot(health.slskdOk) }
        }
    } else {
        LabeledRow(tr("Server")) { StatusDot(false) }
    }
    FormButton(tr("Suggerimenti"), Icons.Filled.Storage, onClick = onSuggestions)
    if (link.user.isAdmin) FormButton(tr("Controllo libreria"), Icons.Filled.HealthAndSafety, onClick = onCheckup)
    FormButton(tr("Scollega"), destructive = true, onClick = onDisconnect)
}
