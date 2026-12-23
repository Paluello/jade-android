package me.paluello.jade.ui.server

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.paluello.jade.AppModel
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.core.logic.LocalMix
import me.paluello.jade.core.logic.MixCalendar
import me.paluello.jade.core.server.JadeServerError
import me.paluello.jade.core.server.MixOptions
import me.paluello.jade.core.server.MixSeed
import me.paluello.jade.core.server.MixSummary
import me.paluello.jade.core.server.SuggestedTrack
import me.paluello.jade.data.Track
import me.paluello.jade.ui.ArtColors
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.DownloadButton
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Loading
import me.paluello.jade.ui.MenuItem
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.PlayButtons
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.TrackRow
import me.paluello.jade.ui.model
import java.time.Instant
import java.time.ZoneId

/** A mix as Home shows it: from Jade-Server (`/mixes`), from its older suggestions, or made on the device. */
data class HomeMix(
    val id: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val description: String,
    val mood: String?,
    val source: Source,
    /** Albums for the covers on the card, at most 3. */
    val coverAlbumIds: List<String>,
    val songs: List<MixSong>,
    val trackCount: Int,
) {
    enum class Source {
        /** A mix of `/mixes`: its songs are fetched when it opens. */
        SERVER,
        /** Made from `/suggestions/for-you` or `/rediscover` (servers without mixes): songs already here. */
        SUGGESTIONS,
        /** Made on the device ([LocalMix]): songs already here. */
        LOCAL,
    }

    /** Whether the songs came from Jade-Server, so "Non mi interessa" makes sense. */
    val canHide: Boolean get() = source != Source.LOCAL
    /** "Altri brani così": Jade-Server can make these again with other songs. */
    val canRefresh: Boolean get() = source == Source.SERVER && kind in setOf("today", "taste", "weekly", "custom")
    /** Sent with the plays, so Jade-Server learns what gets skipped in its own mixes. */
    val playContext: String? get() = if (source == Source.SERVER) "mix:$id" else null
    /** Mixes made with "Crea un mix" can be deleted. */
    val canDelete: Boolean get() = source == Source.SERVER && kind == "custom"
}

data class MixSong(val track: Track, val reason: String?)

/** Colours of the mix cards: from the mood when the server gives one, otherwise from the kind. All dark enough for white text. */
object MixColors {
    private val blue = Color(0.17f, 0.23f, 0.56f)
    private val orange = Color(0.76f, 0.25f, 0.05f)
    private val teal = Color(0.04f, 0.45f, 0.52f)
    private val violet = Color(0.37f, 0.24f, 0.77f)
    private val wine = Color(0.65f, 0.12f, 0.30f)
    private val green = Color(0.17f, 0.48f, 0.24f)

    private val byMood = mapOf("chill" to blue, "energy" to orange, "focus" to teal, "melancholy" to violet, "party" to wine)
    private val byKind = mapOf(
        "daily" to blue, "today" to blue, "taste" to teal, "on-repeat" to orange, "custom" to violet, "time-of-day" to blue,
        "genre-top" to orange, "top" to orange, "rediscover" to green, "weekly" to wine, "liked" to violet, "mood" to teal,
    )

    fun color(mix: HomeMix): Color = mix.mood?.let { byMood[it] } ?: byKind[mix.kind] ?: ArtColors.color(mix.id)
}

// region Loading

/**
 * Home's mixes, today's first. Jade-Server's when it has them; otherwise made from its suggestions and the library;
 * without the server, made on the device. The second value is true while the server doesn't know you yet.
 */
suspend fun AppModel.loadHomeMixes(): Pair<List<HomeMix>, Boolean> {
    if (isOffline) return emptyList<HomeMix>() to false
    if (jadeServer.isConnected) {
        val summaries = runCatching { jadeServer.mixes() }.getOrNull()
        if (summaries != null) {
            val ready = summaries.filter { it.isReady }.toMutableList()
            val featured = ready.indexOfFirst { it.featured == true }
            if (featured > 0) ready.add(0, ready.removeAt(featured))
            val learning = summaries.any { it.status == "learning" }
            if (ready.isNotEmpty()) return ready.map { homeMix(it) } to learning
            if (learning) return localHomeMixes() to true
        }
        return mixesFromSuggestions()
    }
    return localHomeMixes() to false
}

/** Songs of a server mix, matched to the library (songs not synced yet are left out). */
suspend fun AppModel.songs(ofMix: String): List<MixSong> = mixSongs(jadeServer.mix(ofMix).tracks)

suspend fun AppModel.mixSongs(suggested: List<SuggestedTrack>): List<MixSong> {
    val reasons = mutableMapOf<String, String?>()
    suggested.forEach { if (it.trackId !in reasons) reasons[it.trackId] = it.because.text }
    val tracks = runCatching { library?.tracks(suggested.map { it.trackId }) }.getOrNull().orEmpty()
    return tracks.map { MixSong(it, reasons[it.id]) }
}

private suspend fun AppModel.homeMix(summary: MixSummary): HomeMix {
    val covers = runCatching { library?.tracks(summary.coverTrackIds.orEmpty()) }.getOrNull().orEmpty().mapNotNull { it.albumId }
    return HomeMix(summary.id, summary.kind, summary.title, summary.subtitle.orEmpty(), summary.description.orEmpty(), summary.mood,
        HomeMix.Source.SERVER, covers.distinct().take(3), emptyList(), summary.trackCount ?: 0)
}

private fun homeMix(local: LocalMix<Track>) = HomeMix(
    local.id, local.kind.raw, local.title, local.subtitle, local.description, null, HomeMix.Source.LOCAL,
    local.songs.mapNotNull { it.track.albumId }.distinct().take(3), local.songs.map { MixSong(it.track, it.reason) }, local.songs.size,
)

private suspend fun AppModel.localHomeMixes(): List<HomeMix> =
    runCatching { library?.localMixes() }.getOrNull().orEmpty().map(::homeMix)

/** Servers without `/mixes`: "Per te" becomes today's mix and "Riscopri" a mix, with the device's own after them. */
private suspend fun AppModel.mixesFromSuggestions(): Pair<List<HomeMix>, Boolean> {
    val mixes = mutableListOf<HomeMix>()
    var learning = false
    runCatching { jadeServer.forYou() }.getOrNull()?.let { list ->
        learning = list.isLearning
        val picked = mixSongs(list.tracks)
        if (picked.size >= 5) {
            mixes += HomeMix("server-for-you", "daily", MixCalendar.title(Instant.now(), ZoneId.systemDefault()), tr("Il tuo mix di oggi"),
                tr("Scelto da Jade-Server in base a quello che ascolti. Cambia ogni giorno."), null, HomeMix.Source.SUGGESTIONS,
                picked.mapNotNull { it.track.albumId }.distinct().take(3), picked, picked.size)
        }
    }
    runCatching { jadeServer.rediscover() }.getOrNull()?.let { list ->
        val picked = mixSongs(list.tracks)
        if (picked.size >= 5) {
            mixes += HomeMix("server-rediscover", "rediscover", tr("Riscopri"), tr("Li amavi, non li senti da un po'"),
                tr("Brani che hai ascoltato tanto e poi lasciato lì."), null, HomeMix.Source.SUGGESTIONS,
                picked.mapNotNull { it.track.albumId }.distinct().take(3), picked, picked.size)
        }
    }
    val taken = mixes.map { it.kind }.toSet()
    val local = localHomeMixes().filter { it.kind !in taken && (mixes.isEmpty() || it.kind != "daily") }
    return (mixes + local) to learning
}

// endregion

// region Home

/** Home's "Per te": today's mix big at the top, the others smaller under it. [reload] runs after "Crea un mix". */
@Composable
fun MixesSection(mixes: List<HomeMix>, reload: suspend () -> Unit) {
    val today = mixes.firstOrNull() ?: return
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    // "Crea un mix" needs Jade-Server's mixes (1.6 or newer).
    val canCreate = mixes.any { it.source == HomeMix.Source.SERVER }

    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        MixHeroCard(today, Modifier.padding(horizontal = 16.dp))
        if (mixes.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Altri mix per te"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(mixes.drop(1), key = { it.id }) { mix -> MixCard(mix) { navigator.push(Route.MixPage(mix)) } }
                }
            }
        }
        if (canCreate) {
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .dashedBorder(Secondary, 14.dp)
                    .clickable { creating = true },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, null, tint = Jade, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Crea un mix dal tuo umore"), color = Jade, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
    }
    if (creating) CreateMixSheet(onDismiss = { creating = false; scope.launch { reload() } })
}

private fun Modifier.dashedBorder(color: Color, radius: Dp) = drawBehind {
    val r = radius.toPx()
    drawRoundRect(color, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
        cornerRadius = CornerRadius(r, r))
}

/** Three covers fanned out, slightly turned, as on the mix cards. */
@Composable
private fun CoverFan(albumIds: List<String>, size: Dp, modifier: Modifier = Modifier) {
    Row(modifier.rotate(-8f), horizontalArrangement = Arrangement.spacedBy(size * 0.09f)) {
        albumIds.forEach { id ->
            Artwork(id, null, Modifier.size(size).shadow(6.dp, RoundedCornerShape(size * 0.1f)), cornerRadius = size * 0.1f, pixelSize = 240)
        }
    }
}

@Composable
private fun MixTitle(text: String, size: TextUnit, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = size, lineHeight = size * 1.08f, fontWeight = FontWeight.Black, color = Color.White,
        maxLines = 2, overflow = TextOverflow.Ellipsis, letterSpacing = 0.5.sp)
}

/** Today's mix: the whole width, its title and why it exists, and a play button. */
@Composable
fun MixHeroCard(mix: HomeMix, modifier: Modifier = Modifier) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(false) }

    fun play() {
        if (starting) return
        starting = true
        scope.launch {
            var songs = mix.songs
            if (songs.isEmpty() && mix.source == HomeMix.Source.SERVER) songs = runCatching { model.songs(mix.id) }.getOrNull().orEmpty()
            if (songs.isNotEmpty()) model.play(songs.map { it.track }, context = mix.playContext)
            starting = false
        }
    }

    Box(modifier.fillMaxWidth().height(230.dp)) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(MixColors.color(mix))
                .clickable { navigator.push(Route.MixPage(mix)) }
                .semantics { contentDescription = tr("%s, il tuo mix di oggi", mix.title) },
        ) {
            CoverFan(mix.coverAlbumIds, 64.dp, Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = 22.dp))
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text(tr("IL TUO MIX DI OGGI"), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.weight(1f))
                MixTitle(mix.title, 30.sp)
                Spacer(Modifier.height(6.dp))
                Text(mix.description.ifEmpty { mix.subtitle }, fontSize = 15.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 70.dp))
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).size(52.dp).clip(CircleShape).background(Jade)
                .clickable { play() }.semantics { contentDescription = tr("Riproduci %s", mix.title) },
            contentAlignment = Alignment.Center,
        ) {
            if (starting) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.dp)
            else Icon(Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(28.dp))
        }
    }
}

/** One of the other mixes: a square card with its title, the subtitle under it. */
@Composable
fun MixCard(mix: HomeMix, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(140.dp).clip(RoundedCornerShape(14.dp)).background(MixColors.color(mix))) {
            CoverFan(mix.coverAlbumIds.take(2), 46.dp, Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = 14.dp))
            MixTitle(mix.title, 17.sp, Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
        Text(mix.subtitle, fontSize = 13.sp, color = Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// endregion

// region Open mix

/** An open mix: its colour and covers, why it exists, then the songs, each with the reason it was picked. */
@Composable
fun MixDetailScreen(mix: HomeMix) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var songs by remember(mix.id) { mutableStateOf(mix.songs) }
    var failed by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val tracks = songs.map { it.track }

    LaunchedEffect(mix.id) {
        if (songs.isNotEmpty() || mix.source != HomeMix.Source.SERVER) return@LaunchedEffect
        try { songs = model.songs(mix.id) } catch (e: Exception) { failed = true }
    }

    /** "Non mi interessa": the song (or every song of its artist) leaves the mix at once. */
    fun hide(song: MixSong, wholeArtist: Boolean) {
        val track = song.track
        val artist = track.albumArtistName ?: track.artistNames ?: ""
        songs = if (wholeArtist) songs.filterNot { (it.track.albumArtistName ?: it.track.artistNames ?: "") == artist }
        else songs.filterNot { it.track.id == track.id }
        scope.launch {
            runCatching {
                if (wholeArtist) model.jadeServer.hide("artist", artist, artist)
                else model.jadeServer.hide("track", track.id, "${track.name} · $artist")
            }
        }
    }

    val meta = buildList {
        add(Format.songs(if (songs.isEmpty()) mix.trackCount else songs.size))
        if (songs.isNotEmpty()) add(Format.totalMinutes(tracks.map { it.durationSeconds }))
        if (mix.source == HomeMix.Source.LOCAL) add(tr("Fatto da Jade sul telefono"))
    }.joinToString(" · ")

    Page(mix.title, actions = {
        DownloadButton(tracks)
        Box {
            IconButton(onClick = { menu = true }, enabled = tracks.isNotEmpty() || mix.canDelete) { Icon(Icons.Filled.MoreHoriz, tr("Altro")) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (tracks.isNotEmpty()) {
                    MenuItem(tr("Riproduci dopo"), Icons.AutoMirrored.Filled.QueueMusic) { menu = false; model.playNext(tracks) }
                    MenuItem(tr("Aggiungi in coda"), Icons.AutoMirrored.Filled.PlaylistAdd) { menu = false; model.addToQueue(tracks) }
                }
                if (mix.canDelete) MenuItem(tr("Elimina mix"), Icons.Filled.Delete, destructive = true) {
                    menu = false
                    scope.launch { runCatching { model.jadeServer.deleteMix(mix.id) }; navigator.pop() }
                }
            }
        }
    }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(20.dp)).background(MixColors.color(mix))
                            .semantics(mergeDescendants = true) { heading(); contentDescription = mix.title },
                    ) {
                        CoverFan(mix.coverAlbumIds, 84.dp, Modifier.align(Alignment.TopEnd).offset(x = 20.dp, y = 30.dp))
                        MixTitle(mix.title, 34.sp, Modifier.align(Alignment.BottomStart).padding(16.dp))
                    }
                    if (mix.description.isNotEmpty()) Text(mix.description, fontSize = 15.sp)
                    Text(meta, fontSize = 13.sp, color = Secondary)
                    PlayButtons(tracks, context = mix.playContext)
                }
            }
            if (songs.isEmpty()) item {
                if (failed) EmptyState(tr("Mix non disponibile"), Icons.Filled.WifiOff, tr("Jade-Server non risponde. Riprova tra poco."))
                else Loading()
            }
            items(songs, key = { it.track.id }) { song ->
                TrackRow(
                    song.track, tracks, showsCover = true,
                    onTap = { model.play(tracks, tracks.indexOfFirst { it.id == song.track.id }.coerceAtLeast(0), context = mix.playContext) },
                    note = song.reason,
                    onHide = if (mix.canHide && model.jadeServer.isConnected) { whole -> hide(song, whole) } else null,
                )
            }
            if (mix.canRefresh && songs.isNotEmpty()) item {
                OutlinedButton(
                    onClick = {
                        refreshing = true
                        scope.launch {
                            runCatching { model.jadeServer.refreshMix(mix.id) }.getOrNull()?.let { detail ->
                                val fresh = model.mixSongs(detail.tracks)
                                if (fresh.isNotEmpty()) songs = fresh
                            }
                            refreshing = false
                        }
                    },
                    enabled = !refreshing,
                    modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (refreshing) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(tr("Altri brani così"), fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

// endregion

// region Create

private enum class MixStart { LIBRARY, GENRE, TOP }

/** "Crea un mix": how you feel, where to start from, how long. Jade-Server makes it (kept 7 days) and it starts playing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateMixSheet(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var options by remember { mutableStateOf<MixOptions?>(null) }
    var mood by remember { mutableStateOf<String?>(null) }
    var start by remember { mutableStateOf(MixStart.LIBRARY) }
    var genre by remember { mutableStateOf<String?>(null) }
    var minutes by remember { mutableStateOf(60) }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            val loaded = model.jadeServer.mixOptions()
            options = loaded
            minutes = if (60 in loaded.minutes) 60 else loaded.minutes.firstOrNull() ?: 60
        } catch (e: Exception) {
            problem = tr("Jade-Server non risponde, o è una versione che non sa ancora creare mix.")
        }
    }

    fun create() {
        working = true
        problem = null
        val seed: MixSeed? = when (start) {
            MixStart.LIBRARY -> null
            MixStart.GENRE -> genre?.let { MixSeed.Genre(it) }
            MixStart.TOP -> MixSeed.Top
        }
        scope.launch {
            try {
                val detail = model.jadeServer.createMix(mood, seed, minutes)
                val songs = model.mixSongs(detail.tracks)
                if (songs.isEmpty()) {
                    problem = tr("Il mix è vuoto: i brani non sono ancora nella libreria del telefono. Aggiorna la libreria e riprova.")
                } else {
                    model.play(songs.map { it.track }, context = "mix:${detail.id}")
                    onDismiss()
                }
            } catch (e: JadeServerError.Api) {
                problem = when (e.code) {
                    "learning" -> tr("Jade-Server non conosce ancora abbastanza i tuoi ascolti. Ascolta un po' di musica e riprova.")
                    "nothing_found" -> tr("Non ho trovato brani adatti. Prova un altro umore o un altro genere.")
                    else -> e.apiMessage
                }
            } catch (e: Exception) {
                problem = tr("Jade-Server non risponde. Riprova tra poco.")
            }
            working = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF1C1C1E)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Crea un mix"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(tr("Annulla")) }
            }
            val loaded = options
            if (loaded != null) {
                ChipGroup(tr("Come ti senti?")) {
                    loaded.moods.forEach { item -> Chip(item.name, mood == item.key) { mood = if (mood == item.key) null else item.key } }
                }
                ChipGroup(tr("Da dove parto?")) {
                    Chip(tr("Tutta la libreria"), start == MixStart.LIBRARY) { start = MixStart.LIBRARY }
                    if (loaded.genres.isNotEmpty()) Chip(tr("Un genere"), start == MixStart.GENRE) {
                        start = MixStart.GENRE
                        if (genre == null) genre = loaded.genres.first().key
                    }
                    Chip(tr("I miei più ascoltati"), start == MixStart.TOP) { start = MixStart.TOP }
                }
                if (start == MixStart.GENRE) ChipGroup(tr("Quale genere?")) {
                    loaded.genres.forEach { item -> Chip(item.name, genre == item.key) { genre = item.key } }
                }
                ChipGroup(tr("Quanto dura?")) {
                    loaded.minutes.forEach { value -> Chip(length(value), minutes == value) { minutes = value } }
                }
                problem?.let { Text(it, color = Color(0xFFFF453A), fontSize = 15.sp) }
                Button(
                    onClick = ::create, enabled = !working, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Jade, contentColor = Color.Black),
                ) {
                    if (working) { CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(tr("Crea e ascolta"), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                }
                Text(tr("Il mix resta in Home per una settimana."), fontSize = 13.sp, color = Secondary,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            } else if (problem != null) {
                EmptyState(tr("Non riesco a creare mix"), Icons.Filled.WifiOff, problem)
            } else {
                Loading(Modifier.heightIn(min = 200.dp))
            }
        }
    }
}

private fun length(minutes: Int): String = when {
    minutes < 60 -> tr("%s min", minutes)
    minutes == 60 -> tr("1 ora")
    minutes % 60 == 0 -> tr("%s ore", minutes / 60)
    else -> tr("%s h %s min", minutes / 60, minutes % 60)
}

@Composable
private fun ChipGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Chip(title: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minHeight = 44.dp).clip(CircleShape)
            .background(if (selected) Jade else Color.Transparent)
            .then(if (selected) Modifier else Modifier.border(1.dp, Secondary.copy(alpha = 0.4f), CircleShape))
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = if (selected) Color.Black else Color.White)
    }
}

// endregion
