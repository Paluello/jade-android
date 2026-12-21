package me.paluello.jade.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import me.paluello.jade.data.Album
import me.paluello.jade.data.Artist
import me.paluello.jade.data.Playlist

/** Pages that open on top of a tab, like a navigation stack on iPhone. */
sealed interface Route {
    data class AlbumPage(val album: Album) : Route
    data class ArtistPage(val artist: Artist) : Route
    data class PlaylistPage(val playlist: Playlist) : Route
    data class Discography(val artist: Artist) : Route
    data object Artists : Route
    data object Albums : Route
    data object Liked : Route
    data object Playlists : Route
    data object Downloads : Route
    data object DownloadQueue : Route
    data object Requests : Route
    data object Suggestions : Route
    data object Checkup : Route
    data object Trash : Route
    data class DuplicatePage(val group: me.paluello.jade.core.server.DuplicateAlbum, val trashDays: Int) : Route
    data class OnlineSearch(val query: String) : Route
    data class CatalogAlbumPage(val id: String, val title: String) : Route
    data class CatalogArtistPage(val id: String, val name: String) : Route
    data class RequestPage(val id: Int) : Route
    data class MixPage(val mix: me.paluello.jade.ui.server.HomeMix) : Route
    data object SettingsAccount : Route
    data object SettingsConnection : Route
    data object SettingsLibrary : Route
    data object SettingsDownloads : Route
    data object SettingsJadeServer : Route
    data object SettingsJam : Route
    data object SettingsAppearance : Route
}

/** One tab's stack of pages. Empty means the tab's own first screen. */
class Navigator(val stack: SnapshotStateList<Route> = mutableStateListOf()) {
    val canPop: Boolean get() = stack.isNotEmpty()
    fun push(route: Route) { stack.add(route) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun popToRoot() { stack.clear() }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No navigator") }

/** Draws the page for a route. */
@Composable
fun RouteScreen(route: Route) {
    when (route) {
        is Route.AlbumPage -> me.paluello.jade.ui.screens.AlbumDetailScreen(route.album)
        is Route.ArtistPage -> me.paluello.jade.ui.screens.ArtistDetailScreen(route.artist)
        is Route.PlaylistPage -> me.paluello.jade.ui.screens.PlaylistDetailScreen(route.playlist)
        is Route.Discography -> me.paluello.jade.ui.screens.DiscographyScreen(route.artist)
        Route.Artists -> me.paluello.jade.ui.screens.ArtistsScreen()
        Route.Albums -> me.paluello.jade.ui.screens.AlbumsGridScreen()
        Route.Liked -> me.paluello.jade.ui.screens.LikedSongsScreen()
        Route.Playlists -> me.paluello.jade.ui.screens.PlaylistsScreen()
        Route.Downloads -> me.paluello.jade.ui.screens.DownloadsScreen()
        Route.DownloadQueue -> me.paluello.jade.ui.screens.DownloadQueueScreen()
        Route.Requests -> me.paluello.jade.ui.server.RequestsScreen()
        Route.Suggestions -> me.paluello.jade.ui.server.SuggestionSettingsScreen()
        Route.Checkup -> me.paluello.jade.ui.server.LibraryCheckupScreen()
        Route.Trash -> me.paluello.jade.ui.server.TrashScreen()
        is Route.DuplicatePage -> me.paluello.jade.ui.server.DuplicateAlbumScreen(route.group, route.trashDays)
        is Route.OnlineSearch -> me.paluello.jade.ui.server.OnlineSearchScreen(route.query)
        is Route.CatalogAlbumPage -> me.paluello.jade.ui.server.OnlineAlbumScreen(route)
        is Route.CatalogArtistPage -> me.paluello.jade.ui.server.OnlineArtistScreen(route)
        is Route.RequestPage -> me.paluello.jade.ui.server.RequestDetailScreen(route.id)
        is Route.MixPage -> me.paluello.jade.ui.server.MixDetailScreen(route.mix)
        Route.SettingsAccount -> me.paluello.jade.ui.settings.AccountPage()
        Route.SettingsConnection -> me.paluello.jade.ui.settings.ConnectionPage()
        Route.SettingsLibrary -> me.paluello.jade.ui.settings.LibraryPage()
        Route.SettingsDownloads -> me.paluello.jade.ui.settings.DownloadsPage()
        Route.SettingsJadeServer -> me.paluello.jade.ui.settings.JadeServerPage()
        Route.SettingsJam -> me.paluello.jade.ui.jam.JamScreen()
        Route.SettingsAppearance -> me.paluello.jade.ui.settings.AppearancePage()
    }
}
