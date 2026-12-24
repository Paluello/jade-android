package me.paluello.jade.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.server.JadeBridge
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.JadeServerError
import me.paluello.jade.server.JadeServerModel.Discovery
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusGreen
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model

/** What a greyed-out Jade-Server page explains when tapped. */
enum class JadeServerFeature(val icon: ImageVector, val color: Color) {
    SUGGESTIONS(Icons.Filled.AutoAwesome, Purple),
    CHECKUP(Icons.Filled.Verified, Orange),
    ONLINE(Icons.Filled.Language, Blue),
    REQUESTS(Icons.Filled.Inbox, Color(0xFF8E8E93));

    val title: String
        get() = when (this) {
            SUGGESTIONS -> tr("I suggerimenti arrivano da Jade-Server")
            CHECKUP -> tr("Il controllo della libreria lo fa Jade-Server")
            ONLINE -> tr("La ricerca online passa da Jade-Server")
            REQUESTS -> tr("Le richieste di album passano da Jade-Server")
        }

    val text: String
        get() = when (this) {
            SUGGESTIONS -> tr("Jade-Server tiene i tuoi ascolti a casa tua e da lì propone musica simile. Per vederli, collega il tuo Jade-Server: ci vuole un minuto.")
            CHECKUP -> tr("Jade-Server guarda le cartelle della musica e trova gli album doppi. Collegalo per vedere cosa ha trovato.")
            ONLINE -> tr("Jade-Server cerca gli album che non hai e li aggiunge a Jellyfin. Collegalo per cercare oltre la tua libreria.")
            REQUESTS -> tr("Jade-Server prende le richieste di album e le porta in Jellyfin. Collegalo per chiedere quello che manca.")
        }
}

/** The sheet over a greyed-out page: what it needs, and the way to get it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JadeServerNeededSheet(feature: JadeServerFeature, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF1C1C1E)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsIcon(feature.icon, feature.color, size = 60.dp)
            Text(feature.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(feature.text, color = Secondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            SetupButton(tr("Collega Jade-Server")) { onDismiss(); model.openServerSetup() }
            SetupButton(tr("Non ce l'ho: come si installa"), primary = false) { onDismiss(); model.openServerSetup(install = true) }
            TextButton(onClick = onDismiss) { Text(tr("Non ora"), color = Jade) }
        }
    }
}

// region The pairing guide

private enum class SetupStep { SEARCH, MANUAL, INSTALL, DONE }

/** Opens Google's QR reader (no camera permission needed) on the /pair page's code. */
fun scanPairInvite(context: android.content.Context, onInvite: (JadeBridge.PairInvite) -> Unit, onError: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { barcode ->
            val invite = barcode.rawValue?.let { JadeBridge.PairInvite.parse(it) }
            if (invite != null) onInvite(invite) else onError(tr("Questo QR non è quello di Jade-Server. Inquadra il QR della pagina :8484/pair."))
        }
        .addOnFailureListener {
            onError(tr("Non riesco ad aprire la fotocamera. Copia il codice dalla pagina di Jade-Server e incollalo qui sotto."))
        }
}

/** The message shown when pairing fails. */
fun pairingMessage(error: Throwable): String = when {
    error is JadeServerError.Api && error.code == "pair_refused" ->
        tr("Il codice è scaduto o è già stato usato. Ricarica la pagina di Jade-Server e riprova con quello nuovo.")
    error is JadeServerError -> error.localized
    else -> tr("Jade-Server non risponde. Controlla che sia acceso e aggiornato alla 1.5, poi riprova. (%s)", error.message ?: error.javaClass.simpleName)
}

/** "Hai un Jade-Server?": after the first sign-in, from Impostazioni, or from a jade://pair link. Full screen, over the app. */
@Composable
fun JadeServerSetup(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val path = remember { mutableStateListOf<SetupStep>() }
    var pairing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun pair(invite: JadeBridge.PairInvite) {
        scope.launch {
            pairing = true
            try {
                model.pairJadeServer(invite)
                path.clear(); path.add(SetupStep.DONE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = pairingMessage(e)
            } finally {
                pairing = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (model.serverSetupInstall) {
            model.serverSetupInstall = false
            path.clear(); path.add(SetupStep.INSTALL)
        }
    }
    val invite = model.pendingPairInvite
    LaunchedEffect(invite) {
        if (invite != null) {
            model.pendingPairInvite = null
            pair(invite)
        }
    }

    BackHandler {
        if (path.isNotEmpty() && path.last() != SetupStep.DONE) path.removeAt(path.lastIndex) else onClose()
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .background(Brush.radialGradient(listOf(Jade.copy(alpha = 0.12f), Color.Transparent), radius = 1100f, center = androidx.compose.ui.geometry.Offset(540f, 0f)))
            .statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (path.isNotEmpty() && path.last() != SetupStep.DONE) {
                    IconButton(onClick = { path.removeAt(path.lastIndex) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Indietro")) }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("Chiudi")) }
            }
            Box(Modifier.weight(1f)) {
                when (path.lastOrNull()) {
                    null -> SetupIntro(onSearch = { path.add(SetupStep.SEARCH) }, onSkip = onClose, onInstall = { path.add(SetupStep.INSTALL) })
                    SetupStep.SEARCH -> SetupSearch(onDone = { path.add(SetupStep.DONE) }, onManual = { path.add(SetupStep.MANUAL) }, onInstall = { path.add(SetupStep.INSTALL) })
                    SetupStep.MANUAL -> SetupManual(onPair = ::pair, onDone = { path.add(SetupStep.DONE) }, onInstall = { path.add(SetupStep.INSTALL) })
                    SetupStep.INSTALL -> SetupInstall(onSearch = { path.add(SetupStep.SEARCH) })
                    SetupStep.DONE -> SetupDone(onClose)
                }
            }
        }
        if (pairing) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(color = Jade)
                    Text(tr("Abbino Jade-Server…"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            confirmButton = { TextButton(onClick = { error = null }) { Text(tr("Ok"), color = Jade) } },
            title = { Text(tr("Non riesco ad abbinarlo")) },
            text = { Text(message) },
            containerColor = Color(0xFF1C1C1E),
        )
    }
}

@Composable
private fun SetupIntro(onSearch: () -> Unit, onSkip: () -> Unit, onInstall: () -> Unit) {
    SetupPage(
        content = {
            SetupHero(Icons.Filled.Storage)
            Text(tr("Hai un Jade-Server?"), fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(tr("È un piccolo programma che gira accanto a Jellyfin. Non serve, ma con lui Jade fa di più:"), color = Secondary, textAlign = TextAlign.Center)
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                SetupFeature(Icons.Filled.Language, Green, tr("Musica anche fuori casa"), tr("Senza VPN e senza aprire porte"))
                SetupFeature(Icons.Filled.AutoAwesome, Purple, tr("Suggerimenti per te"), tr("Dai tuoi ascolti, non da quelli di altri"))
                SetupFeature(Icons.Filled.Inbox, Color(0xFF8E8E93), tr("Richieste di album"), tr("Chiedi quello che manca nella libreria"))
            }
        },
        buttons = {
            SetupButton(tr("Cerca sulla rete di casa"), onClick = onSearch)
            SetupButton(tr("Non ce l'ho, continua"), primary = false, onClick = onSkip)
            TextButton(onClick = onInstall) { Text(tr("Cos'è e come si installa"), color = Jade) }
        },
    )
}

@Composable
private fun SetupSearch(onDone: () -> Unit, onManual: () -> Unit, onInstall: () -> Unit) {
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var connecting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { server.discover() }

    val discovery = server.discovery
    SetupPage(
        content = {
            SetupHero(Icons.Filled.Storage)
            when (discovery) {
                Discovery.Idle, Discovery.Searching -> {
                    Text(tr("Cerco…"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    CircularProgressIndicator(color = Jade, modifier = Modifier.padding(top = 8.dp))
                    Text(tr("Guardo sulla rete di casa, accanto a Jellyfin."), color = Secondary, textAlign = TextAlign.Center)
                }
                is Discovery.Found -> {
                    Text(tr("Trovato!"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text(tr("Sulla rete di casa c'è Jade-Server. Abbinalo a questo telefono: si usa lo stesso accesso di Jellyfin, non c'è niente da scrivere."),
                        color = Secondary, textAlign = TextAlign.Center)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1C1C1E)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsIcon(Icons.Filled.Storage, Jade, Color.Black)
                        Column(Modifier.weight(1f)) {
                            Text("Jade-Server", fontWeight = FontWeight.SemiBold)
                            val host = runCatching { Uri.parse(discovery.url).host }.getOrNull()
                            Text(listOfNotNull(server.health?.version?.let { tr("Versione %s", it) }, host).joinToString(" · "), fontSize = 13.sp, color = Secondary)
                        }
                        Box(Modifier.size(9.dp).clip(CircleShape).background(StatusGreen))
                    }
                }
                Discovery.NotFound -> {
                    Text(tr("Non lo trovo sulla rete"), fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(tr("Succede se il telefono è su un'altra rete, se il Wi-Fi tiene separati i dispositivi o se Jade-Server è spento."),
                        color = Secondary, textAlign = TextAlign.Center)
                }
            }
            error?.let { Text(it, fontSize = 13.sp, color = StatusOrange, textAlign = TextAlign.Center) }
        },
        buttons = {
            when (discovery) {
                is Discovery.Found -> {
                    SetupButton(if (connecting) tr("Un attimo…") else tr("Abbina"), working = connecting) {
                        scope.launch {
                            connecting = true; error = null
                            try {
                                model.pairJadeServer(discovery.url)
                                onDone()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                error = pairingMessage(e)
                            } finally {
                                connecting = false
                            }
                        }
                    }
                    TextButton(onClick = onManual) { Text(tr("Non è il mio, ne ho un altro"), color = Jade) }
                }
                Discovery.NotFound -> {
                    SetupButton(tr("Abbina con il QR o il codice"), onClick = onManual)
                    SetupButton(tr("Cerca di nuovo"), primary = false) { scope.launch { server.discover() } }
                    TextButton(onClick = onInstall) { Text(tr("Non ho ancora Jade-Server: come si installa"), color = Jade) }
                }
                else -> {}
            }
        },
    )
}

@Composable
private fun SetupManual(onPair: (JadeBridge.PairInvite) -> Unit, onDone: () -> Unit, onInstall: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun scan() {
        error = null
        scanPairInvite(context, onPair) { error = it }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(tr("Abbina a mano"), fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
        Text(tr("Abbinalo dalla pagina web di Jade-Server: funziona da qualunque rete, anche fuori casa."),
            color = Secondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

        SettingsGroup(header = tr("Abbina da qui")) {
            SettingsRow(tr("Scansiona il QR"), Icons.Filled.QrCodeScanner, Color(0xFF8E8E93), subtitle = tr("Dalla pagina del server, sul computer"), onClick = ::scan)
            OutlinedTextField(
                value = code, onValueChange = { code = it },
                placeholder = { Text(tr("Incolla qui il codice")) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
            val invite = JadeBridge.PairInvite.parse(code)
            Row(
                Modifier.fillMaxWidth().clickable(enabled = invite != null && !working) { invite?.let(onPair) }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Abbina con il codice"), color = if (invite != null) Jade else Secondary, modifier = Modifier.weight(1f))
            }
        }
        SettingsGroup {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Dov'è la pagina del server?"), fontWeight = FontWeight.SemiBold)
                Text(tr("Dal computer di casa apri l'indirizzo del NAS con :8484/pair alla fine, per esempio nas.local:8484/pair. C'è un QR e il pulsante \"Copia il codice\". Valgono 10 minuti e per un solo telefono."),
                    fontSize = 13.sp, color = Secondary)
            }
        }
        SettingsGroup(header = tr("Con l'indirizzo"), footer = tr("Solo a casa, e per i Jade-Server più vecchi della 1.5.")) {
            OutlinedTextField(
                value = address, onValueChange = { address = it },
                placeholder = { Text(tr("Indirizzo, per esempio 192.168.1.10:8484")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
            val canConnect = address.isNotBlank() && !working
            Row(
                Modifier.fillMaxWidth().clickable(enabled = canConnect) {
                    scope.launch {
                        working = true; error = null
                        try {
                            val urls = JadeServerClient.candidates(address)
                            val found = JadeServerClient.find(urls, model.transport) ?: throw JadeServerError.Unreachable
                            model.pairJadeServer(found.first)
                            onDone()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            error = pairingMessage(e)
                        } finally {
                            working = false
                        }
                    }
                }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Collega a questo indirizzo"), color = if (canConnect) Jade else Secondary, modifier = Modifier.weight(1f))
                if (working) CircularProgressIndicator(color = Jade, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
        }
        error?.let { Text(it, fontSize = 13.sp, color = StatusOrange, modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp)) }
        SettingsGroup {
            Row(Modifier.fillMaxWidth().clickable(onClick = onInstall).padding(16.dp)) {
                Text(tr("Non ho ancora Jade-Server: come si installa"), color = Jade)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SetupInstall(onSearch: () -> Unit) {
    val context = LocalContext.current
    SetupPage(
        alignStart = true,
        content = {
            Text(tr("Installare Jade-Server"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(tr("Va sulla stessa macchina di Jellyfin (un NAS o un computer sempre acceso) con Docker. È gratis e open source."), color = Secondary)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFF1C1C1E)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                SetupNumbered(1, tr("Scarica il progetto"), tr("Da GitHub, nella cartella dei container del NAS."))
                SetupNumbered(2, tr("Avvialo con Docker"), tr("Un comando: docker compose up -d. La guida spiega cosa scrivere nel file delle impostazioni."))
                SetupNumbered(3, tr("Torna qui e collega"), tr("Jade lo trova da sola sulla rete di casa."))
            }
        },
        buttons = {
            SetupButton(tr("Apri la guida su GitHub")) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Paluello/jade-server#readme"))) }
            }
            SetupButton(tr("L'ho installato: cerca"), primary = false, onClick = onSearch)
        },
    )
}

@Composable
private fun SetupDone(onClose: () -> Unit) {
    val paired = model.jadeServer.bridgeInfo != null
    SetupPage(
        content = {
            SetupHero(Icons.Filled.Check, StatusGreen)
            Text(tr("Abbinato"), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(
                if (paired) tr("Da ora Jade raggiunge Jade-Server da sola: direttamente a casa, con iroh fuori. Se cambia l'indirizzo del NAS non devi fare niente.")
                else tr("Jade-Server è collegato. Per usarlo fuori casa aggiornalo alla 1.5 o più recente."),
                color = Secondary, textAlign = TextAlign.Center,
            )
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1C1C1E))) {
                DoneRow(tr("Strada"), if (model.jadeServer.isDirect) tr("Diretto") else model.bridge.path?.let { "iroh · ${it.text}" } ?: if (model.bridge.isOpen) "iroh" else tr("Rete di casa"))
                Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(Color(0xFF38383A)))
                DoneRow(tr("Fuori casa"), if (paired) tr("Pronto") else tr("Non ancora"))
            }
        },
        buttons = { SetupButton(tr("Continua"), onClick = onClose) },
    )
}

@Composable
private fun DoneRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Text(value, color = Secondary)
    }
}

// endregion

// region Pieces

@Composable
private fun SetupPage(alignStart: Boolean = false, content: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 520.dp),
            horizontalAlignment = if (alignStart) Alignment.Start else Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
            content = buttons,
        )
    }
}

@Composable
private fun SetupHero(icon: ImageVector, color: Color = Jade) {
    Box(Modifier.padding(top = 8.dp).size(84.dp).clip(RoundedCornerShape(24.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.Black, modifier = Modifier.size(42.dp))
    }
}

@Composable
private fun SetupFeature(icon: ImageVector, color: Color, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsIcon(icon, color)
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(text, fontSize = 14.sp, color = Secondary)
        }
    }
}

@Composable
private fun SetupNumbered(number: Int, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x3D767680)), contentAlignment = Alignment.Center) {
            Text("$number", color = Jade, fontWeight = FontWeight.SemiBold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(text, fontSize = 14.sp, color = Secondary)
        }
    }
}

/** A big round button, yellow (primary) or grey. */
@Composable
fun SetupButton(title: String, primary: Boolean = true, working: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
            .background(if (primary) Jade else Color(0x3D767680))
            .clickable(enabled = !working, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (working) CircularProgressIndicator(color = if (primary) Color.Black else Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        Text(title, color = if (primary) Color.Black else Color.White, fontWeight = FontWeight.SemiBold)
    }
}

// endregion
