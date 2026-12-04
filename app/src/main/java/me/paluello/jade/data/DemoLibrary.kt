package me.paluello.jade.data

import me.paluello.jade.core.logic.ArtistNameKey
import java.time.Instant

/** A small sample library for screenshots and demos (the "demo" launch extra). Never touches a server. */
suspend fun Library.seedDemoLibrary(now: Instant = Instant.now()) = transaction {
    val albums = listOf(
        DemoAlbum("Stanze vuote", "Le Persiane", "smiths", 1986, listOf("Stanze vuote", "Lettera al sindaco", "Il tram delle sei", "Nessuno alla porta", "Giardini d'inverno", "Parole grosse", "Il ragazzo del bar", "Domenica lunga", "Lampioni", "Altre storie")),
        DemoAlbum("Viste migliori", "Marea Bassa", "yellowhouse", 2021, listOf("Viste migliori", "Ponte basso", "Sabbia", "Fine estate")),
        DemoAlbum("Montagna calda", "Vento Basso", "bigthief", 2022, listOf("Neve tardi", "Fiato corto", "Ruggine", "Certezze", "Montagna calda", "Fili d'erba", "Ultima corsa", "Curva stretta")),
        DemoAlbum("Cella 12", "Tuono Gentile", "caparezza", 2017, listOf("Specchi rotti", "Cella 12", "Il peso del cielo", "Psiche a noleggio", "Biglietto di sola andata")),
        DemoAlbum("Fischio", "Ottavio Riva", "brunori", 2020, listOf("Metà e metà", "Succede anche a noi", "Mia sorella Irene", "Senza fretta", "Oltre la siepe")),
        DemoAlbum("Canzoni di cortile", "Gino Ferla", "jannacci", 1975, listOf("Tram numero nove", "Il sarto di via Sarpi", "La fabbrica di vetro", "Le scarpe di tela")),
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
