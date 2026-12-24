package me.paluello.jade.ui.settings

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import me.paluello.jade.AppModel.ConnectionState
import me.paluello.jade.BuildConfig
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.logic.Format
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.StatusGreen
import me.paluello.jade.ui.StatusOrange
import me.paluello.jade.ui.model

val Blue = Color(0xFF0A84FF)
val Green = Color(0xFF30D158)
val Purple = Color(0xFFBF5AF2)
val Pink = Color(0xFFFF375F)
val Indigo = Color(0xFF5E5CE6)
val Orange = Color(0xFFFF9F0A)
private val Row = Color(0xFF1C1C1E)

/** Impostazioni: who you are, how Jade is connected, then a list like the phone's settings. */
@Composable
fun SettingsScreen() {
    val navigator = LocalNavigator.current
    val server = model.jadeServer
    var needed by remember { mutableStateOf<JadeServerFeature?>(null) }
    LaunchedEffect(Unit) { if (server.isConnected) server.refreshHealth() }

    Page(tr("Impostazioni")) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            model.session?.let { session ->
                SettingsGroup {
                    Row(Modifier.fillMaxWidth().clickable { navigator.push(Route.SettingsAccount) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        UserAvatar(session.userName, 52.dp)
                        Column(Modifier.weight(1f)) {
                            Text(session.userName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(tr("Jellyfin · account e uscita"), style = MaterialTheme.typography.bodySmall, color = Secondary)
                        }
                        Chevron()
                    }
                }
            }
            SettingsGroup {
                Row(Modifier.fillMaxWidth().clickable { navigator.push(Route.SettingsConnection) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ConnectionStatusRow() }
                    Chevron()
                }
            }
            SettingsGroup {
                SettingsRow(tr("Libreria"), Icons.Filled.MusicNote, Blue, value = if (model.isSyncing) tr("Si aggiorna…") else null) { navigator.push(Route.SettingsLibrary) }
                SettingsRow(tr("Download"), Icons.Filled.ArrowDownward, Green,
                    value = model.downloads.downloadedBytes.takeIf { it > 0 }?.let { Format.bytes(it) }) { navigator.push(Route.SettingsDownloads) }
            }
            SettingsGroup("Jade-Server") {
                val link = server.link
                if (link != null) {
                    SettingsRow("Jade-Server", Icons.Filled.Storage, Jade, iconColor = Color.Black, value = server.health?.version) { navigator.push(Route.SettingsJadeServer) }
                    SettingsRow(tr("Suggerimenti"), Icons.Filled.AutoAwesome, Purple) { navigator.push(Route.Suggestions) }
                    if (link.user.isAdmin) SettingsRow(tr("Controllo libreria"), Icons.Filled.Verified, Orange) { navigator.push(Route.Checkup) }
                } else {
                    SettingsRow(tr("Collega Jade-Server"), Icons.Filled.Link, Jade, iconColor = Color.Black,
                        subtitle = tr("Fuori casa, suggerimenti, richieste"), titleColor = Jade, chevron = false) { model.openServerSetup() }
                    LockedRow(tr("Suggerimenti"), Icons.Filled.AutoAwesome) { needed = JadeServerFeature.SUGGESTIONS }
                    LockedRow(tr("Controllo libreria"), Icons.Filled.Verified) { needed = JadeServerFeature.CHECKUP }
                }
            }
            SettingsGroup {
                SettingsRow(tr("Ascolta insieme"), Icons.Filled.Groups, Pink, ) { navigator.push(Route.SettingsJam) }
                SettingsRow(tr("Aspetto e informazioni"), Icons.Filled.Palette, Indigo, value = BuildConfig.VERSION_NAME) { navigator.push(Route.SettingsAppearance) }
            }
        }
    }
    needed?.let { feature -> JadeServerNeededSheet(feature) { needed = null } }
}

/** A rounded group of rows, with an optional title above and note below, as in the phone's settings. */
@Composable
fun SettingsGroup(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (header != null) Text(header.uppercase(), color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Row), content = content)
        if (footer != null) Text(footer, color = Secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
    }
}

/** A row with a coloured square icon, as in the phone's settings. */
@Composable
fun SettingsRow(
    title: String,
    icon: ImageVector,
    color: Color,
    iconColor: Color = Color.White,
    subtitle: String? = null,
    value: String? = null,
    titleColor: Color = Color.White,
    chevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsIcon(icon, color, iconColor)
        Column(Modifier.weight(1f)) {
            Text(title, color = titleColor)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Secondary)
        }
        if (value != null) Text(value, color = Secondary)
        if (onClick != null && chevron) Chevron()
    }
}

@Composable
fun SettingsIcon(icon: ImageVector, color: Color, iconColor: Color = Color.White, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.27f)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = iconColor, modifier = Modifier.size(size * 0.56f))
    }
}

@Composable
private fun Chevron() = Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Secondary.copy(alpha = 0.6f))

/** A Jade-Server page shown greyed out with a lock: tapping it explains what is missing. */
@Composable
private fun LockedRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsIcon(icon, Color(0xFF3A3A3C), Secondary)
        Text(title, color = Secondary, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.Lock, tr("Serve Jade-Server"), tint = Secondary, modifier = Modifier.size(16.dp))
    }
}

/** The Jellyfin profile picture, or the first letter on yellow. */
@Composable
fun UserAvatar(name: String, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Jade), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.Black, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold)
        if (!model.isDemo) model.avatarUrl?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

// region Connection state

val ConnectionState.title: String
    get() = when (this) {
        ConnectionState.Home -> tr("A casa")
        is ConnectionState.AwayDirect -> tr("Fuori casa")
        is ConnectionState.AwayRelay -> tr("Fuori casa, tramite relay")
        ConnectionState.Connecting -> tr("Mi collego…")
        ConnectionState.HomeUnreachable -> tr("Casa non risponde")
        ConnectionState.Offline -> tr("Offline")
        ConnectionState.HomeOnly -> tr("Solo a casa")
    }

val ConnectionState.color: Color
    get() = when (this) {
        ConnectionState.Home, is ConnectionState.AwayDirect -> StatusGreen
        is ConnectionState.AwayRelay -> Jade
        ConnectionState.Connecting, ConnectionState.HomeOnly -> Color.Gray
        ConnectionState.HomeUnreachable, ConnectionState.Offline -> StatusOrange
    }

val ConnectionState.icon: ImageVector
    get() = when (this) {
        ConnectionState.Home -> Icons.Filled.Home
        is ConnectionState.AwayDirect -> Icons.Filled.Language
        is ConnectionState.AwayRelay -> Icons.Filled.Hub
        ConnectionState.Connecting -> Icons.Filled.Link
        ConnectionState.HomeUnreachable -> Icons.Filled.Storage
        ConnectionState.Offline -> Icons.Filled.WifiOff
        ConnectionState.HomeOnly -> Icons.Filled.Wifi
    }

/** The second line under the state, in words. */
val connectionDetail: String
    get() = when (val state = model.connection) {
        ConnectionState.Home -> model.bridge.path?.takeIf { !model.jadeServer.isDirect }?.let { tr("Tutto diretto · Jade-Server %s ms", it.rttMs) } ?: tr("Sulla rete di casa, tutto diretto")
        is ConnectionState.AwayDirect -> tr("Tramite Jade-Server · diretto, %s ms", state.ms)
        is ConnectionState.AwayRelay -> tr("Tramite Jade-Server · relay, %s ms", state.ms)
        ConnectionState.Connecting -> tr("Cerco Jellyfin, poi Jade-Server")
        ConnectionState.HomeUnreachable -> tr("Jade-Server spento o senza rete: suonano i brani scaricati")
        ConnectionState.Offline -> if (model.hasNetwork) tr("Jellyfin non risponde: suonano i brani scaricati") else tr("Nessuna rete: suonano i brani scaricati")
        ConnectionState.HomeOnly -> tr("Jellyfin diretto · nessun Jade-Server")
    }

/** The state of the connection: an icon, a coloured dot, the state and a line of detail. */
@Composable
fun ConnectionStatusRow(large: Boolean = false) {
    val state = model.connection
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(if (large) 44.dp else 38.dp).clip(RoundedCornerShape(11.dp)).background(state.color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(state.icon, null, tint = state.color, modifier = Modifier.size(if (large) 24.dp else 20.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(state.color))
                Spacer(Modifier.width(7.dp))
                Text(state.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(connectionDetail, fontSize = 13.sp, color = Secondary)
        }
    }
}

// endregion
