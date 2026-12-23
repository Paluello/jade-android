package me.paluello.jade.ui.server

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.core.server.AlbumRequest
import me.paluello.jade.core.server.DuplicateAlbum
import me.paluello.jade.core.server.DuplicateCopy
import me.paluello.jade.core.server.LibraryCheckup
import me.paluello.jade.core.server.TrashItem
import me.paluello.jade.core.server.jadeServerMessage
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.FormSection
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.Loading
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model

/** A row inside a FormSection that opens another page: a title, a grey line, and the arrow. */
@Composable
private fun LinkRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Secondary)
    }
}

private fun date(text: String?) = text?.let { AlbumRequest.parseDate(it) }

/**
 * Account › Jade-Server › Controllo libreria: albums in the library more than once, Jade imports that
 * lost songs, requests stuck for a day. Only administrators see it. Nothing moves without a confirmation,
 * and what moves goes to the server's trash, from where it can come back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryCheckupScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var report by remember { mutableStateOf<LibraryCheckup?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var indexStarted by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            val loaded = server.libraryCheckup()
            report = loaded
            error = null
            if (!loaded.indexing) indexStarted = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
    }

    LaunchedEffect(Unit) { load() }

    Page(tr("Controllo libreria")) { padding ->
        PullToRefreshBox(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                val r = report
                when {
                    r != null -> {
                        item {
                            val footer = when {
                                !r.pathsKnown -> tr("Il server non conosce ancora le cartelle degli album: rileggi la libreria e torna qui tra qualche minuto.")
                                date(r.indexedAt) != null -> tr("Libreria letta %s. Viene riletta da sola ogni 6 ore.", RequestText.relative(date(r.indexedAt)))
                                else -> null
                            }
                            FormSection(footer = footer) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (r.problemCount == 0) {
                                        Icon(Icons.Filled.Verified, null, tint = Jade); Text(tr("Nessun problema trovato"), color = Jade)
                                    } else {
                                        Icon(Icons.Filled.Error, null, tint = StatusOrange)
                                        Text(if (r.problemCount == 1) tr("1 cosa da sistemare") else tr("%s cose da sistemare", r.problemCount), color = StatusOrange)
                                    }
                                }
                                if (r.indexing || indexStarted) {
                                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(Icons.Filled.Sync, null, tint = Secondary); Text(tr("Sto rileggendo la libreria…"), color = Secondary)
                                    }
                                } else {
                                    FormButton(tr("Rileggi la libreria adesso"), Icons.Filled.Sync) {
                                        scope.launch {
                                            try { server.indexLibrary(); indexStarted = true } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.jadeServerMessage }
                                        }
                                    }
                                }
                            }
                        }
                        if (r.duplicates.isNotEmpty()) item {
                            FormSection(tr("Album doppi (%s)", r.duplicates.size), tr("Lo stesso album in più cartelle. Apri un album per scegliere quale copia tenere.")) {
                                r.duplicates.forEach { group ->
                                    LinkRow(group.title, tr("%s · %s copie", group.artist, group.copies.size)) { navigator.push(Route.DuplicatePage(group, r.trashDays)) }
                                }
                            }
                        }
                        if (r.damaged.isNotEmpty()) item {
                            FormSection(tr("Album rovinati"), tr("Album arrivati da Jade-Server a cui mancano brani, o spostati fuori dalla libreria.")) {
                                r.damaged.forEach { album ->
                                    val detail = if (album.kind == "missing") tr("%s · la cartella non c'è più", album.artist) else tr("%s · %s brani su %s", album.artist, album.found, album.expected)
                                    LinkRow(album.title, detail) { navigator.push(Route.RequestPage(album.requestId)) }
                                }
                            }
                        }
                        if (r.stuck.isNotEmpty()) item {
                            FormSection(tr("Richieste ferme"), tr("Non vanno avanti da più di un giorno. Puoi annullarle o riprovare.")) {
                                r.stuck.forEach { request ->
                                    LinkRow(request.title, tr("%s · ferma %s", request.artist, RequestText.relative(date(request.since)))) { navigator.push(Route.RequestPage(request.requestId)) }
                                }
                            }
                        }
                        item {
                            FormSection(footer = tr("Le copie tolte restano qui %s giorni e si possono rimettere a posto.", r.trashDays)) {
                                FormButton(tr("Cestino di Jade-Server"), Icons.Filled.Delete, trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Secondary) }) {
                                    navigator.push(Route.Trash)
                                }
                            }
                        }
                        error?.let { item { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp)) } }
                    }
                    error != null -> item { EmptyState(tr("Controllo non disponibile"), Icons.Filled.Error, error) }
                    else -> item { Loading() }
                }
            }
        }
    }
}

/** One album found more than once: every copy with songs, format and size, and which ones to take away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateAlbumScreen(group: DuplicateAlbum, trashDays: Int) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    // Folders to move to the trash. Starts with every copy except the recommended one.
    var chosen by remember { mutableStateOf(group.copies.filter { !it.recommended && it.canMove }.mapNotNull { it.id }.toSet()) }
    var confirms by remember { mutableStateOf(false) }
    var isMoving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val keptCount = group.copies.count { copy -> copy.id?.let { it !in chosen } ?: true }

    Page(tr("Album doppio")) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                FormSection(
                    "${group.artist} · ${group.title}",
                    if (group.reason == "musicbrainz") tr("Hanno lo stesso ID MusicBrainz: sono di sicuro lo stesso album.")
                    else tr("Hanno lo stesso nome. Controlla che non siano due album diversi con lo stesso titolo."),
                ) {
                    group.copies.forEach { copy ->
                        CopyRow(copy, removing = copy.id?.let { it in chosen } ?: false) { folder, remove ->
                            chosen = if (remove) chosen + folder else chosen - folder
                        }
                    }
                }
            }
            item {
                if (group.copies.none { it.canMove }) {
                    FormSection {
                        Text(
                            tr("Nessuna di queste copie è nella cartella della musica che Jade-Server vede, quindi da qui non si può spostare niente. Rileggi la libreria e riprova; se resta così, sistemala a mano sul server."),
                            color = Secondary, modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    FormSection(footer = tr("Le copie tolte vanno nel cestino di Jade-Server per %s giorni: non viene cancellato niente, e puoi rimetterle a posto dal cestino. Una copia resta sempre.", trashDays)) {
                        FormButton(
                            if (chosen.size == 1) tr("Togli 1 copia") else tr("Togli %s copie", chosen.size), Icons.Filled.Delete, destructive = true,
                            enabled = chosen.isNotEmpty() && keptCount > 0 && !isMoving,
                            trailing = { if (isMoving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) },
                        ) { confirms = true }
                        error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    }
                }
            }
        }
    }

    if (confirms) {
        AlertDialog(
            onDismissRequest = { confirms = false },
            title = { Text(if (chosen.size == 1) tr("Spostare 1 copia nel cestino?") else tr("Spostare %s copie nel cestino?", chosen.size)) },
            text = { Text(chosen.sorted().joinToString("\n")) },
            confirmButton = {
                TextButton(onClick = {
                    confirms = false
                    scope.launch {
                        isMoving = true
                        try {
                            model.jadeServer.moveToTrash(chosen.toList())
                            model.syncInBackground()
                            navigator.pop()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.jadeServerMessage
                        }
                        isMoving = false
                    }
                }) { Text(tr("Sposta nel cestino"), color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirms = false }) { Text(tr("Annulla")) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CopyRow(copy: DuplicateCopy, removing: Boolean, onChoose: (String, Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).alpha(if (removing) 0.6f else 1f),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(copy.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (copy.recommended) Text(tr("Consigliata"), color = Jade, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
        }
        val parts = buildList {
            add(tr("%s brani", copy.tracks))
            if (copy.formats.isNotEmpty()) add(copy.formats.joinToString(", ") { it.uppercase() })
            if (copy.sizeBytes > 0) add(Format.bytes(copy.sizeBytes))
        }
        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Secondary)
        copy.id?.let { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        copy.addedByJade?.let { Text(tr("Arrivata da Jade-Server %s", RequestText.relative(date(it.at))), fontSize = 12.sp, color = Secondary) }
        val folder = copy.id
        if (folder != null && copy.canMove) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to tr("Tieni"), true to tr("Togli")).forEachIndexed { index, (remove, label) ->
                    SegmentedButton(
                        selected = removing == remove,
                        onClick = { onChoose(folder, remove) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        icon = {},
                    ) { Text(label) }
                }
            }
        } else {
            Text(tr("Non la trovo sul disco del server: non si può spostare da qui."), fontSize = 12.sp, color = Secondary)
        }
    }
}

/** Copies taken away in the checkup, still on the server: each can go back to its folder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen() {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<TrashItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            items = model.jadeServer.trash()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
    }

    LaunchedEffect(Unit) { load() }

    Page(tr("Cestino")) { padding ->
        PullToRefreshBox(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                val list = items
                if (list == null) {
                    if (error == null) item { Loading() }
                } else {
                    if (list.isEmpty()) item { EmptyState(tr("Il cestino è vuoto."), Icons.Filled.CheckCircle) }
                    items(list, key = { it.id }) { item ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.folder, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(if (item.daysLeft == 1) tr("Cancellata tra 1 giorno") else tr("Cancellata tra %s giorni", item.daysLeft), style = MaterialTheme.typography.bodySmall, color = Secondary)
                            }
                            if (restoring == item.id) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        restoring = item.id
                                        try {
                                            model.jadeServer.restore(item)
                                            model.syncInBackground()
                                            load()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            error = e.jadeServerMessage
                                        }
                                        restoring = null
                                    }
                                }) { Text(tr("Rimetti"), color = Jade) }
                            }
                        }
                    }
                }
                error?.let { item { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(16.dp)) } }
            }
        }
    }
}
