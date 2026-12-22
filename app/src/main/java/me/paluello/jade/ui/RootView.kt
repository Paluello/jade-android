package me.paluello.jade.ui

import androidx.activity.compose.BackHandler
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.ui.server.loadHomeMixes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import me.paluello.jade.AppModel
import me.paluello.jade.AppRoute
import me.paluello.jade.ui.login.LoginScreen
import me.paluello.jade.ui.player.MiniPlayer
import me.paluello.jade.ui.player.PlayerMode
import me.paluello.jade.ui.player.PlayerScreen
import me.paluello.jade.jam.JamGuestModel
import me.paluello.jade.ui.jam.JamGuestScreen
import me.paluello.jade.ui.jam.JamJoinSheet
import me.paluello.jade.ui.settings.JadeServerSetup
import me.paluello.jade.ui.settings.SettingsScreen
import me.paluello.jade.ui.screens.HomeScreen
import me.paluello.jade.ui.screens.LibraryHomeScreen
import me.paluello.jade.ui.screens.SearchScreen

/** What the demo launch asks to show (screenshots). */
data class DemoOptions(
    val tab: String? = null,
    val album: Boolean = false,
    val artist: Boolean = false,
    val player: Boolean = false,
    val playerMode: String? = null,
    /** online | requests | request | checkup: opens a Jade-Server page (screenshots, demo server). */
    val route: String? = null,
    /** welcome|choice|server|pair|account|away: the first run, stopped at that step. */
    val onboarding: String? = null,
)

@Composable
fun RootView(demo: DemoOptions) {
    Box(Modifier.fillMaxSize()) {
        when (val phase = model.phase) {
            AppModel.Phase.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            AppModel.Phase.SignedOut -> LoginScreen(demo.onboarding)
            is AppModel.Phase.SignedIn -> {
                key(phase.library) { RootTabs(demo) }
                // "Hai un Jade-Server?": after the first sign-in, from Impostazioni or from a jade://pair link.
                AnimatedVisibility(model.showsServerSetup, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    JadeServerSetup { model.showsServerSetup = false }
                }
            }
            is AppModel.Phase.Failed -> Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
                EmptyState(tr("Jade non riesce ad aprire la libreria"), Icons.Filled.Warning, phase.message)
            }
        }
        // Ascolta insieme: the invite sheet and the room as a guest, also before signing in to Jellyfin.
        model.jamJoin?.let { request -> JamJoinSheet(request) { model.jamJoin = null } }
        // Without an account there is no app around the room: it takes the whole screen. Signed in, the room
        // lives in the usual mini player and player (RootTabs).
        AnimatedVisibility(model.phase !is AppModel.Phase.SignedIn && model.jamGuest.status != JamGuestModel.Status.Idle, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            BackHandler { model.jamGuest.dismiss() }
            JamGuestScreen(close = null)
        }
    }
}

enum class AppTab {
    HOME, LIBRARY, SEARCH, ACCOUNT;

    val title: String
        get() = when (this) {
            HOME -> tr("Home")
            LIBRARY -> tr("Libreria")
            SEARCH -> tr("Ricerca")
            ACCOUNT -> tr("Impostazioni")
        }
}

/** The four tabs, with the mini player above the tab bar. */
@Composable
fun RootTabs(demo: DemoOptions) {
    var tab by remember {
        mutableStateOf(
            when (demo.route) {
                "online" -> AppTab.SEARCH
                "requests", "request" -> AppTab.LIBRARY
                "checkup" -> AppTab.ACCOUNT
                else -> null
            } ?: when (demo.tab) {
                "library" -> AppTab.LIBRARY
                "search" -> AppTab.SEARCH
                "account" -> AppTab.ACCOUNT
                else -> AppTab.HOME
            },
        )
    }
    val navigators = remember { AppTab.entries.associateWith { Navigator() } }
    var showsPlayer by remember { mutableStateOf(demo.player) }
    val holder = rememberSaveableStateHolder()
    val navigator = navigators.getValue(tab)

    // `demoAlbum` / `demoArtist`: open an album or artist page on Home (screenshots).
    LaunchedEffect(Unit) {
        val library = model.library ?: return@LaunchedEffect
        val home = navigators.getValue(AppTab.HOME)
        if (demo.album && home.stack.isEmpty()) library.dao.album("demo-al-smiths")?.let { home.push(Route.AlbumPage(it)) }
        if (demo.artist && home.stack.isEmpty()) library.artistForAlbum("demo-al-bigthief")?.let { home.push(Route.ArtistPage(it)) }
        when (demo.route) {
            "online" -> navigators.getValue(AppTab.SEARCH).push(Route.OnlineSearch("Vento Basso"))
            "requests" -> navigators.getValue(AppTab.LIBRARY).push(Route.Requests)
            "request" -> navigators.getValue(AppTab.LIBRARY).apply { push(Route.Requests); push(Route.RequestPage(41)) }
            "checkup" -> navigators.getValue(AppTab.ACCOUNT).push(Route.Checkup)
            "mix" -> model.loadHomeMixes().first.firstOrNull()?.let { home.push(Route.MixPage(it)) }
        }
    }

    // "Vai all'album / all'artista" from a menu or the player: opens the page on the current tab (Account has no pages: Library takes it).
    val pending = model.pendingRoute
    LaunchedEffect(pending) {
        val route = pending ?: return@LaunchedEffect
        model.pendingRoute = null
        val library = model.library ?: return@LaunchedEffect
        val page = when (route) {
            is AppRoute.AlbumPage -> library.dao.album(route.id)?.let { Route.AlbumPage(it) }
            is AppRoute.ArtistPage -> library.dao.artist(route.id)?.let { Route.ArtistPage(it) }
        } ?: return@LaunchedEffect
        showsPlayer = false
        if (tab == AppTab.ACCOUNT) tab = AppTab.LIBRARY
        navigators.getValue(tab).push(page)
    }

    // Joining a Jam opens the player.
    val jam = model.jamGuest.status
    LaunchedEffect(jam) { if (jam is JamGuestModel.Status.Connecting) showsPlayer = true }

    BackHandler(enabled = !showsPlayer && navigator.canPop) { navigator.pop() }
    BackHandler(enabled = !showsPlayer && !navigator.canPop && tab != AppTab.HOME) { tab = AppTab.HOME }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Black,
            bottomBar = {
                Column {
                    if (model.player.current != null || model.jamGuest.isActive) MiniPlayer { showsPlayer = true }
                    NavigationBar(containerColor = Color(0xFF0E0E0F)) {
                        AppTab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = t == tab,
                                onClick = { if (t == tab) navigators.getValue(t).popToRoot() else tab = t },
                                icon = {
                                    Icon(
                                        when (t) {
                                            AppTab.HOME -> Icons.Filled.Home
                                            AppTab.LIBRARY -> Icons.Filled.LibraryMusic
                                            AppTab.SEARCH -> Icons.Filled.Search
                                            AppTab.ACCOUNT -> Icons.Filled.Settings
                                        },
                                        null,
                                    )
                                },
                                label = { Text(t.title) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Jade, selectedTextColor = Jade, indicatorColor = Color.Transparent,
                                    unselectedIconColor = Secondary, unselectedTextColor = Secondary,
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                CompositionLocalProvider(LocalNavigator provides navigator) {
                    val top = navigator.stack.lastOrNull()
                    holder.SaveableStateProvider("${tab.name}-${navigator.stack.size}") {
                        if (top == null) {
                            CompositionLocalProvider(LocalIsRoot provides true) {
                                when (tab) {
                                    AppTab.HOME -> HomeScreen()
                                    AppTab.LIBRARY -> LibraryHomeScreen()
                                    AppTab.SEARCH -> SearchScreen()
                                    AppTab.ACCOUNT -> SettingsScreen()
                                }
                            }
                        } else {
                            key(top) { RouteScreen(top) }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(showsPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            val closePlayer = { model.jamGuest.dismiss(); showsPlayer = false }
            BackHandler { closePlayer() }
            CompositionLocalProvider(LocalNavigator provides navigator) {
                if (model.jamGuest.status != JamGuestModel.Status.Idle) JamGuestScreen(demo.playerMode == "queue", closePlayer)
                else PlayerScreen(
                    initialMode = when (demo.playerMode) {
                        "queue" -> PlayerMode.QUEUE
                        "lyrics" -> PlayerMode.LYRICS
                        else -> PlayerMode.SONG
                    },
                ) { showsPlayer = false }
            }
        }

        val ended = jam as? JamGuestModel.Status.Ended
        if (ended != null && !showsPlayer) {
            AlertDialog(
                onDismissRequest = { model.jamGuest.dismiss() },
                title = { Text(tr("Jam finita")) },
                text = { Text(ended.reason) },
                confirmButton = { TextButton(onClick = { model.jamGuest.dismiss() }) { Text("OK") } },
            )
        }
        if (model.asksToLeaveJam) {
            AlertDialog(
                onDismissRequest = { model.asksToLeaveJam = false },
                title = { Text(tr("Sei in una Jam")) },
                text = { Text(tr("Per ascoltare la tua musica esci prima dalla Jam. Per aggiungere brani alla coda di tutti usa il + nel lettore.")) },
                confirmButton = { TextButton(onClick = { model.asksToLeaveJam = false; model.jamGuest.leave() }) { Text(tr("Esci dalla Jam"), color = Danger) } },
                dismissButton = { TextButton(onClick = { model.asksToLeaveJam = false }) { Text(tr("Resta")) } },
            )
        }
    }
}

