package me.paluello.jade.data

import me.paluello.jade.core.logic.ArtistNameKey
import java.time.Instant

/** A small sample library for screenshots and demos (the "demo" launch extra). Never touches a server. */
suspend fun Library.seedDemoLibrary(now: Instant = Instant.now()) = transaction {
    val albums = listOf(
        DemoAlbum("The Queen Is Dead", "The Smiths", "smiths", 1986, listOf("The Queen Is Dead", "Frankly, Mr. Shankly", "I Know It's Over", "Never Had No One Ever", "Cemetry Gates", "Bigmouth Strikes Again", "The Boy with the Thorn in His Side", "Vicar in a Tutu", "There Is a Light That Never Goes Out", "Some Girls Are Bigger Than Others")),
        DemoAlbum("Better Views", "Yellow House", "yellowhouse", 2021, listOf("[Brano 1]", "[Brano 2]", "[Brano 3]", "[Brano 4]")),
        DemoAlbum("Dragon New Warm Mountain I Believe in You", "Big Thief", "bigthief", 2022, listOf("Change", "Time Escaping", "Spud Infinity", "Certainty", "Dragon New Warm Mountain I Believe in You", "Sparrow", "Little Things", "Heavy Bend")),
        DemoAlbum("Prisoner 709", "Caparezza", "caparezza", 2017, listOf("Prosopagno sia!", "Prisoner 709", "La caduta di Atlante", "Forever Jung", "Il testo che avrei voluto scrivere")),
        DemoAlbum("Cip!", "Brunori Sas", "brunori", 2020, listOf("Il mondo si divide", "Capita così", "Mio fratello Alessandro", "Anche senza di noi", "Al di là dell'amore")),
        DemoAlbum("Grandi successi", "Enzo Jannacci", "jannacci", 1975, listOf("Vengo anch'io. No, tu no", "Ho visto un re", "Vincenzina e la fabbrica", "El portava i scarp del tennis")),
    )
    var trackIndex = 0
    albums.forEachIndexed { offset, album ->
        dao.upsertArtists(listOf(Artist("demo-ar-${album.key}", album.artist, album.artist.lowercase(), null, ArtistNameKey.make(album.artist))))
        val albumId = "demo-al-${album.key}"
        dao.upsertAlbums(listOf(Album(albumId, album.title, album.title.lowercase(), "demo-ar-${album.key}", album.artist, album.year, null,
            now.minusSeconds(offset * 86_400L))))
        dao.upsertTracks(album.tracks.mapIndexed { n, name ->
            trackIndex += 1
            Track("demo-t-$trackIndex", name, albumId, album.artist, album.artist, 1, n + 1, (150 + (trackIndex * 37) % 180).toDouble(),
                isFavorite = trackIndex % 4 == 0)
        })
    }
    listOf("demo-t-3", "demo-t-17", "demo-t-24", "demo-t-12").forEachIndexed { i, id ->
        val at = now.minusSeconds(i * 3600L)
        dao.insertPlay(Play(trackId = id, playedAt = at, endedAt = at.plusSeconds(200), counted = true, sentToJellyfin = true, sentToServer = true))
    }
}

private data class DemoAlbum(val title: String, val artist: String, val key: String, val year: Int, val tracks: List<String>)
