package me.paluello.jade.ui.login

import androidx.compose.material.icons.filled.Groups
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowCircleRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.paluello.jade.R
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.DiscoveredServer
import me.paluello.jade.core.jellyfin.JellyfinError
import me.paluello.jade.core.server.JadeBridge
import me.paluello.jade.ui.settings.pairingMessage
import me.paluello.jade.ui.settings.scanPairInvite
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusGreen
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.TileFill
import me.paluello.jade.ui.model

private enum class Step { WELCOME, CHOICE, SERVER, PAIR, ACCOUNT, AWAY }

/**
 * First run: a welcome with the logo, then how to reach the music: Jellyfin (found on the Wi-Fi or typed)
 * or Jade-Server (its QR or code, from any network), then the account. [demo] stops at a step, for screenshots.
 */
@Composable
fun LoginScreen(demo: String? = null) {
    var step by rememberSaveable { mutableStateOf(Step.entries.firstOrNull { it.name.equals(demo, ignoreCase = true) } ?: Step.WELCOME) }
    var address by rememberSaveable { mutableStateOf(model.settings.lastServer) }
    var serverName by rememberSaveable { mutableStateOf(if (demo != null) tr("Casa") else null) }
    // The QR of a Jade-Server's /pair page opened from outside: straight to the pairing step.
    LaunchedEffect(model.pendingPairInvite) { if (model.pendingPairInvite != null) step = Step.PAIR }
    fun back() {
        step = when (step) {
            Step.ACCOUNT -> Step.SERVER
            Step.AWAY -> Step.PAIR
            Step.SERVER, Step.PAIR -> Step.CHOICE
            else -> Step.WELCOME
        }
    }
    BackHandler(enabled = step != Step.WELCOME) { back() }
    when (step) {
        Step.WELCOME -> WelcomeStep { step = Step.CHOICE }
        Step.CHOICE -> ChoiceStep(onBack = ::back) { jadeServer -> step = if (jadeServer) Step.PAIR else Step.SERVER }
        Step.SERVER -> ServerStep(address, { address = it }, onBack = ::back) { name -> serverName = name; step = Step.ACCOUNT }
        Step.PAIR -> PairStep(onBack = ::back) { name -> serverName = name; step = Step.AWAY }
        Step.ACCOUNT -> AccountStep(address, serverName, away = false, onBack = ::back)
        Step.AWAY -> AccountStep(address, serverName, away = true, onBack = ::back)
    }
}

private fun Throwable.loginMessage(): String = (this as? JellyfinError)?.localized ?: (message ?: tr("Errore sconosciuto"))

@Composable
private fun WelcomeStep(start: () -> Unit) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 120f)) }
    val a = appear.value
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.logo), null, Modifier.size(140.dp).scale(0.7f + 0.3f * a).alpha(a).clip(RoundedCornerShape(32.dp)))
        Column(Modifier.padding(top = 32.dp).alpha(a), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Benvenuto in Jade"), fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text(tr("La tua musica di Jellyfin, anche offline."), fontSize = 20.sp, color = Secondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.alpha(a).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Feature(Icons.Filled.LibraryMusic, tr("Tutta la tua libreria, sempre in ordine"))
            Feature(Icons.Filled.DownloadForOffline, tr("Scarica album e playlist per quando sei senza rete"))
            Feature(Icons.Filled.FormatQuote, tr("Testi sincronizzati, coda e riproduzione su altri dispositivi"))
        }
        Spacer(Modifier.weight(1f))
        YellowButton(tr("Inizia"), onClick = start)
        // A friend's room needs no Jellyfin account: the music comes from their phone.
        TextButton(onClick = { model.jamJoin = me.paluello.jade.JamJoinRequest() }, modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(44.dp)) {
            Icon(Icons.Filled.Groups, null, tint = Jade, modifier = Modifier.size(18.dp))
            Text(tr("  Ho un invito ad ascoltare insieme"), color = Jade, fontSize = 15.sp)
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = Jade, modifier = Modifier.size(28.dp).width(34.dp))
        Text(text, fontSize = 17.sp)
    }
}

@Composable
private fun YellowButton(title: String, enabled: Boolean = true, working: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(54.dp).clip(CircleShape).background(if (enabled) Jade else TileFill)
            .clickable(enabled = enabled && !working, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (working) { CircularProgressIndicator(Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
        Text(if (working) tr("Un attimo…") else title, color = if (enabled) Color.Black else Color.White.copy(alpha = 0.55f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Shared look of the setup screens: small logo, big title, content, yellow button at the bottom. */
@Composable
private fun OnboardingPage(
    title: String, subtitle: String, buttonTitle: String, isWorking: Boolean, isEnabled: Boolean,
    onBack: () -> Unit, action: () -> Unit,
    /** Off where the keyboard is up from the start and the fields need the room. */
    showsLogo: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .background(Brush.radialGradient(listOf(Jade.copy(alpha = 0.14f), Color.Transparent), center = androidx.compose.ui.geometry.Offset.Zero, radius = 1200f)),
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Indietro")) }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).widthIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (showsLogo) Image(painterResource(R.drawable.logo), null, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text(subtitle, fontSize = 17.sp, color = Secondary)
                }
                content()
                Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
                YellowButton(buttonTitle, isEnabled, isWorking, action)
            }
        }
    }
}

/** A rounded input field in the onboarding style. */
@Composable
private fun OnboardingField(
    value: String, onChange: (String) -> Unit, placeholder: String, icon: ImageVector,
    keyboard: KeyboardOptions, onDone: () -> Unit, password: Boolean = false, modifier: Modifier = Modifier,
) {
    TextField(
        value = value, onValueChange = onChange, singleLine = true,
        placeholder = { Text(placeholder, color = Secondary) },
        leadingIcon = { Icon(icon, null, tint = Jade) },
        keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onAny = { onDone() }),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = TileFill, unfocusedContainerColor = TileFill,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorNote(message: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.Warning, null, tint = StatusOrange, modifier = Modifier.size(18.dp))
        Text(message, color = StatusOrange, fontSize = 15.sp)
    }
}

@Composable
private fun ServerStep(address: String, setAddress: (String) -> Unit, onBack: () -> Unit, next: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf(emptyList<DiscoveredServer>()) }
    var searching by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    suspend fun search() {
        searching = true
        found = runCatching { model.discoverServers() }.getOrDefault(emptyList())
        searching = false
    }

    fun check(value: String = address) {
        if (checking) return
        scope.launch {
            checking = true
            errorMessage = null
            try {
                val name = model.checkServer(value)
                model.settings.lastServer = value
                next(name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.loginMessage()
            }
            checking = false
        }
    }

    LaunchedEffect(Unit) { search() }

    OnboardingPage(
        tr("Il tuo server"), tr("Jade si collega al tuo Jellyfin. Lo cerco sulla rete Wi-Fi, oppure scrivi tu l'indirizzo."),
        tr("Continua"), checking, address.isNotBlank(), onBack, { check() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Sulla tua rete"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else TextButton(onClick = { scope.launch { search() } }) { Text(tr("Cerca ancora")) }
            }
            if (!searching && found.isEmpty()) {
                Text(tr("Nessun server trovato in automatico. Succede con Tailscale o reti diverse: scrivi l'indirizzo qui sotto."), fontSize = 15.sp, color = Secondary)
            }
            found.forEach { server ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(TileFill)
                        .clickable { setAddress(server.address); check(server.address) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(Icons.Filled.Dns, null, tint = Jade)
                    Column(Modifier.weight(1f)) {
                        Text(server.name, fontWeight = FontWeight.SemiBold)
                        Text(server.address, fontSize = 13.sp, color = Secondary)
                    }
                    Icon(Icons.Filled.ArrowCircleRight, null, tint = Jade, modifier = Modifier.size(28.dp))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Indirizzo"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            OnboardingField(address, setAddress, tr("es. 192.168.1.5:8096"), Icons.Filled.Link,
                KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false), onDone = { check() })
            Text(tr("Quello che usi per aprire Jellyfin nel browser. Con Tailscale usa l'indirizzo del server che inizia con 100. oppure il suo nome MagicDNS."), fontSize = 13.sp, color = Secondary)
        }
        errorMessage?.let { ErrorNote(it) }
    }
}

@Composable
private fun AccountStep(address: String, serverName: String?, away: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var username by rememberSaveable { mutableStateOf(model.settings.lastUser) }
    var password by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val userFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }

    fun signIn() {
        if (isWorking || username.isEmpty()) return
        scope.launch {
            isWorking = true
            errorMessage = null
            try {
                if (away) model.signInAway(username, password) else model.signIn(address, username, password)
                model.settings.lastUser = username
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.loginMessage()
            }
            isWorking = false
        }
    }

    LaunchedEffect(Unit) { runCatching { if (username.isEmpty()) userFocus.requestFocus() else passwordFocus.requestFocus() } }

    OnboardingPage(
        tr("Accedi"), tr("Usa il tuo account di %s. Ognuno in famiglia può avere il proprio.", serverName ?: "Jellyfin"),
        tr("Accedi"), isWorking, username.isNotEmpty(), onBack, { signIn() }, showsLogo = false,
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.Dns, null, tint = Jade)
            Column(Modifier.weight(1f)) {
                Text(serverName ?: if (away) "Jellyfin" else address, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (away) Text(tr("Tramite Jade-Server"), fontSize = 12.sp, color = Secondary)
            }
            Icon(Icons.Filled.CheckCircle, null, tint = StatusGreen)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OnboardingField(username, { username = it }, tr("Nome utente"), Icons.Filled.Person,
                KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false), onDone = { passwordFocus.requestFocus() }, modifier = Modifier.focusRequester(userFocus))
            OnboardingField(password, { password = it }, tr("Password"), Icons.Filled.Key,
                KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), onDone = { signIn() }, password = true, modifier = Modifier.focusRequester(passwordFocus))
        }
        errorMessage?.let { ErrorNote(it) }
    }
}

/** "Come ti colleghi?": Jellyfin directly, or through Jade-Server from anywhere. */
@Composable
private fun ChoiceStep(onBack: () -> Unit, next: (jadeServer: Boolean) -> Unit) {
    var jadeServer by rememberSaveable { mutableStateOf(false) }
    OnboardingPage(
        tr("Come ti colleghi?"), tr("Jade usa il tuo Jellyfin. Se hai anche Jade-Server puoi configurare tutto da qualunque rete, anche fuori casa."),
        tr("Continua"), false, true, onBack, { next(jadeServer) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChoiceCard("Jellyfin", tr("Lo cerco sulla rete Wi-Fi di casa, oppure scrivi tu l'indirizzo."), Icons.Filled.Dns, !jadeServer) { jadeServer = false }
            ChoiceCard(tr("Ho Jade-Server"), tr("Inquadri il QR o incolli il codice della sua pagina :8484/pair. Funziona anche fuori casa."), Icons.Filled.QrCodeScanner, jadeServer) { jadeServer = true }
        }
    }
}

@Composable
private fun ChoiceCard(title: String, text: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(TileFill).border(2.dp, if (selected) Jade else Color.Transparent, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = Jade, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(text, fontSize = 15.sp, color = Secondary)
        }
        Icon(if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null, tint = if (selected) Jade else Secondary)
    }
}

/** Pairing with Jade-Server's /pair page, from any network: then Jellyfin's sign-in goes through it. */
@Composable
private fun PairStep(onBack: () -> Unit, next: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun pair(invite: JadeBridge.PairInvite) {
        if (working) return
        scope.launch {
            working = true
            errorMessage = null
            try {
                next(model.startAwaySignIn(invite))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorMessage = (e as? JellyfinError)?.localized ?: pairingMessage(e)
            } finally {
                working = false
            }
        }
    }

    val pending = model.pendingPairInvite
    LaunchedEffect(pending) {
        if (pending != null) {
            model.pendingPairInvite = null
            pair(pending)
        }
    }

    val invite = JadeBridge.PairInvite.parse(code)
    OnboardingPage(
        "Jade-Server", tr("Sul computer apri la pagina di Jade-Server (l'indirizzo del NAS con :8484/pair alla fine) e premi Abbina un telefono."),
        tr("Abbina con il codice"), working, invite != null, onBack, { invite?.let(::pair) },
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(TileFill)
                .clickable(enabled = !working) { errorMessage = null; scanPairInvite(context, ::pair) { errorMessage = it } }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Filled.QrCodeScanner, null, tint = Jade, modifier = Modifier.size(28.dp))
            Text(tr("Scansiona il QR"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ArrowCircleRight, null, tint = Jade, modifier = Modifier.size(28.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Oppure incolla il codice"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            OnboardingField(code, { code = it }, tr("Copia il codice dalla pagina"), Icons.Filled.ContentPaste,
                KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false), onDone = { invite?.let(::pair) })
            Text(tr("Il QR e il codice valgono 10 minuti e per un solo telefono. Jade-Server deve essere alla 1.6 o più nuovo."), fontSize = 13.sp, color = Secondary)
        }
        errorMessage?.let { ErrorNote(it) }
    }
}
