package me.paluello.jade.ui.server

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.paluello.jade.core.logic.Format
import me.paluello.jade.core.server.AlbumRequest
import me.paluello.jade.core.server.AlbumRequest.State
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.jadeServerMessage
import me.paluello.jade.data.Album
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.FormSection
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.Loading
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Pill
import me.paluello.jade.ui.RemoteCover
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusGreen
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model
import java.time.Duration
import java.time.Instant

object RequestText {
    fun failure(code: String?) = when (code) {
        "no_results" -> "Nessuna copia trovata"
        "download_failed" -> "Download non riuscito"
        "verification_failed" -> "I file non corrispondono all'album"
        "already_exists" -> "Una cartella con questo nome è già in libreria"
        "already_in_library" -> "Ce l'hai già in libreria: non ho scaricato niente"
        "import_failed" -> "Non sono riuscito a metterlo in libreria"
        else -> "Non riuscito"
    }

    /** "2 ore fa", "3 giorni fa": like iOS RelativeDateTimeFormatter in Italian. */
    fun relative(date: Instant?): String {
        if (date == null) return ""
        val seconds = Duration.between(date, Instant.now()).seconds
        fun unit(n: Long, one: String, many: String) = if (n == 1L) "1 $one fa" else "$n $many fa"
        return when {
            seconds < 0 -> "tra poco"
            seconds < 60 -> if (seconds <= 1) "1 secondo fa" else "$seconds secondi fa"
            seconds < 3600 -> unit(seconds / 60, "minuto", "minuti")
            seconds < 86400 -> unit(seconds / 3600, "ora", "ore")
            seconds < 7 * 86400 -> unit(seconds / 86400, "giorno", "giorni")
            seconds < 30 * 86400 -> unit(seconds / (7 * 86400), "settimana", "settimane")
            seconds < 365 * 86400 -> unit(seconds / (30 * 86400), "mese", "mesi")
            else -> unit(seconds / (365 * 86400), "anno", "anni")
        }
    }

    private fun downloadCounts(r: AlbumRequest): List<String>? {
        val d = r.stepDetail ?: return null
        if (!d.startsWith("downloading:")) return null
        val counts = d.removePrefix("downloading:").split("/")
        return if (counts.size == 2) counts else null
    }

    /** One line about where the request is. */
    fun status(r: AlbumRequest): String = when (r.status) {
        State.QUEUED -> "In coda"
        State.SEARCHING -> "Cerco una copia"
        State.DOWNLOADING -> downloadCounts(r)?.let { "Download · ${it[0]} di ${it[1]} brani" } ?: "Download in attesa"
        State.VERIFYING -> "Controllo i file"
        State.IMPORTING -> "Lo metto in libreria"
        State.REFRESHING -> "Aggiorno Jellyfin"
        State.NEEDS_PICK -> "Scegli tu la copia"
        State.AWAITING_APPROVAL -> "Arrivato ${relative(r.finishedDate)}"
        State.APPROVED -> "Approvato ${relative(r.finishedDate)}"
        State.REJECTED -> "Scartato ${relative(r.finishedDate)}" + (r.rejectReason?.let { ": $it" } ?: "")
        State.FAILED -> failure(r.errorCode)
        State.CANCELLED -> "Annullato"
        State.UNKNOWN -> r.state
    }

    fun title(r: AlbumRequest): String = when (r.status) {
        State.QUEUED -> "In coda"
        State.SEARCHING -> "Cerco una copia"
        State.NEEDS_PICK -> "Scegli tu la copia"
        State.DOWNLOADING -> "Download in corso"
        State.VERIFYING -> "Controllo i file"
        State.IMPORTING -> "Lo metto in libreria"
        State.REFRESHING -> "Aggiorno Jellyfin"
        State.AWAITING_APPROVAL -> "Da controllare"
        State.APPROVED -> "Approvato"
        State.REJECTED -> "Scartato"
        State.FAILED -> failure(r.errorCode)
        State.CANCELLED -> "Annullato"
        State.UNKNOWN -> r.state
    }

    fun detail(r: AlbumRequest): String? {
        val whenText = relative(r.finishedDate)
        val capitalized = whenText.replaceFirstChar { it.uppercase() }
        return when (r.status) {
            State.QUEUED -> "Parte appena si libera un posto: ne scarico due alla volta."
            State.SEARCHING -> "Di solito ci vuole meno di un minuto."
            State.NEEDS_PICK -> "Nessuna copia era sicuramente giusta. Scegline una qui sotto."
            State.DOWNLOADING -> downloadCounts(r)?.let { "${it[0]} di ${it[1]} brani arrivati." } ?: "Aspetto che chi lo condivide inizi a mandarlo."
            State.VERIFYING -> "Brani, durate e formato."
            State.IMPORTING -> "Scrivo i tag e la copertina."
            State.REFRESHING -> "Gli chiedo di leggere la cartella nuova."
            State.AWAITING_APPROVAL -> "Arrivato $whenText. Ascoltalo e dimmi se va bene."
            State.APPROVED -> "$capitalized. Resta nella tua libreria."
            State.REJECTED -> "$capitalized.${r.rejectReason?.let { " Motivo: $it." } ?: ""} È nel cestino del server per 30 giorni."
            State.FAILED -> r.errorMessage
            State.CANCELLED, State.UNKNOWN -> null
        }
    }

    fun icon(r: AlbumRequest): ImageVector = when (r.status) {
        State.QUEUED -> Icons.Filled.Schedule
        State.SEARCHING -> Icons.Filled.Search
        State.NEEDS_PICK -> Icons.Filled.PanTool
        State.DOWNLOADING -> Icons.Filled.Download
        State.VERIFYING, State.IMPORTING, State.REFRESHING -> Icons.Filled.Settings
        State.AWAITING_APPROVAL -> Icons.Filled.Hearing
        State.APPROVED -> Icons.Filled.Check
        State.REJECTED, State.CANCELLED -> Icons.Filled.Close
        State.FAILED -> Icons.Filled.PriorityHigh
        State.UNKNOWN -> Icons.Filled.QuestionMark
    }

    fun tint(r: AlbumRequest): Color = when (r.status) {
        State.APPROVED -> StatusGreen
        State.REJECTED, State.CANCELLED -> Color.Gray
        State.FAILED -> StatusOrange
        else -> Jade
    }
}

/** Library › Requests: what is waiting for you, what is in progress, and the history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestsScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var requests by remember { mutableStateOf(emptyList<AlbumRequest>()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun load() {
        if (!server.isConnected) { isLoading = false; return }
        try {
            val previous = requests.filter { it.status == State.AWAITING_APPROVAL }.map { it.id }.toSet()
            requests = server.perform { it.requests() }
            error = null
            // Something new arrived: fetch it from Jellyfin so "Apri e ascolta" works right away.
            if (!previous.containsAll(requests.filter { it.status == State.AWAITING_APPROVAL }.map { it.id })) model.syncInBackground()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
        isLoading = false
        server.refreshSummary()
    }

    // Refreshes while the page is open, faster while something is moving.
    LaunchedEffect(Unit) {
        while (true) {
            load()
            delay(if (requests.any { it.isWorking }) 4_000 else 20_000)
        }
    }

    val toCheck = requests.filter { it.status == State.AWAITING_APPROVAL }
    val inProgress = requests.filter { it.isWorking || it.status == State.NEEDS_PICK }
    val history = requests.filter { it.status in setOf(State.APPROVED, State.REJECTED, State.FAILED, State.CANCELLED) }

    Page("Richieste") { padding ->
        PullToRefreshBox(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                when {
                    !server.isConnected -> item { EmptyState("Jade-Server non collegato", Icons.Filled.Storage, "Collegalo da Account per cercare e richiedere album.") }
                    isLoading && requests.isEmpty() -> item { Loading() }
                    error != null && requests.isEmpty() -> item { EmptyState("Richieste non disponibili", Icons.Filled.Error, error) }
                    requests.isEmpty() -> item { EmptyState("Nessuna richiesta", Icons.Filled.Search, "Cerca un album che non hai e tocca “Cerca online”.") }
                    else -> {
                        for ((title, list, highlighted) in listOf(Triple("Da controllare", toCheck, true), Triple("In corso", inProgress, false), Triple("Storico", history, false))) {
                            if (list.isEmpty()) continue
                            item(key = "h$title") {
                                Text(
                                    if (highlighted) "${title.uppercase()} · ${list.size}" else title.uppercase(),
                                    color = if (highlighted) Jade else Secondary, fontSize = 13.sp,
                                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                                )
                            }
                            items(list, key = { "$title${it.id}" }) { r -> RequestRow(r) { navigator.push(Route.RequestPage(r.id)) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RequestRow(request: AlbumRequest, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RemoteCover(request.coverUrl, request.releaseGroupId, Modifier.size(48.dp), cornerRadius = 6.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(request.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${request.artist} · ${RequestText.status(request)}", style = MaterialTheme.typography.bodySmall, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val p = request.progress
            if (request.status == State.DOWNLOADING && p != null) LinearProgressIndicator(progress = { p.toFloat() }, modifier = Modifier.fillMaxWidth(), color = Jade)
        }
        when (request.status) {
            State.NEEDS_PICK -> Pill("Scegli", Jade, Jade.copy(alpha = 0.15f))
            State.APPROVED -> Icon(Icons.Filled.Check, "Approvato", tint = StatusGreen)
            State.REJECTED, State.FAILED -> Icon(Icons.Filled.Close, "Non riuscito", tint = StatusOrange)
            else -> {}
        }
    }
}

/** One request: its checks, and the buttons that fit its state (approve, reject, pick a copy, retry, cancel). */
@Composable
fun RequestDetailScreen(id: Int) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var request by remember { mutableStateOf<AlbumRequest?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var isActing by remember { mutableStateOf(false) }
    var asksReject by remember { mutableStateOf(false) }
    var libraryAlbum by remember { mutableStateOf<Album?>(null) }

    /** The album in the local library, once Jellyfin has it and the app has synced. */
    suspend fun findInLibrary(r: AlbumRequest) {
        val results = runCatching { model.library?.search(r.title) }.getOrNull() ?: return
        libraryAlbum = results.albums.firstOrNull { it.name.lowercase() == r.title.lowercase() }
    }

    suspend fun load() {
        try {
            val value = server.perform { it.request(id) }
            request = value
            if (libraryAlbum == null && value.status in setOf(State.AWAITING_APPROVAL, State.APPROVED)) findInLibrary(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (request == null) error = e.jadeServerMessage
        }
    }

    fun act(call: suspend (JadeServerClient) -> AlbumRequest) = scope.launch {
        isActing = true
        try {
            request = server.perform(call)
            error = null
            server.refreshSummary()
        } catch (e: Exception) {
            error = e.jadeServerMessage
        }
        isActing = false
    }

    LaunchedEffect(id) {
        while (true) {
            load()
            delay(if (request?.isWorking == true) 3_000 else 30_000)
        }
    }

    Page(request?.title ?: "Richiesta") { padding ->
        val r = request
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (r == null) {
                item { if (error != null) EmptyState("Richiesta non disponibile", Icons.Filled.Error, error) else Loading() }
                return@LazyColumn
            }
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RemoteCover(r.coverUrl, r.releaseGroupId, Modifier.size(110.dp), cornerRadius = 10.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (r.status == State.AWAITING_APPROVAL) {
                            Text("DA CONTROLLARE", color = Jade, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(CircleShape).background(Jade.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                        Text(r.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(r.artist)
                        Text(listOfNotNull(r.year?.toString(), r.source?.format?.uppercase(), "${r.trackCount} brani").joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = Secondary)
                        val name = r.user.name
                        if (r.user.id != server.link?.user?.id && name != null) Text("Chiesto da $name", style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                }
            }
            item {
                FormSection {
                    StatusCard(r)
                    if (r.status !in setOf(State.FAILED, State.CANCELLED, State.REJECTED)) Steps(r)
                    r.source?.let { s ->
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Copia scelta", style = MaterialTheme.typography.bodySmall, color = Secondary)
                            Text(s.folder, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            Text("${s.origin} · ${s.format.uppercase()}", style = MaterialTheme.typography.bodySmall, color = Secondary)
                        }
                    }
                }
            }
            item {
                FormSection {
                    val album = libraryAlbum
                    when (r.status) {
                        State.AWAITING_APPROVAL -> {
                            if (album != null) FormButton("Apri e ascolta", Icons.Filled.PlayCircle, enabled = !isActing) { navigator.push(Route.AlbumPage(album)) }
                            else FormButton("Cercalo nella libreria", Icons.Filled.Refresh, enabled = !isActing) { model.syncInBackground(); scope.launch { findInLibrary(r) } }
                            FormButton("Va bene, tienilo", Icons.Filled.Check, enabled = !isActing) { act { it.approve(r.id) } }
                            FormButton("Non va bene…", Icons.Filled.Close, destructive = true, enabled = !isActing) { asksReject = true }
                        }
                        State.FAILED -> if (r.errorCode == "already_in_library") {
                            FormButton("Scarica comunque", Icons.Filled.Download, enabled = !isActing) { act { it.retry(r.id) } }
                        } else {
                            FormButton("Riprova", Icons.Filled.Refresh, enabled = !isActing) { act { it.retry(r.id) } }
                        }
                        State.REJECTED, State.CANCELLED -> FormButton("Riprova", Icons.Filled.Refresh, enabled = !isActing) { act { it.retry(r.id) } }
                        State.QUEUED, State.SEARCHING, State.DOWNLOADING, State.NEEDS_PICK, State.REFRESHING, State.VERIFYING ->
                            FormButton("Annulla richiesta", Icons.Filled.Close, destructive = true, enabled = !isActing) { act { it.cancel(r.id) } }
                        State.APPROVED -> if (album != null) FormButton("Apri nella libreria", Icons.Filled.LibraryMusic) { navigator.push(Route.AlbumPage(album)) }
                        State.IMPORTING, State.UNKNOWN -> {}
                    }
                    if (isActing) Loading()
                    error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                }
            }
            val candidates = r.candidates.orEmpty()
            if (r.status == State.NEEDS_PICK && candidates.isNotEmpty()) item {
                FormSection("Copie trovate", "Nessuna copia era sicuramente giusta, quindi scegli tu. Meglio una con tutti i brani.") {
                    candidates.forEach { c ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = !isActing) { act { it.pick(r.id, c.id) } }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row {
                                Text(c.folder, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(c.format.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Secondary)
                            }
                            Text("${c.trackCount} di ${r.trackCount} brani · ${Format.bytes(c.sizeBytes)} · ${c.origin}", fontSize = 13.sp,
                                color = if (c.trackCount == r.trackCount) Secondary else StatusOrange)
                        }
                    }
                }
            }
            val tracks = r.tracks.orEmpty()
            if (tracks.isNotEmpty()) item {
                Text("Brani", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                tracks.forEach { t ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("${t.position}", color = Secondary, textAlign = TextAlign.End, modifier = Modifier.width(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(Format.duration(t.durationSeconds), color = Secondary)
                    }
                }
            }
        }
    }

    if (asksReject) {
        AlertDialog(
            onDismissRequest = { asksReject = false },
            title = { Text("Cosa non va?") },
            text = { Text("L'album viene tolto dalla libreria. Resta 30 giorni in un cestino sul server, nel caso cambiassi idea.") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { asksReject = false; act { it.reject(id, "copia sbagliata", true) } }) { Text("Prova un'altra copia") }
                    TextButton(onClick = { asksReject = false; act { it.reject(id, null, false) } }) { Text("Lascia perdere", color = Danger) }
                    TextButton(onClick = { asksReject = false }) { Text("Annulla") }
                }
            },
        )
    }
}

/** The big line on a request: an icon, what is happening, and one sentence of detail. */
@Composable
private fun StatusCard(r: AlbumRequest) {
    val tint = RequestText.tint(r)
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
                Icon(RequestText.icon(r), null, tint = if (tint == Jade) Color.Black else Color.White)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(RequestText.title(r), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                RequestText.detail(r)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Secondary) }
            }
            if (r.isWorking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        val p = r.progress
        if (r.status == State.DOWNLOADING && p != null) LinearProgressIndicator(progress = { p.toFloat() }, modifier = Modifier.fillMaxWidth(), color = Jade)
    }
}

/** The road from request to library, one line per step: done, in progress, or still to come. */
@Composable
private fun Steps(r: AlbumRequest) {
    val reached = when (r.status) {
        State.QUEUED, State.UNKNOWN -> 0
        State.SEARCHING, State.NEEDS_PICK -> 1
        State.DOWNLOADING -> 2
        State.VERIFYING -> 3
        State.IMPORTING, State.REFRESHING -> 4
        State.AWAITING_APPROVAL -> 5
        State.APPROVED -> 6
        State.REJECTED, State.FAILED, State.CANCELLED -> 0
    }
    val checks = r.checks
    val steps = listOf(
        "Copia trovata" to r.source?.origin,
        "Arrivata sul server" to null,
        "File controllati" to (if (checks?.tracksMatch == true && checks.durationsOk == true) "Brani e durate corrispondono all'edizione" else null),
        "Messo in libreria" to when {
            checks?.jellyfinRefreshed == false -> "Jellyfin non ha risposto: lo troverà alla prossima scansione"
            checks?.tagged == true -> "Tag${if (checks.cover == true) " e copertina" else ""} scritti"
            else -> null
        },
        "Approvato da te" to null,
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        steps.forEachIndexed { index, (title, note) ->
            val last = index == steps.lastIndex
            val done = reached > index + 1 || (index == 4 && reached == 6)
            val current = !done && reached == index + 1
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxHeight()) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape).background(if (done) Jade else Color.Transparent)
                            .border(2.dp, if (done || current) Jade else Secondary.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(12.dp))
                        else if (current) Box(Modifier.size(8.dp).clip(CircleShape).background(Jade))
                    }
                    if (!last) Box(Modifier.width(2.dp).weight(1f).heightIn(min = 18.dp).background(if (done) Jade else Secondary.copy(alpha = 0.3f)))
                }
                Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (done || current) Color.White else Secondary)
                    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Secondary)
                }
            }
        }
    }
}
