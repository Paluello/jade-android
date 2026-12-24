package me.paluello.jade.ui.settings

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.paluello.jade.AppModel.JellyfinRoute
import me.paluello.jade.BuildConfig
import me.paluello.jade.bridge.BridgeModel
import me.paluello.jade.core.i18n.AppLanguage
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.ui.AppIconSection
import me.paluello.jade.ui.Danger
import me.paluello.jade.ui.FormButton
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LabeledRow
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusDot
import me.paluello.jade.ui.StatusGreen
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model
import me.paluello.jade.ui.screens.SyncProgressRow
import me.paluello.jade.ui.server.responsibleUse

@Composable
private fun SettingsPage(title: String, content: @Composable () -> Unit) {
    Page(title) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { content() }
    }
}

// region Account

/** Impostazioni › profile: the Jellyfin account and "Esci". */
@Composable
fun AccountPage() {
    val downloads = model.downloads
    var confirmsSignOut by remember { mutableStateOf(false) }
    SettingsPage(tr("Account")) {
        model.session?.let { session ->
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UserAvatar(session.userName, 84.dp)
                Text(session.userName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            SettingsGroup("Jellyfin", tr("La foto e il nome si cambiano da Jellyfin.")) {
                LabeledRow(tr("Utente"), session.userName)
                model.homeServerAddress?.let { LabeledRow(tr("Indirizzo"), it) }
            }
        }
        SettingsGroup(footer = if (downloads.doneCount > 0) tr("Uscendo, i brani scaricati vengono tolti da questo telefono.") else tr("Uscendo, la libreria locale viene cancellata; torna al prossimo accesso.")) {
            FormButton(tr("Esci"), destructive = true) { confirmsSignOut = true }
        }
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

// endregion

// region Connection

/** Impostazioni › Connessione: the state, how Jellyfin and Jade-Server are reached, the route and the relay. */
@Composable
fun ConnectionPage() {
    var relay by remember { mutableStateOf(model.customRelay ?: "") }
    val server = model.jadeServer
    SettingsPage(tr("Connessione")) {
        SettingsGroup { Box(Modifier.padding(14.dp)) { ConnectionStatusRow(large = true) } }
        SettingsGroup(tr("Come arriva la musica")) {
            SettingsRow("Jellyfin", Icons.Filled.MusicNote, Blue, subtitle = if (model.homeIsUnknown) tr("Indirizzo di casa non ancora trovato") else model.homeServerAddress,
                value = if (model.jellyfinViaBridge) tr("Tramite Jade-Server") else if (model.isOffline) tr("Non raggiungibile") else tr("Diretto"))
            SettingsRow("Jade-Server", Icons.Filled.Storage, Jade, iconColor = Color.Black,
                subtitle = if (!server.isConnected) tr("Non abbinato") else if (server.isDirect) tr("Abbinato") else tr("Abbinato, tramite iroh"), value = serverRoute())
        }
        if (model.homeIsUnknown) HomeAddressGroup()
        if (server.bridgeInfo != null) {
            SettingsGroup(tr("Strada per Jellyfin")) {
                RouteChoice(JellyfinRoute.AUTOMATIC, tr("Automatica"), tr("Diretto a casa, tramite Jade-Server fuori"))
                RouteChoice(JellyfinRoute.BRIDGE, tr("Sempre tramite Jade-Server"), tr("Anche a casa, se il Wi-Fi tiene separati i dispositivi"))
            }
        }
        SettingsGroup(tr("Relay"), tr("I relay servono solo quando due dispositivi non riescono a vedersi direttamente: di base Jade usa quelli gratuiti di iroh, che vedono dati cifrati, mai la musica. Scrivi qui l'indirizzo solo se hai un relay tuo. Vale anche per Ascolta insieme.")) {
            OutlinedTextField(
                value = relay, onValueChange = { relay = it; model.setRelay(it) },
                placeholder = { Text(tr("Relay personale (facoltativo)")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        model.bridge.problem?.let { problem ->
            SettingsGroup {
                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.Warning, null, tint = StatusOrange)
                    Text(problem, color = StatusOrange, fontSize = 13.sp)
                }
            }
        }
        SettingsGroup {
            FormButton(tr("Controlla di nuovo"), enabled = !model.isCheckingRoute, trailing = {
                if (model.isCheckingRoute) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }) { model.checkRoute() }
        }
    }
}

/**
 * Signed in through Jade-Server: Jade looks for Jellyfin at home by itself on the Wi-Fi; here it can be typed.
 * Without it everything still works through Jade-Server: at home the direct way is faster.
 */
@Composable
private fun HomeAddressGroup() {
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SettingsGroup(tr("Jellyfin a casa"), tr("Hai configurato Jade da fuori casa, tramite Jade-Server. Quando sei sul Wi-Fi di casa Jade cerca Jellyfin da sola; se non lo trova scrivi qui l'indirizzo che usi nel browser. Non è obbligatorio: tutto funziona già tramite Jade-Server, download compresi, ma a casa la strada diretta è più veloce.")) {
        OutlinedTextField(
            value = address, onValueChange = { address = it },
            placeholder = { Text(tr("es. 192.168.1.5:8096")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        )
        error?.let { Text(it, color = StatusOrange, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        FormButton(tr("Usa questo indirizzo"), enabled = address.isNotBlank() && !working, trailing = {
            if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }) {
            scope.launch {
                working = true
                error = null
                try {
                    model.setHomeAddress(address)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = (e as? me.paluello.jade.core.jellyfin.JellyfinError)?.localized ?: e.message
                } finally {
                    working = false
                }
            }
        }
    }
}

private fun serverRoute(): String {
    if (!model.jadeServer.isConnected) return "—"
    if (model.jadeServer.isDirect) return tr("Diretto")
    model.bridge.path?.let { return "iroh · ${it.text}" }
    return when (model.bridge.state) {
        BridgeModel.State.Connecting -> tr("Mi collego…")
        is BridgeModel.State.Failed -> tr("Non risponde")
        BridgeModel.State.Closed -> if (model.jadeServer.bridgeInfo == null) tr("Indirizzo di casa") else tr("Chiuso")
        is BridgeModel.State.Open -> "iroh"
    }
}

@Composable
private fun RouteChoice(route: JellyfinRoute, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().clickable { model.chooseRoute(route) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(detail, fontSize = 13.sp, color = Secondary)
        }
        if (model.jellyfinRoute == route) Icon(Icons.Filled.Check, tr("Scelta"), tint = Jade)
    }
}

// endregion

// region Library

@Composable
fun LibraryPage() {
    var counts by remember { mutableStateOf<List<Int>?>(null) }
    LaunchedEffect(model.isSyncing) {
        val dao = model.library?.dao ?: return@LaunchedEffect
        counts = runCatching { listOf(dao.artistCount(), dao.albumCount(), dao.trackCount()) }.getOrNull()
    }
    fun show(i: Int) = counts?.getOrNull(i)?.let { java.text.NumberFormat.getIntegerInstance(AppLanguage.locale).format(it) } ?: "—"
    SettingsPage(tr("Libreria")) {
        SettingsGroup {
            LabeledRow(tr("Artisti"), show(0))
            LabeledRow(tr("Album"), show(1))
            LabeledRow(tr("Brani"), show(2))
            LabeledRow(tr("Testi sul telefono"), "${model.lyricsCount}")
        }
        SettingsGroup(footer = tr("Jade si aggiorna da sola quando la apri. Questo rilegge tutto da capo. La ricerca guarda anche dentro i testi delle canzoni, anche senza connessione.")) {
            SettingsRow(tr("Aggiorna libreria"), Icons.Filled.Refresh, Blue, titleColor = if (model.isSyncing || model.isOffline) Secondary else Jade, chevron = false,
                onClick = { if (!model.isSyncing && !model.isOffline) model.syncInBackground(full = true) })
            if (model.isSyncing) SyncProgressRow()
        }
    }
}

// endregion

// region Downloads

@Composable
fun DownloadsPage() {
    val scope = rememberCoroutineScope()
    val downloads = model.downloads
    var wifiOnly by remember { mutableStateOf(downloads.wifiOnly) }
    var confirmsDelete by remember { mutableStateOf(false) }
    // They may be coming down while the page is open.
    val coverBytes by produceState(0L) {
        while (true) {
            value = withContext(Dispatchers.IO) { model.covers.store.bytes }
            delay(1_000)
        }
    }
    SettingsPage(tr("Download")) {
        SettingsGroup(footer = tr("Le copertine della libreria si salvano da sole sul telefono quando sei in Wi-Fi, così si vedono anche senza connessione.")) {
            LabeledRow(tr("Spazio usato"), Format.bytes(downloads.downloadedBytes))
            LabeledRow(tr("Brani scaricati"), "${downloads.doneCount}")
            LabeledRow(tr("Copertine"), Format.bytes(coverBytes))
        }
        if (downloads.activeCount > 0 || downloads.failedCount > 0) {
            SettingsGroup(tr("Adesso")) {
                if (downloads.activeCount > 0) LabeledRow(tr("In download"), "${downloads.activeCount}")
                if (downloads.failedCount > 0) FormButton(tr("Riprova i %s non riusciti", downloads.failedCount), Icons.Filled.Refresh) { downloads.retryFailed() }
            }
        }
        SettingsGroup(footer = tr("A casa i download arrivano direttamente da Jellyfin, fuori casa passano da Jade-Server. Vanno avanti anche con lo schermo spento.")) {
            LabeledRow(tr("Scarica solo con Wi-Fi")) {
                Switch(wifiOnly, onCheckedChange = { wifiOnly = it; downloads.wifiOnly = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = Jade, checkedThumbColor = Color.Black))
            }
        }
        SettingsGroup(footer = tr("I brani scaricati si ascoltano anche senza connessione. Si scarica il file originale, nella qualità del server.")) {
            FormButton(tr("Elimina tutti i download"), destructive = true, enabled = downloads.states.isNotEmpty()) { confirmsDelete = true }
        }
    }
    if (confirmsDelete) {
        AlertDialog(
            onDismissRequest = { confirmsDelete = false },
            title = { Text(tr("Eliminare tutti i brani scaricati?")) },
            confirmButton = { TextButton(onClick = { confirmsDelete = false; scope.launch { downloads.removeAll() } }) { Text(tr("Elimina"), color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmsDelete = false }) { Text(tr("Annulla")) } },
        )
    }
}

// endregion

// region Jade-Server

/** Impostazioni › Jade-Server, once paired: how it is reached, what it can do, and "Scollega". */
@Composable
fun JadeServerPage() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val server = model.jadeServer
    var confirmsDisconnect by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { server.refreshHealth() }
    val state = model.bridge.state
    val title = if (server.isDirect) tr("Abbinato") else when (state) {
        is BridgeModel.State.Open -> tr("Abbinato")
        BridgeModel.State.Connecting -> tr("Mi collego…")
        is BridgeModel.State.Failed -> tr("Non risponde")
        BridgeModel.State.Closed -> if (server.bridgeInfo == null) tr("Collegato") else tr("Abbinato")
    }
    val color = if (server.isDirect) (if (server.health == null) StatusOrange else StatusGreen) else when (state) {
        is BridgeModel.State.Open, BridgeModel.State.Closed -> if (server.health == null) StatusOrange else StatusGreen
        BridgeModel.State.Connecting -> Color.Gray
        is BridgeModel.State.Failed -> StatusOrange
    }
    val version = server.health?.let { tr(" · versione %s", it.version) } ?: ""
    val detail = if (server.isDirect) tr("Diretto") + version else model.bridge.path?.let { "iroh · ${it.text}$version" }
        ?: (state as? BridgeModel.State.Failed)?.message
        ?: if (server.bridgeInfo == null) tr("Con l'indirizzo di casa%s", version) else "iroh$version"

    SettingsPage("Jade-Server") {
        SettingsGroup {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIcon(Icons.Filled.Storage, Jade, Color.Black, size = 44.dp)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Spacer(Modifier.width(7.dp))
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(detail, fontSize = 13.sp, color = Secondary)
                }
            }
        }
        server.health?.let { health ->
            SettingsGroup(tr("Stato")) {
                LabeledRow(tr("Versione"), health.version)
                LabeledRow("Jellyfin") { StatusDot(health.jellyfinOk) }
                val sources = health.sources
                if (sources != null) {
                    if (sources.isEmpty()) LabeledRow(tr("Sorgenti")) { StatusDot(false) }
                    sources.forEach { s -> LabeledRow(s.name) { StatusDot(s.ok) } }
                } else {
                    LabeledRow(tr("Sorgente")) { StatusDot(health.slskdOk) }
                }
                if (server.bridgeInfo != null) LabeledRow(tr("Fuori casa")) { StatusDot(true, tr("Pronto")) }
                else LabeledRow(tr("Fuori casa"), tr("Serve Jade-Server 1.5"))
            }
        }
        SettingsGroup {
            SettingsRow(tr("Suggerimenti"), Icons.Filled.AutoAwesome, Purple, subtitle = tr("Ascolti, salute della libreria, nascosti")) { navigator.push(Route.Suggestions) }
            if (server.link?.user?.isAdmin == true) {
                SettingsRow(tr("Controllo libreria"), Icons.Filled.Verified, Orange, subtitle = tr("Album doppi e cestino")) { navigator.push(Route.Checkup) }
            }
            SettingsRow(tr("Richieste"), Icons.Filled.Inbox, Color.Gray,
                value = server.summary.needsYou.takeIf { it > 0 }?.let { tr("%s da vedere", it) }) { navigator.push(Route.Requests) }
        }
        SettingsGroup(footer = responsibleUse) {
            FormButton(tr("Scollega Jade-Server"), destructive = true) { confirmsDisconnect = true }
        }
    }
    if (confirmsDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmsDisconnect = false },
            title = { Text(tr("Scollegare Jade-Server?")) },
            text = { Text(tr("Le richieste restano sul server. Fuori casa Jade non lo raggiungerà più finché non lo abbini di nuovo.")) },
            confirmButton = { TextButton(onClick = { confirmsDisconnect = false; scope.launch { model.unpairJadeServer(); navigator.pop() } }) { Text(tr("Scollega"), color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmsDisconnect = false }) { Text(tr("Annulla")) } },
        )
    }
}

// endregion

// region Aspetto e informazioni

@Composable
fun AppearancePage() {
    val context = LocalContext.current
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    SettingsPage(tr("Aspetto e informazioni")) {
        AppIconSection()
        SettingsGroup(tr("Informazioni")) {
            LabeledRow(tr("Versione"), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            LabeledRow(tr("Codice sorgente"), "GitHub", Modifier.clickable { open("https://github.com/Paluello/jade-android") })
            FormButton(tr("Segnala un problema")) { open("https://github.com/Paluello/jade-android/issues") }
            FormButton(tr("Licenza")) { open("https://github.com/Paluello/jade-android/blob/main/LICENSE") }
        }
    }
}

// endregion

