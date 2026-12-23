package me.paluello.jade.ui.jam

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaRouter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.paluello.jade.JamJoinRequest
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jam.Jam
import me.paluello.jade.core.jam.JamAlbum
import me.paluello.jade.core.jam.JamEdit
import me.paluello.jade.core.jam.JamInvite
import me.paluello.jade.core.jam.JamTrack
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
    val inJam = model.jamGuest.isActive
    Page(tr("Ascolta insieme")) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            SettingsGroup(footer = if (inJam) tr("Sei già in una Jam: la trovi nel lettore.") else null) {
                if (!inJam) SettingsRow(
                    if (host.isOpen) tr("Stanza aperta") else tr("Apri una stanza"), Icons.Filled.Groups, Pink,
                    subtitle = if (host.isOpen) tr("%s in ascolto", host.guests.size) else tr("Fino a 5 amici, anche da casa loro"),
                ) { showsHost = true }
                if (!host.isOpen && !inJam) {
                    SettingsRow(tr("Entra con un invito"), Icons.Filled.ConfirmationNumber, Color(0xFF8E8E93)) { model.jamJoin = JamJoinRequest() }
                }
            }
            SettingsGroup(
                header = tr("Il tuo nome nella stanza"),
                footer = tr("Gli amici vedono questo nome accanto ai brani che aggiungi. Il relay si cambia in Impostazioni › Connessione."),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; model.saveJamName(it) },
                    placeholder = { Text(model.session?.userName ?: tr("Il tuo nome")) },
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
                        Text(tr("Ascolta insieme"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Jade)
                    }
                    Text(tr("Fino a %s amici sentono quello che ascolti tu, nello stesso momento, anche da casa loro. Vedono la coda e possono aggiungere, togliere e spostare i brani.", Jam.MAX_GUESTS))
                    Text(tr("La musica parte da questo telefono: tienilo acceso e collegato. Se non sei a casa, si possono ascoltare solo i brani scaricati."), color = Secondary)
                    if (status is JamHostModel.Status.Failed) Text(status.message, color = StatusOrange)
                    SetupButton(tr("Apri la stanza")) { host.open() }
                }
                JamHostModel.Status.Starting -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    CircularProgressIndicator(color = Jade, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Text(tr("Apro la stanza…"))
                }
                is JamHostModel.Status.Open -> {
                    Text(tr("Ascolta insieme"), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
                    QrCode(status.invite, Modifier.align(Alignment.CenterHorizontally))
                    Text(tr("Inquadra con la fotocamera del telefono di chi vuoi invitare. Serve Jade installata."),
                        fontSize = 13.sp, color = Secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GroupColor)) {
                        ActionRow(tr("Manda l'invito"), Icons.Filled.Share) {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, tr("Ascolta insieme su Jade"))
                                .putExtra(Intent.EXTRA_TEXT, tr("Apri Jade, tocca \"Entra con un invito\" e incolla questo codice.\n\n%s", status.invite))
                            runCatching { context.startActivity(Intent.createChooser(send, tr("Manda l'invito"))) }
                        }
                        HorizontalDivider(color = Line)
                        ActionRow(if (copied) tr("Invito copiato") else tr("Copia l'invito"), if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy) {
                            copy(context, status.invite)
                            copied = true
                        }
                    }
                    Text(tr("L'invito vale finché la stanza è aperta."), fontSize = 13.sp, color = Secondary)
                    Text(tr("IN ASCOLTO (%s DI %s)", host.guests.size, Jam.MAX_GUESTS), fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(top = 8.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GroupColor)) {
                        if (host.guests.isEmpty()) Text(tr("Ancora nessuno"), color = Secondary, modifier = Modifier.padding(16.dp))
                        host.guests.forEachIndexed { i, guest ->
                            if (i > 0) HorizontalDivider(color = Line)
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Person, null, tint = Jade, modifier = Modifier.size(20.dp))
                                Text(guest.name, modifier = Modifier.weight(1f).padding(start = 12.dp))
                                TextButton(onClick = { scope.launch { host.remove(guest) } }) { Text(tr("Fai uscire"), color = Danger) }
                            }
                        }
                    }
                    Text(tr("AUDIO SU QUESTO TELEFONO"), fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(top = 8.dp))
                    HostAudioRow()
                    TextButton(onClick = { scope.launch { host.close() } }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(tr("Chiudi la stanza"), color = Danger)
                    }
                }
            }
        }
    }
}

/**
 * What this phone's own player is doing and where the sound goes, for when the friends hear the music and
 * the host doesn't.
 */
@Composable
private fun HostAudioRow() {
    val context = LocalContext.current
    val player = model.player
    var output by remember { mutableStateOf("") }
    var isSilent by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val router = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as MediaRouter
        while (true) {
            isSilent = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
            output = runCatching { router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO).getName(context)?.toString() }.getOrNull().orEmpty()
            delay(2_000)
        }
    }
    val error = player.playbackError
    val (text, warns) = when {
        player.current == null -> tr("Niente in riproduzione: scegli un brano") to false
        error != null -> tr("Non si sente: %s", error) to true
        !player.isPlaying -> tr("In pausa") to false
        player.isStalled -> tr("Carico il brano…") to false
        isSilent -> tr("Il volume è a zero") to true
        output.isEmpty() -> tr("In riproduzione") to false
        else -> tr("Si sente da: %s", output) to false
    }
    Text(text, color = if (warns) StatusOrange else Secondary,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GroupColor).padding(16.dp))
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
    clipboard.setPrimaryClip(ClipData.newPlainText(tr("Invito Jade"), text))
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
        Image(bitmap, tr("Codice QR dell'invito"), Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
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
            Text(tr("Entra con un invito"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            parsed?.hostName?.takeIf { it.isNotEmpty() }?.let { host ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Groups, null, tint = Jade)
                    Text(tr("%s ti invita ad ascoltare insieme", host), color = Jade)
                }
            }
            Text(tr("COME TI VEDONO GLI ALTRI"), fontSize = 13.sp, color = Secondary)
            OutlinedTextField(value = name, onValueChange = { name = it }, placeholder = { Text(tr("Il tuo nome")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (!fromLink) {
                Text(tr("INVITO"), fontSize = 13.sp, color = Secondary)
                OutlinedTextField(
                    value = inviteText, onValueChange = { inviteText = it },
                    placeholder = { Text(tr("Incolla l'invito")) },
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
                        Text(tr("  Incolla dagli appunti"), color = Jade)
                    }
                }
                Text(tr("Chi ti invita lo trova in Ascolta insieme. Se inquadri il suo codice QR con la fotocamera, Jade si apre da sola."), fontSize = 13.sp, color = Secondary)
            }
            val invite = parsed
            val canJoin = invite != null && name.isNotBlank()
            SetupButton(if (canJoin) tr("Entra nella stanza") else if (invite == null) tr("Serve un invito valido") else tr("Scrivi il tuo nome"), primary = canJoin) {
                if (invite == null || !canJoin) return@SetupButton
                val clean = name.trim()
                model.saveJamName(clean)
                if (model.player.isPlaying) model.player.togglePlayPause()
                onDismiss()
                model.jamGuest.join(invite, clean)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Annulla"), color = Jade) }
        }
    }
}

// endregion

// region Guest

@Composable
private fun Header(title: String) {
    Text(title.uppercase(), fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))
}

/** Search in the host's library; a song or an album goes next or at the end of the queue. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JamSearchSheet(onDismiss: () -> Unit) {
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
            Text(tr("Aggiungi"), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(tr("Fine"), color = Jade) }
        }
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text(tr("Brani, album, artisti")) }, singleLine = true,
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
                    Text(tr("Cerca nella musica di %s", guest.state?.hostName ?: tr("chi ospita")), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Text(tr("Brani, album e artisti della sua libreria."), color = Secondary, textAlign = TextAlign.Center)
                } else {
                    Text(tr("Nessun risultato per \"%s\"", text), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().height(520.dp)) {
            if (albums.isNotEmpty()) {
                item { Header(if (text.isEmpty()) tr("Aggiunti di recente") else tr("Album")) }
                items(albums, key = { "a-" + it.id }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { album = a }.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        JamArtwork(a.id, Modifier.size(44.dp), 4.dp)
                        Column {
                            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(a.artist, a.year?.toString()).joinToString(" · "), fontSize = 13.sp, color = Secondary, maxLines = 1)
                        }
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                item { Header(tr("Brani")) }
                items(tracks, key = { "t-" + it.id }) { track ->
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Row(Modifier.fillMaxWidth().clickable { menu = true }.padding(horizontal = 20.dp, vertical = 8.dp)) { JamTrackRow(track) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(tr("Riproduci dopo")) }, onClick = {
                                menu = false
                                guest.send(JamEdit.Add(listOf(track), next = true))
                                added = tr("\"%s\" suona dopo questo", track.name)
                            })
                            DropdownMenuItem(text = { Text(tr("Aggiungi in fondo")) }, onClick = {
                                menu = false
                                guest.send(JamEdit.Add(listOf(track), next = false))
                                added = tr("\"%s\" aggiunta in coda", track.name)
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
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Indietro")) }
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
                TextButton(onClick = { guest.send(JamEdit.Add(list, next = false)); onAdded(tr("\"%s\" aggiunto in coda", album.name)) }) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, tint = Jade)
                    Text(tr("  Aggiungi tutto in coda"), color = Jade)
                }
                TextButton(onClick = { guest.send(JamEdit.Add(list, next = true)); onAdded(tr("\"%s\" suona dopo questo", album.name)) }) {
                    Icon(Icons.Filled.SkipNext, null, tint = Jade)
                    Text(tr("  Riproduci tutto dopo"), color = Jade)
                }
            }
        }
        items(list, key = { it.id }) { track ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    guest.send(JamEdit.Add(listOf(track), next = false))
                    onAdded(tr("\"%s\" aggiunta in coda", track.name))
                }.padding(horizontal = 20.dp, vertical = 8.dp),
            ) { JamTrackRow(track) }
        }
        item { Text(tr("Tocca un brano per aggiungerlo in coda."), fontSize = 13.sp, color = Secondary, modifier = Modifier.padding(20.dp)) }
    }
}

// endregion
