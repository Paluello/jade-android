package me.paluello.jade.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.data.Album
import me.paluello.jade.data.Artist
import me.paluello.jade.data.Track
import me.paluello.jade.ui.AlbumCard
import me.paluello.jade.ui.Artwork
import me.paluello.jade.ui.DownloadButton
import me.paluello.jade.ui.EmptyState
import me.paluello.jade.ui.Jade
import me.paluello.jade.ui.LocalNavigator
import me.paluello.jade.ui.MenuItem
import me.paluello.jade.ui.Page
import me.paluello.jade.ui.PlayButtons
import me.paluello.jade.ui.Route
import me.paluello.jade.ui.Secondary
import me.paluello.jade.ui.TileFill
import me.paluello.jade.ui.TrackRow
import me.paluello.jade.ui.libraryFlow

/** The filter field on top of long lists (iOS `.searchable`). */
@Composable
fun FilterField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onSubmit: () -> Unit = {}) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        placeholder = { Text(placeholder, color = Secondary) },
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = Secondary) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, tr("Cancella")) }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSubmit() }),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = TileFill, focusedContainerColor = TileFill,
            unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent, focusedBorderColor = Jade.copy(alpha = 0.5f),
        ),
    )
}

/** Case- and accent-insensitive "contains", like `localizedStandardContains`. */
fun String.looselyContains(other: String): Boolean {
    fun fold(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    return fold(this).contains(fold(other))
}

@Composable
fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Artwork(artist.id, artist.imageTag, Modifier.size(44.dp), cornerRadius = 22.dp, pixelSize = 120)
        Text(artist.name)
    }
}

@Composable
fun ArtistsScreen() {
    val navigator = LocalNavigator.current
    val artists by libraryFlow(initial = emptyList<Artist>()) { it.dao.observeArtists() }
    var filter by rememberSaveable { mutableStateOf("") }
    val shown = if (filter.isEmpty()) artists else artists.filter { it.name.looselyContains(filter) }
    Page(tr("Artisti")) { padding ->
        Column(Modifier.padding(padding)) {
            FilterField(filter, { filter = it }, tr("Filtra artisti"))
            if (artists.isEmpty()) {
                EmptyState(tr("Nessun artista"), Icons.Filled.Mic, tr("Compaiono qui dopo la prima sincronizzazione."))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { artist -> ArtistRow(artist) { navigator.push(Route.ArtistPage(artist)) } }
            }
        }
    }
}

enum class AlbumSort {
    RECENT, TITLE, ARTIST, YEAR;

    val title: String
        get() = when (this) {
            RECENT -> tr("Aggiunti di recente")
            TITLE -> tr("Titolo")
            ARTIST -> tr("Artista")
            YEAR -> tr("Anno")
        }
}

@Composable
fun AlbumsGridScreen() {
    val albums by libraryFlow(initial = emptyList<Album>()) { it.dao.observeRecentlyAddedAlbums(100_000) }
    var sort by rememberSaveable { mutableStateOf(AlbumSort.RECENT) }
    var filter by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val filtered = if (filter.isEmpty()) albums else albums.filter { it.name.looselyContains(filter) || (it.albumArtistName ?: "").looselyContains(filter) }
    val shown = when (sort) {
        AlbumSort.RECENT -> filtered
        AlbumSort.TITLE -> filtered.sortedBy { it.sortName }
        AlbumSort.ARTIST -> filtered.sortedWith(compareBy({ it.albumArtistName ?: "" }, { it.sortName }))
        AlbumSort.YEAR -> filtered.sortedByDescending { it.year ?: 0 }
    }
    Page(tr("Album"), actions = {
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, tr("Ordina")) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                AlbumSort.entries.forEach { option ->
                    MenuItem(option.title, if (option == sort) Icons.Filled.Check else null) { sort = option; menu = false }
                }
            }
        }
    }) { padding ->
        Column(Modifier.padding(padding)) {
            FilterField(filter, { filter = it }, tr("Filtra album"))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.id }) { AlbumCard(it) }
            }
        }
    }
}

@Composable
fun LikedSongsScreen() {
    val tracks by libraryFlow(initial = emptyList<Track>()) { it.dao.observeLikedTracks() }
    Page(tr("Brani piaciuti"), actions = { DownloadButton(tracks) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (tracks.isNotEmpty()) item { PlayButtons(tracks, Modifier.padding(16.dp)) }
            else item {
                EmptyState(tr("Nessun brano piaciuto"), Icons.Filled.FavoriteBorder,
                    tr("Tieni premuto un brano e scegli Mi piace, oppure tocca il cuore nel player."))
            }
            items(tracks, key = { it.id }) { TrackRow(it, tracks, showsCover = true) }
        }
    }
}
