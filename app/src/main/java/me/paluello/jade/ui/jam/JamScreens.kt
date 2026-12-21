package me.paluello.jade.ui.jam

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.paluello.jade.JamJoinRequest
import me.paluello.jade.core.jam.Jam
import me.paluello.jade.core.jam.JamAlbum
import me.paluello.jade.core.jam.JamEdit
import me.paluello.jade.core.jam.JamInvite
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamTrack
import me.paluello.jade.core.logic.Format
import me.paluello.jade.jam.JamGuestModel
import me.paluello.jade.jam.JamHostModel
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model
import me.paluello.jade.ui.settings.Pink
import me.paluello.jade.ui.settings.SettingsGroup
import me.paluello.jade.ui.settings.SettingsRow
import me.paluello.jade.ui.settings.SetupButton

private val SheetColor = Color(0xFF1C1C1E)
private val GroupColor = Color(0xFF2C2C2E)
private val Line = Color(0xFF38383A)

// region Impostazioni › Ascolta insieme

@Composable
fun JamScreen() {
    var showsHost by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(model.jamName) }
    val host = model.jamHost
    Page("Ascolta insieme") { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            SettingsGroup {
                SettingsRow(
                    if (host.isOpen) "Stanza aperta" else "Apri una stanza", Icons.Filled.Groups, Pink,
                    subtitle = if (host.isOpen) "${host.guests.size} in ascolto" else "Fino a 5 amici, anche da casa loro",
                ) { showsHost = true }
                if (!host.isOpen) {
                    SettingsRow("Entra con un invito", Icons.Filled.ConfirmationNumber, Color(0xFF8E8E93)) { model.jamJoin = JamJoinRequest() }
                }
            }
            SettingsGroup(
                header = "Il tuo nome nella stanza",
                footer = "Gli amici vedono questo nome accanto ai brani che aggiungi. Il relay si cambia in Impostazioni › Connessione.",
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; model.saveJamName(it) },
                    placeholder = { Text(model.session?.userName ?: "Il tuo nome") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
    if (showsHost) JamHostSheet { showsHost = false }
}

// endregion

// region Host

/** Opens the room, shows the invite (QR and link) and who is in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JamHostSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val host = model.jamHost
    var copied by remember { mutableStateOf(false) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = SheetColor) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (val status = host.status) {
                JamHostModel.Status.Off, is JamHostModel.Status.Failed -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.Groups, null, tint = Jade)
                        Text("Ascolta insieme", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Jade)
                    }
                    Text("Fino a ${Jam.MAX_GUESTS} amici sentono quello che ascolti tu, nello stesso momento, anche da casa loro. Vedono la coda e possono aggiungere, togliere e spostare i brani.")
                    Text("La musica parte da questo telefono: tienilo acceso e collegato. Se non sei a casa, si possono ascoltare solo i brani scaricati.", color = Secondary)
                    if (status is JamHostModel.Status.Failed) Text(status.message, color = StatusOrange)
                    SetupButton("Apri la stanza") { host.open() }
                }
                JamHostModel.Status.Starting -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    CircularProgressIndicator(color = Jade, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Text("Apro la stanza…")
                }
                is JamHostModel.Status.Open -> {
                    Text("Ascolta insieme", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                    QrCode(status.invite, Modifier.align(Alignment.CenterHorizontally))
                    Text("Inquadra con la fotocamera del telefono di chi vuoi invitare. Serve Jade installata.",
                        fontSize = 13.sp, color = Secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GroupColor)) {
                        ActionRow("Manda l'invito", Icons.Filled.Share) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, "Ascolta insieme su Jade")
                                .putExtra(Intent.EXTRA_TEXT, "Apri Jade, tocca \"Entra con un invito\" e incolla questo codice.\n\n${status.invite}")
                            runCatching { context.startActivity(Intent.createChooser(send, "Manda l'invito")) }
                        }
                        HorizontalDivider(color = Line)
                        ActionRow(if (copied) "Invito copiato" else "Copia l'invito", if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy) {
                            copy(context, status.invite)
                            copied = true
                        }
                    }
                    Text("L'invito vale finché la stanza è aperta.", fontSize = 13.sp, color = Secondary)
                    Text("IN ASCOLTO (${host.guests.size} DI ${Jam.MAX_GUESTS})", fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(top = 8.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GroupColor)) {
                        if (host.guests.isEmpty()) Text("Ancora nessuno", color = Secondary, modifier = Modifier.padding(16.dp))
                        host.guests.forEachIndexed { i, guest ->
                            if (i > 0) HorizontalDivider(color = Line)
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Person, null, tint = Jade, modifier = Modifier.size(20.dp))
                                Text(guest.name, modifier = Modifier.weight(1f).padding(start = 12.dp))
                                TextButton(onClick = { scope.launch { host.remove(guest) } }) { Text("Fai uscire", color = Danger) }
                            }
                        }
                    }
                    TextButton(onClick = { scope.launch { host.close() } }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Chiudi la stanza", color = Danger)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = Jade, modifier = Modifier.size(20.dp))
        Text(title, color = Jade)
    }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Invito Jade", text))
}

@Composable
private fun QrCode(text: String, modifier: Modifier = Modifier) {
    val bitmap = remember(text) {
        runCatching {
            val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0)
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
            val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
            for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
                bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
            }
            bmp.asImageBitmap()
        }.getOrNull()
    } ?: return
    Box(modifier.size(220.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp)) {
        Image(bitmap, "Codice QR dell'invito", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
    }
}

// endregion

// region Joining

/** Asks the guest's name and, when not opened from a link, the invite. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JamJoinSheet(request: JamJoinRequest, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val fromLink = request.invite != null
    var inviteText by remember { mutableStateOf(request.invite?.let { JamInvite.link(it.ticket, it.hostName ?: "") } ?: "") }
    var name by remember { mutableStateOf(model.jamName.ifBlank { model.session?.userName ?: "" }) }
    val parsed = JamInvite.parse(inviteText)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = SheetColor) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Entra con un invito", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            parsed?.hostName?.takeIf { it.isNotEmpty() }?.let { host ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Groups, null, tint = Jade)
                    Text("$host ti invita ad ascoltare insieme", color = Jade)
                }
            }
            Text("COME TI VEDONO GLI ALTRI", fontSize = 13.sp, color = Secondary)
            OutlinedTextField(value = name, onValueChange = { name = it }, placeholder = { Text("Il tuo nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (!fromLink) {
                Text("INVITO", fontSize = 13.sp, color = Secondary)
                OutlinedTextField(
                    value = inviteText, onValueChange = { inviteText = it },
                    placeholder = { Text("Incolla l'invito") },
                    minLines = 3, maxLines = 6,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (inviteText.isEmpty()) {
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.let { inviteText = it }
                    }) {
                        Icon(Icons.Filled.ContentPaste, null, tint = Jade, modifier = Modifier.size(18.dp))
                        Text("  Incolla dagli appunti", color = Jade)
                    }
                }
                Text("Chi ti invita lo trova in Ascolta insieme. Se inquadri il suo codice QR con la fotocamera, Jade si apre da sola.", fontSize = 13.sp, color = Secondary)
            }
            val invite = parsed
            val canJoin = invite != null && name.isNotBlank()
            SetupButton(if (canJoin) "Entra nella stanza" else if (invite == null) "Serve un invito valido" else "Scrivi il tuo nome", primary = canJoin) {
                if (invite == null || !canJoin) return@SetupButton
                val clean = name.trim()
                model.saveJamName(clean)
                if (model.player.isPlaying) model.player.togglePlayPause()
                onDismiss()
                model.jamGuest.join(invite, clean)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Annulla", color = Jade) }
        }
    }
}

// endregion

// region Guest

/** The room as a guest sees it: the song playing, the queue (editable) and a search in the host's library. */
@Composable
fun JamGuestScreen() {
    val guest = model.jamGuest
    var searching by remember { mutableStateOf(false) }
    BackHandler {
        if (guest.status is JamGuestModel.Status.Ended) guest.dismiss()
    }
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 72.dp, height = 48.dp), contentAlignment = Alignment.CenterStart) {
                if (guest.isActive) TextButton(onClick = { guest.leave() }) { Text("Esci", color = Danger) }
            }
            Text(guest.state?.let { "Con ${it.hostName}" } ?: "Ascolta insieme", fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box(Modifier.size(width = 72.dp, height = 48.dp), contentAlignment = Alignment.CenterEnd) {
                if (guest.state != null && guest.status == JamGuestModel.Status.Joined) {
                    IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Add, "Aggiungi", tint = Jade) }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (val status = guest.status) {
                is JamGuestModel.Status.Connecting -> Column(
                    Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    CircularProgressIndicator(color = Jade)
                    Text("Mi collego a ${status.hostName ?: "chi ti ha invitato"}…", color = Secondary)
                }
                is JamGuestModel.Status.Ended -> Column(
                    Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                ) {
                    Icon(Icons.Filled.PersonOff, null, tint = Secondary, modifier = Modifier.size(48.dp))
                    Text("Fine dell'ascolto insieme", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(status.reason, color = Secondary, textAlign = TextAlign.Center)
                    SetupButton("Chiudi") { guest.dismiss() }
                }
                else -> {
                    val state = guest.state
                    if (state != null) RoomContent(state) { searching = true }
                    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Jade) }
                }
            }
        }
    }
    if (searching) JamSearchSheet { searching = false }
}

@Composable
private fun RoomContent(state: JamRoomState, onAdd: () -> Unit) {
    val guest = model.jamGuest
    val base = (state.currentIndex ?: -1) + 1
    val upcoming = state.upcoming
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Cover(state.current?.albumId, 240)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(state.current?.name ?: "Niente in riproduzione", fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(state.current?.artist ?: "", color = Secondary)
                }
                val duration = state.current?.durationSeconds
                if (duration != null && duration > 0) {
                    var now by remember { mutableLongStateOf(guest.hostTimeNowMs) }
                    LaunchedEffect(state) { while (true) { now = guest.hostTimeNowMs; delay(1_000) } }
                    val position = minOf(state.expectedPosition(now), duration)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { (position / duration).toFloat() }, color = Jade, trackColor = Color.White.copy(alpha = 0.15f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row {
                            Text(Format.duration(position), fontSize = 12.sp, color = Secondary)
                            Spacer(Modifier.weight(1f))
                            Text(Format.duration(duration), fontSize = 12.sp, color = Secondary)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    OutlinedButton(onClick = { guest.player.toggleMute(guest.state, guest.hostTimeNowMs) }) {
                        Icon(if (guest.player.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, null, tint = Jade, modifier = Modifier.size(18.dp))
                        Text(if (guest.player.isMuted) "  Riattiva l'audio" else "  Silenzia qui", color = Jade)
                    }
                    if (!state.isPlaying) Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Pause, null, tint = Secondary, modifier = Modifier.size(18.dp))
                        Text(" In pausa", color = Secondary)
                    }
                }
                // A check line: how the phones are connected and what the player is doing.
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val problem = guest.player.problem
                    if (problem != null) {
                        Text(problem, fontSize = 12.sp, color = StatusOrange, textAlign = TextAlign.Center)
                    } else if (state.isPlaying && !guest.player.isMuted) {
                        Text(if (guest.player.isPlaying) "Musica in arrivo" else "Carico il brano…", fontSize = 12.sp, color = Secondary)
                    }
                    guest.linkInfo?.let { Text(it, fontSize = 12.sp, color = Secondary, textAlign = TextAlign.Center) }
                }
                Text(
                    "Play, pausa e salti li decide ${state.hostName}. Tu puoi cambiare la coda: tocca ⋮ accanto a un brano per spostarlo o toglierlo.",
                    fontSize = 13.sp, color = Secondary, textAlign = TextAlign.Center,
                )
            }
        }
        item { Header("Prossimi") }
        if (upcoming.isEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().clickable(onClick = onAdd).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Add, null, tint = Jade)
                    Text("  Aggiungi un brano", color = Jade)
                }
            }
        }
        itemsIndexed(upcoming, key = { i, t -> "$i-${t.id}" }) { offset, track ->
            val position = base + offset
            UpcomingRow(track, state.addedBy.getOrNull(position), offset, upcoming.size, position)
        }
        item { Header("In ascolto") }
        item { PersonRow("${state.hostName} (ospita)", Icons.Filled.Home) }
        items(state.guests, key = { it.id }) { person ->
            PersonRow(if (person.id == guest.myId) "${person.name} (tu)" else person.name, Icons.Filled.Person)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun Header(title: String) {
    Text(title.uppercase(), fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))
}

@Composable
private fun PersonRow(name: String, icon: ImageVector) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = Jade, modifier = Modifier.size(20.dp))
        Text(name)
    }
}

/** A song after the one playing: the same moves as in your own queue. */
@Composable
private fun UpcomingRow(track: JamTrack, addedBy: String?, offset: Int, count: Int, position: Int) {
    val guest = model.jamGuest
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TrackText(track, addedBy, Modifier.weight(1f))
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Altro", tint = Secondary) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (offset > 0) {
                    DropdownMenuItem(text = { Text("Suona dopo questo") }, onClick = { menu = false; guest.send(JamEdit.Move(offset, 0, track.id)) })
                    DropdownMenuItem(text = { Text("Sposta su") }, onClick = { menu = false; guest.send(JamEdit.Move(offset, offset - 1, track.id)) })
                }
                if (offset < count - 1) {
                    DropdownMenuItem(text = { Text("Sposta giù") }, onClick = { menu = false; guest.send(JamEdit.Move(offset, offset + 2, track.id)) })
                }
                DropdownMenuItem(text = { Text("Togli dalla coda", color = Danger) }, onClick = { menu = false; guest.send(JamEdit.Remove(position, track.id)) })
            }
        }
    }
}

@Composable
private fun TrackText(track: JamTrack, addedBy: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            track.artist?.let { Text(it, fontSize = 13.sp, color = Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
            addedBy?.let { Text(" · aggiunta da $it", fontSize = 13.sp, color = Jade.copy(alpha = 0.8f), maxLines = 1) }
        }
    }
}

@Composable
private fun Cover(albumId: String?, size: Int) {
    val data = albumId?.let { model.jamGuest.covers[it] }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        if (data != null) AsyncImage(model = data, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Filled.MusicNote, null, tint = Secondary, modifier = Modifier.size(54.dp))
    }
}

/** Search in the host's library; a song or an album goes next or at the end of the queue. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JamSearchSheet(onDismiss: () -> Unit) {
    val guest = model.jamGuest
    var text by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf<List<JamTrack>>(emptyList()) }
    var albums by remember { mutableStateOf<List<JamAlbum>>(emptyList()) }
    var added by remember { mutableStateOf<String?>(null) }
    var album by remember { mutableStateOf<JamAlbum?>(null) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(text) {
        // Empty: the host's latest albums, to pick from without typing.
        if (text.isNotEmpty()) delay(300)
        val (foundTracks, foundAlbums) = guest.search(text)
        tracks = foundTracks
        albums = foundAlbums
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = SheetColor) {
        val open = album
        if (open != null) {
            BackHandler { album = null }
            AlbumTracks(open, onBack = { album = null }) { added = it; album = null }
            return@ModalBottomSheet
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Aggiungi", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Fine", color = Jade) }
        }
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text("Brani, album, artisti") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
        added?.let {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = Jade, modifier = Modifier.size(18.dp))
                Text("  $it", color = Jade)
            }
        }
        if (tracks.isEmpty() && albums.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Search, null, tint = Secondary, modifier = Modifier.size(40.dp))
                if (text.isEmpty()) {
                    Text("Cerca nella musica di ${guest.state?.hostName ?: "chi ospita"}", fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Text("Brani, album e artisti della sua libreria.", color = Secondary, textAlign = TextAlign.Center)
                } else {
                    Text("Nessun risultato per \"$text\"", fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().height(520.dp)) {
            if (albums.isNotEmpty()) {
                item { Header(if (text.isEmpty()) "Aggiunti di recente" else "Album") }
                items(albums, key = { "a-" + it.id }) { a ->
                    Column(Modifier.fillMaxWidth().clickable { album = a }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(a.artist, a.year?.toString()).joinToString(" · "), fontSize = 13.sp, color = Secondary, maxLines = 1)
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                item { Header("Brani") }
                items(tracks, key = { "t-" + it.id }) { track ->
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Row(Modifier.fillMaxWidth().clickable { menu = true }.padding(horizontal = 20.dp, vertical = 8.dp)) { TrackText(track) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Riproduci dopo") }, onClick = {
                                menu = false
                                guest.send(JamEdit.Add(listOf(track), next = true))
                                added = "\"${track.name}\" suona dopo questo"
                            })
                            DropdownMenuItem(text = { Text("Aggiungi in fondo") }, onClick = {
                                menu = false
                                guest.send(JamEdit.Add(listOf(track), next = false))
                                added = "\"${track.name}\" aggiunta in coda"
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumTracks(album: JamAlbum, onBack: () -> Unit, onAdded: (String) -> Unit) {
    val guest = model.jamGuest
    var tracks by remember(album.id) { mutableStateOf<List<JamTrack>?>(null) }
    LaunchedEffect(album.id) { tracks = guest.tracksOfAlbum(album.id) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") }
        Text(album.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
    val list = tracks
    if (list == null) {
        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Jade) }
        return
    }
    LazyColumn(Modifier.fillMaxWidth().height(560.dp)) {
        item {
            Column(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { guest.send(JamEdit.Add(list, next = false)); onAdded("\"${album.name}\" aggiunto in coda") }) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, tint = Jade)
                    Text("  Aggiungi tutto in coda", color = Jade)
                }
                TextButton(onClick = { guest.send(JamEdit.Add(list, next = true)); onAdded("\"${album.name}\" suona dopo questo") }) {
                    Icon(Icons.Filled.SkipNext, null, tint = Jade)
                    Text("  Riproduci tutto dopo", color = Jade)
                }
            }
        }
        items(list, key = { it.id }) { track ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    guest.send(JamEdit.Add(listOf(track), next = false))
                    onAdded("\"${track.name}\" aggiunta in coda")
                }.padding(horizontal = 20.dp, vertical = 8.dp),
            ) { TrackText(track) }
        }
        item { Text("Tocca un brano per aggiungerlo in coda.", fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(20.dp)) }
    }
}

// endregion
