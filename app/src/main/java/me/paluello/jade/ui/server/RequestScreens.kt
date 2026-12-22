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
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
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
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.i18n.trKey
import me.paluello.jade.core.logic.Format
import me.paluello.jade.core.server.AlbumRequest
import me.paluello.jade.core.server.AlbumRequest.State
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.RequestCandidate
import me.paluello.jade.core.server.RequestEvent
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
        "no_results" -> tr("Nessuna copia trovata")
        "download_failed" -> tr("Download non riuscito")
        "verification_failed" -> tr("I file non corrispondono all'album")
        "already_exists" -> tr("Una cartella con questo nome è già in libreria")
        "already_in_library" -> tr("Ce l'hai già in libreria: non ho scaricato niente")
        "import_failed" -> tr("Non sono riuscito a metterlo in libreria")
        "copies_exhausted" -> tr("Nessuno l'ha mandato")
        "peer_offline" -> tr("Chi lo condivide è offline")
        "peer_rejected", "peer_refused" -> tr("Chi lo condivide ha rifiutato")
        "peer_queue_too_long" -> tr("Chi lo condivide non l'ha mai mandato")
        "download_stalled" -> tr("Il download si è fermato")
        "download_lost" -> tr("slskd ha perso il download")
        else -> tr("Non riuscito")
    }

    fun time(date: Instant?): String =
        date?.let { java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(java.time.ZoneId.systemDefault()).format(it) } ?: ""

    /** Why a copy was dropped, in a few words ("offline", "ha rifiutato"). */
    fun copyProblem(code: String?): String? = when (code) {
        "peer_offline" -> tr("offline")
        "peer_rejected" -> tr("ha rifiutato")
        "peer_refused" -> tr("non ha accettato la richiesta")
        "peer_queue_too_long" -> tr("non l'ha mai mandata")
        "download_stalled" -> tr("si è fermata")
        "download_failed" -> tr("non riuscita")
        "download_lost" -> tr("persa da slskd")
        "verification_failed", "wrong_tracks", "wrong_durations" -> tr("file sbagliati")
        "changed_by_you" -> tr("cambiata da te")
        "same_user" -> tr("stesso utente di una copia non riuscita")
        null -> null
        else -> tr("non riuscita")
    }

    fun copyStatus(copy: RequestCandidate, current: Int?): String? {
        if (copy.id == current) return tr("in uso")
        return when (copy.status) {
            "rejected" -> tr("scartata da te")
            "failed", "tried" -> copyProblem(copy.problem) ?: tr("provata")
            else -> copyProblem(copy.problem)
        }
    }

    /** "posto libero", "37 in coda": whether the copy can arrive soon. */
    fun availability(copy: RequestCandidate): String? = when {
        copy.freeSlot == true -> tr("posto libero")
        (copy.queueLength ?: 0) > 0 -> tr("%s in coda", copy.queueLength)
        else -> null
    }

    /** The headline and one sentence for a request that needs you, by error code. */
    fun needsYou(r: AlbumRequest): Pair<String, String> = when (r.errorCode) {
        "no_results" -> tr("Nessuna copia trovata") to tr("Ho cercato anche con meno parole. Puoi riprovare più tardi: chi condivide non è sempre collegato.")
        "copies_exhausted" -> {
            val tried = r.attempts?.let { tr("Ho provato %s copie", it) } ?: tr("Ho provato tutte le copie buone")
            tr("Nessuno l'ha mandato") to tr("%s e nessuna è arrivata. Scegline un'altra qui sotto o cerca di nuovo.", tried)
        }
        null -> tr("Scegli tu la copia") to tr("Nessuna copia era sicuramente giusta. Scegline una qui sotto.")
        else -> tr("Serve te") to tr("Le copie sicure non sono andate. Scegline un'altra qui sotto o cerca di nuovo.")
    }

    /** While downloading: what the server waits for, or null when files are arriving. */
    fun waiting(r: AlbumRequest): Pair<String, String>? {
        val wait = r.wait ?: return null
        if (wait.isService) {
            val what = if (wait.service == "soulseek") tr("Soulseek non è collegato") else tr("slskd non risponde")
            return tr("In attesa di Soulseek") to tr("%s. La richiesta aspetta senza perdere tempo e riparte da sola.", what)
        }
        if (wait.isRemoteQueue) {
            val user = wait.username ?: tr("chi lo condivide")
            val place = wait.place?.let { tr(", al %s° posto", it) } ?: ""
            val deadline = wait.giveUpDate?.let { tr(" Se non parte entro le %s provo un'altra copia.", time(it)) } ?: ""
            return tr("In coda da %s", user) to tr("%s ti ha messo in coda%s.%s", user, place, deadline)
        }
        return null
    }

    /** One line of the story. */
    fun event(e: RequestEvent): String {
        val user = e.data["username"] ?: tr("chi lo condivide")
        return when (e.kind) {
            "search_started" -> {
                val text = e.data["text"]?.let { " “$it”" } ?: ""
                if (e.data["round"] == "2") tr("Cerco di nuovo con meno parole:%s", text) else tr("Cerco%s", text)
            }
            "search_done" -> {
                val found = e.data["found"]?.toIntOrNull() ?: 0
                val sure = e.data["auto"]?.toIntOrNull() ?: 0
                when {
                    found == 0 -> tr("Nessuna copia trovata")
                    found == 1 -> tr("Trovata 1 copia") + if (sure == 1) tr(", sicura") else ""
                    else -> tr("Trovate %s copie, %s sicure", found, sure)
                }
            }
            "copy_chosen" -> when {
                e.data["byYou"] == "true" -> if (e.data["source"] == "import") tr("Hai scelto la copia nella cartella di importazione") else tr("Hai scelto la copia di %s", user)
                e.data["source"] == "import" -> tr("Uso la copia nella cartella di importazione")
                else -> tr("Scelgo la copia di %s", user) + when {
                    e.data["freeSlot"] == "true" -> tr(" (ha un posto libero)")
                    e.data["queue"] != null && e.data["queue"] != "0" -> tr(" (%s in coda)", e.data["queue"])
                    else -> ""
                }
            }
            "download_requested" -> tr("Chiedo l'album a %s", user)
            "waiting_queue" -> e.data["place"]?.let { tr("%s mi ha messo in coda, al %s° posto", user, it) } ?: tr("%s mi ha messo in coda", user)
            "download_started" -> tr("%s ha iniziato a mandarlo", user)
            "file_retry" -> tr("Richiedo a %s %s", user, e.data["file"]?.let { "“$it”" } ?: tr("un brano"))
            "requeued" -> tr("slskd aveva perso il download: lo richiedo a %s", user)
            "copy_failed" -> {
                val reason = e.data["reason"]?.let { " ($it)" } ?: ""
                when (e.data["code"]) {
                    "peer_offline" -> tr("%s è offline", user)
                    "peer_rejected" -> tr("%s ha rifiutato%s", user, reason)
                    "peer_refused" -> tr("%s non ha accettato la richiesta", user)
                    "peer_queue_too_long" -> tr("%s non l'ha mandato in tempo", user)
                    "download_stalled" -> tr("Il download da %s si è fermato", user)
                    "download_lost" -> tr("slskd ha perso di nuovo il download da %s", user)
                    "verification_failed", "wrong_tracks", "wrong_durations" -> tr("I file di %s non corrispondono all'album", user)
                    else -> tr("La copia di %s non è andata", user)
                }
            }
            "service_down" -> if (e.data["service"] == "soulseek") tr("Soulseek si è scollegato: aspetto") else tr("slskd non risponde: aspetto")
            "service_back" -> tr("Soulseek è tornato, riprendo")
            "search_lost" -> tr("La ricerca si è persa: ricomincio")
            "downloaded" -> tr("Tutti i brani sono arrivati")
            "needs_you" -> tr("Ho bisogno di te")
            "approved" -> tr("Approvato")
            "rejected" -> if (e.data["tryAnother"] == "true") tr("Scartato: cerco un'altra copia") else tr("Scartato")
            "cancelled" -> tr("Annullato")
            "retried" -> tr("Ricomincio da capo")
            else -> e.kind
        }
    }

    /** "2 ore fa", "3 giorni fa": like iOS RelativeDateTimeFormatter in the app language. */
    fun relative(date: Instant?): String {
        if (date == null) return ""
        val seconds = Duration.between(date, Instant.now()).seconds
        return when {
            seconds < 0 -> tr("tra poco")
            seconds < 60 -> if (seconds <= 1) tr("1 secondo fa") else tr("%s secondi fa", seconds)
            seconds < 3600 -> (seconds / 60).let { if (it == 1L) tr("1 minuto fa") else tr("%s minuti fa", it) }
            seconds < 86400 -> (seconds / 3600).let { if (it == 1L) tr("1 ora fa") else tr("%s ore fa", it) }
            seconds < 7 * 86400 -> (seconds / 86400).let { if (it == 1L) tr("1 giorno fa") else tr("%s giorni fa", it) }
            seconds < 30 * 86400 -> (seconds / (7 * 86400)).let { if (it == 1L) tr("1 settimana fa") else tr("%s settimane fa", it) }
            seconds < 365 * 86400 -> (seconds / (30 * 86400)).let { if (it == 1L) tr("1 mese fa") else tr("%s mesi fa", it) }
            else -> (seconds / (365 * 86400)).let { if (it == 1L) tr("1 anno fa") else tr("%s anni fa", it) }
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
        State.QUEUED -> trKey("request.queued", "In coda")
        State.SEARCHING -> tr("Cerco una copia")
        State.DOWNLOADING -> r.wait.let { w ->
            when {
                w?.isService == true -> tr("Aspetto Soulseek")
                w?.isRemoteQueue == true -> (w.username ?: tr("chi lo condivide")).let { u -> w.place?.let { tr("In coda da %s · %s° posto", u, it) } ?: tr("In coda da %s", u) }
                else -> downloadCounts(r)?.let { tr("Download · %s di %s brani", it[0], it[1]) } ?: tr("Download in attesa")
            }
        }
        State.VERIFYING -> tr("Controllo i file")
        State.IMPORTING -> tr("Lo metto in libreria")
        State.REFRESHING -> tr("Aggiorno Jellyfin")
        State.NEEDS_PICK -> needsYou(r).first
        State.AWAITING_APPROVAL -> tr("Arrivato %s", relative(r.finishedDate))
        State.APPROVED -> tr("Approvato %s", relative(r.finishedDate))
        State.REJECTED -> tr("Scartato %s", relative(r.finishedDate)) + (r.rejectReason?.let { ": $it" } ?: "")
        State.FAILED -> failure(r.errorCode)
        State.CANCELLED -> tr("Annullato")
        State.UNKNOWN -> r.state
    }

    fun title(r: AlbumRequest): String = when (r.status) {
        State.QUEUED -> trKey("request.queued", "In coda")
        State.SEARCHING -> tr("Cerco una copia")
        State.NEEDS_PICK -> needsYou(r).first
        State.DOWNLOADING -> waiting(r)?.first ?: tr("Download in corso")
        State.VERIFYING -> tr("Controllo i file")
        State.IMPORTING -> tr("Lo metto in libreria")
        State.REFRESHING -> tr("Aggiorno Jellyfin")
        State.AWAITING_APPROVAL -> tr("Da controllare")
        State.APPROVED -> tr("Approvato")
        State.REJECTED -> tr("Scartato")
        State.FAILED -> failure(r.errorCode)
        State.CANCELLED -> tr("Annullato")
        State.UNKNOWN -> r.state
    }

    fun detail(r: AlbumRequest): String? {
        val whenText = relative(r.finishedDate)
        val capitalized = whenText.replaceFirstChar { it.uppercase() }
        return when (r.status) {
            State.QUEUED -> tr("Parte appena si libera un posto: ne scarico due alla volta.")
            State.SEARCHING -> tr("Di solito ci vuole meno di un minuto.")
            State.NEEDS_PICK -> needsYou(r).second
            State.DOWNLOADING -> waiting(r)?.second ?: downloadCounts(r)?.let { tr("%s di %s brani arrivati.", it[0], it[1]) } ?: tr("Aspetto che chi lo condivide inizi a mandarlo.")
            State.VERIFYING -> tr("Brani, durate e formato.")
            State.IMPORTING -> tr("Scrivo i tag e la copertina.")
            State.REFRESHING -> tr("Gli chiedo di leggere la cartella nuova.")
            State.AWAITING_APPROVAL -> tr("Arrivato %s. Ascoltalo e dimmi se va bene.", whenText)
            State.APPROVED -> tr("%s. Resta nella tua libreria.", capitalized)
            State.REJECTED -> tr("%s.%s È nel cestino del server per 30 giorni.", capitalized, r.rejectReason?.let { tr(" Motivo: %s.", it) } ?: "")
            State.FAILED -> r.errorMessage
            State.CANCELLED, State.UNKNOWN -> null
        }
    }

    fun icon(r: AlbumRequest): ImageVector = when (r.status) {
        State.QUEUED -> Icons.Filled.Schedule
        State.SEARCHING -> Icons.Filled.Search
        State.NEEDS_PICK -> if (r.errorCode == null) Icons.Filled.PanTool else Icons.Filled.QuestionMark
        State.DOWNLOADING -> when {
            r.wait?.isService == true -> Icons.Filled.WifiOff
            r.wait?.isRemoteQueue == true -> Icons.Filled.HourglassEmpty
            else -> Icons.Filled.Download
        }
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
    var serverProblem by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        if (!server.isConnected) { isLoading = false; return }
        try {
            val previous = requests.filter { it.status == State.AWAITING_APPROVAL }.map { it.id }.toSet()
            requests = server.perform { it.requests() }
            error = null
            // Servers before 1.3 have no status: no bar.
            serverProblem = try { server.perform { it.status() }.problem } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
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

    Page(tr("Richieste")) { padding ->
        PullToRefreshBox(refreshing, onRefresh = { scope.launch { refreshing = true; load(); refreshing = false } }, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                when {
                    !server.isConnected -> item { EmptyState(tr("Jade-Server non collegato"), Icons.Filled.Storage, tr("Collegalo da Impostazioni per cercare e richiedere album.")) }
                    isLoading && requests.isEmpty() -> item { Loading() }
                    error != null && requests.isEmpty() -> item { EmptyState(tr("Richieste non disponibili"), Icons.Filled.Error, error) }
                    requests.isEmpty() -> item { EmptyState(tr("Nessuna richiesta"), Icons.Filled.Search, tr("Cerca un album che non hai e tocca “Cerca online”.")) }
                    else -> {
                        serverProblem?.let { problem ->
                            item(key = "problem") {
                                Row(Modifier.fillMaxWidth().padding(16.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                    .background(StatusOrange.copy(alpha = 0.12f)).padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Warning, null, tint = StatusOrange)
                                    Text(problem, color = StatusOrange, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        for ((title, list, highlighted) in listOf(Triple(tr("Da controllare"), toCheck, true), Triple(tr("In corso"), inProgress, false), Triple(tr("Storico"), history, false))) {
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
            State.NEEDS_PICK -> Pill(if (request.errorCode == null) tr("Scegli") else tr("Serve te"), Jade, Jade.copy(alpha = 0.15f))
            State.APPROVED -> Icon(Icons.Filled.Check, tr("Approvato"), tint = StatusGreen)
            State.REJECTED, State.FAILED -> Icon(Icons.Filled.Close, tr("Non riuscito"), tint = StatusOrange)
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
    var showsCopies by remember { mutableStateOf(false) }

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

    Page(request?.title ?: tr("Richiesta")) { padding ->
        val r = request
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (r == null) {
                item { if (error != null) EmptyState(tr("Richiesta non disponibile"), Icons.Filled.Error, error) else Loading() }
                return@LazyColumn
            }
            item {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RemoteCover(r.coverUrl, r.releaseGroupId, Modifier.size(110.dp), cornerRadius = 10.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (r.status == State.AWAITING_APPROVAL) {
                            Text(tr("DA CONTROLLARE"), color = Jade, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(CircleShape).background(Jade.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                        Text(r.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(r.artist)
                        Text(listOfNotNull(r.year?.toString(), r.source?.format?.uppercase(), tr("%s brani", r.trackCount)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = Secondary)
                        val name = r.user.name
                        if (r.user.id != server.link?.user?.id && name != null) Text(tr("Chiesto da %s", name), style = MaterialTheme.typography.bodySmall, color = Secondary)
                    }
                }
            }
            item {
                FormSection {
                    StatusCard(r)
                    if (r.status !in setOf(State.FAILED, State.CANCELLED, State.REJECTED)) Steps(r)
                    r.source?.let { s ->
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tr("Copia scelta"), style = MaterialTheme.typography.bodySmall, color = Secondary)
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
                            if (album != null) FormButton(tr("Apri e ascolta"), Icons.Filled.PlayCircle, enabled = !isActing) { navigator.push(Route.AlbumPage(album)) }
                            else FormButton(tr("Cercalo nella libreria"), Icons.Filled.Refresh, enabled = !isActing) { model.syncInBackground(); scope.launch { findInLibrary(r) } }
                            FormButton(tr("Va bene, tienilo"), Icons.Filled.Check, enabled = !isActing) { act { it.approve(r.id) } }
                            FormButton(tr("Non va bene…"), Icons.Filled.Close, destructive = true, enabled = !isActing) { asksReject = true }
                        }
                        State.FAILED -> if (r.errorCode == "already_in_library") {
                            FormButton(tr("Scarica comunque"), Icons.Filled.Download, enabled = !isActing) { act { it.retry(r.id) } }
                        } else {
                            FormButton(tr("Riprova"), Icons.Filled.Refresh, enabled = !isActing) { act { it.retry(r.id) } }
                        }
                        State.REJECTED, State.CANCELLED -> FormButton(tr("Riprova"), Icons.Filled.Refresh, enabled = !isActing) { act { it.retry(r.id) } }
                        State.DOWNLOADING -> {
                            if (r.source?.source != "import" && r.copies != null) {
                                FormButton(if (showsCopies) tr("Nascondi le copie") else tr("Cambia copia"), Icons.Filled.SwapHoriz, enabled = !isActing) { showsCopies = !showsCopies }
                            }
                            FormButton(tr("Annulla richiesta"), Icons.Filled.Close, destructive = true, enabled = !isActing) { act { it.cancel(r.id) } }
                        }
                        State.NEEDS_PICK -> {
                            FormButton(tr("Cerca di nuovo"), Icons.Filled.Search, enabled = !isActing) { act { it.retry(r.id) } }
                            FormButton(tr("Annulla richiesta"), Icons.Filled.Close, destructive = true, enabled = !isActing) { act { it.cancel(r.id) } }
                        }
                        State.QUEUED, State.SEARCHING, State.REFRESHING, State.VERIFYING ->
                            FormButton(tr("Annulla richiesta"), Icons.Filled.Close, destructive = true, enabled = !isActing) { act { it.cancel(r.id) } }
                        State.APPROVED -> if (album != null) FormButton(tr("Apri nella libreria"), Icons.Filled.LibraryMusic) { navigator.push(Route.AlbumPage(album)) }
                        State.IMPORTING, State.UNKNOWN -> {}
                    }
                    if (isActing) Loading()
                    error?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                }
            }
            val candidates = r.copies ?: r.candidates.orEmpty()
            if ((r.status == State.NEEDS_PICK || (r.status == State.DOWNLOADING && showsCopies)) && candidates.isNotEmpty()) item {
                val current = if (r.status == State.DOWNLOADING) r.source?.id else null
                FormSection(
                    if (r.copies != null) tr("Copie trovate · %s", candidates.size) else tr("Copie trovate"),
                    if (r.status == State.DOWNLOADING) tr("Tocca una copia per lasciare quella in corso e passare a questa.")
                    else tr("Meglio una con tutti i brani e un posto libero. Puoi riprovare anche una copia non riuscita."),
                ) {
                    candidates.forEach { c ->
                        val pickable = c.id != current && c.status in setOf("new", "failed")
                        val notes = listOfNotNull(RequestText.availability(c), RequestText.copyStatus(c, current))
                        val dropped = c.id != current && c.status != "new"
                        Column(Modifier.fillMaxWidth().clickable(enabled = !isActing && pickable) { act { it.pick(r.id, c.id) } }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row {
                                Text(c.folder, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                    color = if (pickable) Color.White else Secondary)
                                Text(c.format.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Secondary)
                            }
                            Text(tr("%s di %s brani · %s · %s", c.trackCount, r.trackCount, Format.bytes(c.sizeBytes), c.origin), fontSize = 13.sp,
                                color = if (c.trackCount == r.trackCount) Secondary else StatusOrange)
                            if (notes.isNotEmpty()) Text(notes.joinToString(" · "), fontSize = 13.sp, color = if (dropped) StatusOrange else Secondary)
                        }
                    }
                }
            }
            val events = r.events.orEmpty()
            if (events.isNotEmpty()) item {
                FormSection(tr("Cosa è successo")) {
                    events.reversed().forEach { e ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(RequestText.time(e.date), fontSize = 13.sp, color = Secondary, modifier = Modifier.width(44.dp))
                            Text(RequestText.event(e), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            val tracks = r.tracks.orEmpty()
            if (tracks.isNotEmpty()) item {
                Text(tr("Brani"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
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
            title = { Text(tr("Cosa non va?")) },
            text = { Text(tr("L'album viene tolto dalla libreria. Resta 30 giorni in un cestino sul server, nel caso cambiassi idea.")) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { asksReject = false; act { it.reject(id, "copia sbagliata", true) } }) { Text(tr("Prova un'altra copia")) }
                    TextButton(onClick = { asksReject = false; act { it.reject(id, null, false) } }) { Text(tr("Lascia perdere"), color = Danger) }
                    TextButton(onClick = { asksReject = false }) { Text(tr("Annulla")) }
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
        tr("Copia trovata") to r.source?.origin,
        tr("Arrivata sul server") to null,
        tr("File controllati") to (if (checks?.tracksMatch == true && checks.durationsOk == true) tr("Brani e durate corrispondono all'edizione") else null),
        tr("Messo in libreria") to when {
            checks?.jellyfinRefreshed == false -> tr("Jellyfin non ha risposto: lo troverà alla prossima scansione")
            checks?.tagged == true -> if (checks.cover == true) tr("Tag e copertina scritti") else tr("Tag scritti")
            else -> null
        },
        tr("Approvato da te") to null,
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
