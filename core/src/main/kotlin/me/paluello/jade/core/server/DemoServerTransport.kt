package me.paluello.jade.core.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.paluello.jade.core.http.HttpRequest
import me.paluello.jade.core.http.HttpResponse
import me.paluello.jade.core.http.HttpTransport
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.temporal.ChronoUnit
import me.paluello.jade.core.i18n.tr

/**
 * A pretend Jade-Server for the demo mode (screenshots): answers every call with invented data and never
 * touches the network. The albums are the ones of the demo library, plus a few to request. Same data as iOS.
 */
class DemoServerTransport : HttpTransport {
    override suspend fun send(request: HttpRequest): HttpResponse {
        val uri = URI(request.url)
        val path = uri.path.substringAfter("/api/v1/")
        val query = uri.rawQuery.orEmpty().split("&").filter { it.contains("=") }.associate {
            val (k, v) = it.split("=", limit = 2)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
        val (status, body) = answer(request.method, path, query)
        return HttpResponse(status, json(body).toString().encodeToByteArray(), mapOf("Content-Type" to "application/json"))
    }

    companion object {
        const val BASE_URL = "http://192.168.1.20:8484"
        val link = JadeServerLink(BASE_URL, "demo", ServerUser("demo", "mattia", isAdmin = true))

        fun answer(method: String, path: String, query: Map<String, String>): Pair<Int, Any> {
            when ("$method $path") {
                "GET health" -> return 200 to health
                "POST auth/jellyfin" -> return 200 to mapOf("token" to "demo", "user" to mapOf("id" to "demo", "name" to "mattia", "isAdmin" to true))
                "GET catalog/search" -> return 200 to when (query["type"]) {
                    "artist" -> mapOf("artists" to artists)
                    "track" -> mapOf("tracks" to songs)
                    else -> mapOf("albums" to albums)
                }
                "GET requests" -> return 200 to mapOf("requests" to requests)
                "GET requests/summary" -> return 200 to mapOf("awaitingApproval" to 1, "needsPick" to 0, "active" to 2, "failed" to 0)
                "GET suggestions/for-you" -> return 200 to mapOf("status" to "ok", "tracks" to forYou)
                "GET suggestions/rediscover" -> return 200 to mapOf("status" to "ok", "tracks" to rediscover)
                "GET suggestions/radio" -> return 200 to mapOf("status" to "ok", "tracks" to forYou + rediscover)
                "GET mixes" -> return 200 to mapOf("generatedAt" to iso(-3_600), "mixes" to mixes.map { it.first })
                "GET mixes/options" -> return 200 to mapOf(
                    "moods" to listOf(
                        mapOf("key" to "chill", "name" to tr("Tranquillo")), mapOf("key" to "energy", "name" to tr("Carico")),
                        mapOf("key" to "focus", "name" to tr("Concentrato")), mapOf("key" to "melancholy", "name" to tr("Malinconico")),
                        mapOf("key" to "party", "name" to tr("Festa")),
                    ),
                    "genres" to listOf(
                        mapOf("key" to "cantautorato", "name" to tr("Cantautorato"), "trackCount" to 412),
                        mapOf("key" to "indie-folk", "name" to "Indie folk", "trackCount" to 188),
                        mapOf("key" to "punk", "name" to "Punk", "trackCount" to 96),
                    ),
                    "minutes" to listOf(30, 60, 120),
                )
                "POST mixes" -> return 200 to mixes[0].first + mapOf(
                    "id" to "demo-mix-custom", "kind" to "custom", "title" to tr("Cantautori tranquilli"), "featured" to false,
                    "tracks" to mixes[0].second,
                )
                "GET suggestions/hidden" -> return 200 to mapOf("items" to listOf(mapOf("kind" to "artist", "key" to "Gino Ferla", "label" to "Gino Ferla")))
                "GET library/health" -> return 200 to libraryHealth
                "GET library/checkup" -> return 200 to checkup
                "GET library/trash" -> return 200 to mapOf("items" to emptyList<Any>())
                "GET plays/summary" -> return 200 to mapOf("total" to 1284, "counted" to 1131, "skipped" to 153, "countedLast24h" to 37, "lastPlayedAt" to iso(-600))
                "POST plays" -> return 200 to mapOf("accepted" to 0)
                "POST library/index", "POST suggestions/hidden" -> return 200 to mapOf("ok" to true)
            }
            if (method == "GET" && path.startsWith("catalog/albums/")) return 200 to albumDetail(path.removePrefix("catalog/albums/"))
            if (method == "GET" && path.startsWith("catalog/artists/")) return 200 to mapOf("id" to "demo-mb-bigthief", "name" to "Vento Basso", "albums" to albums)
            if (method == "DELETE" && path.startsWith("mixes/")) return 204 to emptyMap<String, Any>()
            if (path.startsWith("mixes/")) {
                val id = path.removePrefix("mixes/").removeSuffix("/refresh")
                mixes.firstOrNull { it.first["id"] == id }?.let { (summary, tracks) -> return 200 to summary + mapOf("tracks" to tracks) }
            }
            if (path.startsWith("requests/")) {
                val id = path.removePrefix("requests/").takeWhile { it.isDigit() }.toIntOrNull()
                requests.firstOrNull { it["id"] == id }?.let { return 200 to it }
            }
            return 404 to mapOf("error" to mapOf("code" to "not_found", "message" to tr("Non c'è nella demo.")))
        }

        private fun json(value: Any?): JsonElement = when (value) {
            null -> JsonNull
            is JsonElement -> value
            is String -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to json(v) })
            is List<*> -> JsonArray(value.map { json(it) })
            else -> JsonPrimitive(value.toString())
        }

        private fun iso(secondsFromNow: Long): String = Instant.now().plusSeconds(secondsFromNow).truncatedTo(ChronoUnit.SECONDS).toString()

        private val health = mapOf(
            "name" to "Jade-Server", "version" to "1.2.1", "jellyfin" to "ok", "slskd" to "disabled",
            "sources" to listOf(mapOf("id" to "import", "name" to tr("Cartella di importazione"), "ok" to true)),
        )

        private val artists = listOf(mapOf("id" to "demo-mb-bigthief", "name" to "Vento Basso", "disambiguation" to tr("Band indie folk di Bologna"), "country" to "IT"))

        private fun album(id: String, title: String, year: Int, inLibrary: Boolean = false, requestId: Int? = null, requestState: String? = null) =
            buildMap<String, Any> {
                put("id", id); put("title", title); put("artist", "Vento Basso"); put("artistId", "demo-mb-bigthief")
                put("year", year); put("type", "Album"); put("inLibrary", inLibrary)
                if (requestId != null) put("requestId", requestId)
                if (requestState != null) put("requestState", requestState)
            }

        private val albums = listOf(
            album("demo-rg-dragon", "Montagna calda", 2022, inLibrary = true),
            album("demo-rg-capacity", "Capienza", 2017, requestId = 41, requestState = "awaiting_approval"),
            album("demo-rg-twohands", "Due mani", 2019),
            album("demo-rg-ufof", "Luci sul lago", 2019),
            album("demo-rg-masterpiece", "Capolavoro", 2016),
        )

        private val songs = listOf(
            mapOf("id" to "demo-rec-1", "title" to "Niente", "artist" to "Vento Basso", "lengthMs" to 366_000, "album" to albums[2]),
            mapOf("id" to "demo-rec-2", "title" to "Paolo", "artist" to "Vento Basso", "lengthMs" to 255_000, "album" to albums[4]),
            mapOf("id" to "demo-rec-3", "title" to "Canneti", "artist" to "Vento Basso", "lengthMs" to 214_000, "album" to albums[3]),
        )

        private val capacityTracks = listOf("Cose belle", "Sorriso", "Capienza", "Annaffiare", "Sonno", "Squalo",
            "Mitologia", "Oggetti", "Elena", "Maria", "Diamanti neri")

        private fun tracks(titles: List<String>) = titles.mapIndexed { index, title ->
            mapOf("disc" to 1, "position" to index + 1, "title" to title, "lengthMs" to 160_000 + (index * 37_000) % 140_000)
        }

        private fun albumDetail(id: String): Map<String, Any?> {
            val summary = albums.firstOrNull { it["id"] == id } ?: albums[2]
            val titles = if (id == "demo-rg-capacity") capacityTracks else (1..10).map { "Brano $it" }
            return buildMap {
                put("id", summary["id"]); put("title", summary["title"]); put("artist", "Vento Basso"); put("year", summary["year"])
                put("defaultEditionId", "$id-ed"); put("inLibrary", summary["inLibrary"])
                put("editions", listOf(mapOf(
                    "id" to "$id-ed", "title" to summary["title"], "date" to "${summary["year"]}", "country" to "XW",
                    "status" to "Official", "formats" to listOf("Digital Media"), "trackCount" to titles.size, "tracks" to tracks(titles),
                )))
                summary["requestId"]?.let { put("requestId", it) }
            }
        }

        private val importSource = mapOf(
            "id" to 1, "source" to "import", "sourceName" to tr("Cartella di importazione"), "username" to "",
            "folder" to "Vento Basso - Capienza (2017) [FLAC]", "format" to "flac", "trackCount" to 11,
            "sizeBytes" to 312_000_000, "score" to 0.97, "autoOk" to true, "status" to "picked",
        )

        private val requests: List<Map<String, Any?>>
            get() {
                val me = mapOf("id" to "demo", "name" to "mattia")
                return listOf(
                    mapOf(
                        "id" to 41, "user" to me, "state" to "awaiting_approval", "releaseGroupId" to "demo-rg-capacity",
                        "releaseId" to "demo-rg-capacity-ed", "artist" to "Vento Basso", "title" to "Capienza", "year" to 2017,
                        "trackCount" to 11, "createdAt" to iso(-3_000), "updatedAt" to iso(-1_200), "finishedAt" to iso(-1_200),
                        "checks" to mapOf("tracksMatch" to true, "durationsOk" to true, "tagged" to true, "cover" to true, "jellyfinRefreshed" to true),
                        "source" to importSource, "tracks" to tracks(capacityTracks),
                    ),
                    mapOf(
                        "id" to 42, "user" to me, "state" to "downloading", "releaseGroupId" to "demo-rg-exuvia",
                        "releaseId" to "demo-rg-exuvia-ed", "artist" to "Tuono Gentile", "title" to "Muta", "year" to 2021,
                        "trackCount" to 13, "progress" to 0.62, "stepDetail" to "8 brani su 13", "createdAt" to iso(-900), "updatedAt" to iso(-20),
                    ),
                    mapOf(
                        "id" to 43, "user" to mapOf("id" to "demo-2", "name" to "Giulia"), "state" to "queued", "releaseGroupId" to "demo-rg-dalla",
                        "releaseId" to "demo-rg-dalla-ed", "artist" to "Lia Montano", "title" to "Lia Montano", "year" to 1979,
                        "trackCount" to 9, "createdAt" to iso(-300), "updatedAt" to iso(-300),
                    ),
                    mapOf(
                        "id" to 39, "user" to me, "state" to "approved", "releaseGroupId" to "demo-rg-strangeways",
                        "releaseId" to "demo-rg-strangeways-ed", "artist" to "Le Persiane", "title" to "Strade strette",
                        "year" to 1987, "trackCount" to 10, "createdAt" to iso(-90_000), "updatedAt" to iso(-80_000), "finishedAt" to iso(-80_000),
                    ),
                    mapOf(
                        "id" to 37, "user" to me, "state" to "approved", "releaseGroupId" to "demo-rg-alba",
                        "releaseId" to "demo-rg-alba-ed", "artist" to "Ottavio Riva", "title" to "Tutto in ordine",
                        "year" to 2017, "trackCount" to 11, "createdAt" to iso(-260_000), "updatedAt" to iso(-250_000), "finishedAt" to iso(-250_000),
                    ),
                )
            }

        // Song ids of the demo library: Le Persiane 1–10, Marea Bassa 11–14, Vento Basso 15–22, Tuono Gentile 23–27, Ottavio Riva 28–32, Gino Ferla 33–36.
        private val forYou = listOf(
            mapOf("trackId" to "demo-t-9", "name" to "Lampioni", "artist" to "Le Persiane", "because" to mapOf("kind" to "favorite")),
            mapOf("trackId" to "demo-t-30", "name" to "Mia sorella Irene", "artist" to "Ottavio Riva", "because" to mapOf("kind" to "similar", "artist" to "Tuono Gentile")),
            mapOf("trackId" to "demo-t-16", "name" to "Fiato corto", "artist" to "Vento Basso", "because" to mapOf("kind" to "top", "artist" to "Vento Basso")),
            mapOf("trackId" to "demo-t-34", "name" to "Il sarto di via Sarpi", "artist" to "Gino Ferla", "because" to mapOf("kind" to "genre", "tag" to "cantautorato")),
            mapOf("trackId" to "demo-t-25", "name" to "Il peso del cielo", "artist" to "Tuono Gentile", "because" to mapOf("kind" to "top", "artist" to "Tuono Gentile")),
            mapOf("trackId" to "demo-t-19", "name" to "Montagna calda", "artist" to "Vento Basso", "because" to mapOf("kind" to "tags", "artist" to "Marea Bassa", "tag" to "indie folk")),
        )

        private val rediscover = listOf(
            mapOf("trackId" to "demo-t-33", "name" to "Tram numero nove", "artist" to "Gino Ferla", "because" to mapOf("kind" to "rediscover", "months" to 5)),
            mapOf("trackId" to "demo-t-2", "name" to "Lettera al sindaco", "artist" to "Le Persiane", "because" to mapOf("kind" to "rediscover", "months" to 14)),
            mapOf("trackId" to "demo-t-28", "name" to "Metà e metà", "artist" to "Ottavio Riva", "because" to mapOf("kind" to "rediscover", "months" to 4)),
            mapOf("trackId" to "demo-t-20", "name" to "Fili d'erba", "artist" to "Vento Basso", "because" to mapOf("kind" to "rediscover", "months" to 3)),
        )

        /** The demo's mixes: today's in the evening, the top of a genre, the weekly one and the rediscover one. */
        private val mixes: List<Pair<Map<String, Any>, List<Map<String, Any>>>>
            get() {
                val daily = mapOf(
                    "id" to "demo-mix-today", "kind" to "today", "title" to tr("Lunedì sera"), "subtitle" to "Le Persiane, Vento Basso, Ottavio Riva",
                    "description" to tr("Tranquillo, per staccare: i cantautori che ascolti la sera e brani simili che senti poco."),
                    "mood" to "chill", "status" to "ok", "trackCount" to forYou.size + 2, "featured" to true,
                    "coverTrackIds" to listOf("demo-t-9", "demo-t-16", "demo-t-30"), "updatedAt" to iso(-3_600), "expiresAt" to iso(36_000),
                )
                val genre = mapOf(
                    "id" to "demo-mix-genre", "kind" to "genre-top", "title" to tr("Top cantautori"), "subtitle" to tr("I tuoi più ascoltati del genere"),
                    "description" to tr("I brani di cantautorato che ascolti di più, dal primo in giù."),
                    "status" to "ok", "trackCount" to 4, "coverTrackIds" to listOf("demo-t-34", "demo-t-33", "demo-t-2"),
                )
                val weekly = mapOf(
                    "id" to "demo-mix-weekly", "kind" to "weekly", "title" to tr("La tua settimana"), "subtitle" to tr("Nuovo ogni lunedì"),
                    "description" to tr("Un giro tra artisti simili a quelli che hai ascoltato questa settimana."),
                    "mood" to "energy", "status" to "ok", "trackCount" to 4, "coverTrackIds" to listOf("demo-t-25", "demo-t-19", "demo-t-28"),
                )
                val again = mapOf(
                    "id" to "demo-mix-rediscover", "kind" to "rediscover", "title" to tr("Riscopri"), "subtitle" to tr("Li amavi, non li senti da mesi"),
                    "description" to tr("Brani che hai ascoltato tanto e poi lasciato lì."),
                    "status" to "ok", "trackCount" to rediscover.size, "coverTrackIds" to listOf("demo-t-33", "demo-t-2", "demo-t-20"),
                )
                val dailyTracks = forYou + listOf(
                    mapOf("trackId" to "demo-t-3", "name" to "Stanze vuote", "artist" to "Le Persiane", "because" to mapOf("kind" to "rediscover", "months" to 4)),
                    mapOf("trackId" to "demo-t-28", "name" to "Metà e metà", "artist" to "Ottavio Riva", "because" to mapOf("kind" to "similar", "artist" to "Le Persiane")),
                )
                return listOf(
                    daily to dailyTracks,
                    genre to listOf(forYou[3], rediscover[0], rediscover[1], forYou[1]),
                    weekly to listOf(forYou[4], forYou[5], rediscover[2], forYou[2]),
                    again to rediscover,
                )
            }

        private val libraryHealth: Map<String, Any>
            get() = mapOf(
                "tracks" to 4_812, "linked" to mapOf("recording" to 4_130, "artist" to 4_402, "releaseGroup" to 4_215),
                "artists" to mapOf("total" to 286, "profiled" to 241),
                "unlinkedAlbums" to listOf(mapOf("album" to "Registrazioni di casa", "albumArtist" to "Mattia", "tracks" to 7)),
                "indexedAt" to iso(-7_200), "indexing" to false,
            )

        private val checkup: Map<String, Any>
            get() = mapOf(
                "duplicates" to listOf(
                    mapOf(
                        "artist" to "Le Persiane", "title" to "Stanze vuote", "reason" to "musicbrainz",
                        "copies" to listOf(
                            mapOf("id" to "Le Persiane/Stanze vuote (1986)", "name" to "Stanze vuote", "artist" to "Le Persiane",
                                "albumId" to "demo-al-smiths", "tracks" to 10, "formats" to listOf("FLAC"), "sizeBytes" to 298_000_000,
                                "recommended" to true, "canMove" to true),
                            mapOf("id" to "Le Persiane/Stanze vuote (2017 Remaster)", "name" to "Stanze vuote (2017 Remaster)",
                                "artist" to "Le Persiane", "tracks" to 10, "formats" to listOf("MP3"), "sizeBytes" to 98_000_000,
                                "recommended" to false, "addedByJade" to mapOf("requestId" to 12, "at" to iso(-1_200_000)), "canMove" to true),
                        ),
                    ),
                    mapOf(
                        "artist" to "Tuono Gentile", "title" to "Cella 12", "reason" to "name",
                        "copies" to listOf(
                            mapOf("id" to "Tuono Gentile/Cella 12 (2017)", "name" to "Cella 12", "artist" to "Tuono Gentile",
                                "albumId" to "demo-al-caparezza", "tracks" to 16, "formats" to listOf("FLAC"), "sizeBytes" to 412_000_000,
                                "recommended" to true, "canMove" to true),
                            mapOf("id" to "Tuono Gentile/Cella 12", "name" to "Cella 12", "artist" to "Tuono Gentile", "tracks" to 14,
                                "formats" to listOf("MP3"), "sizeBytes" to 121_000_000, "recommended" to false, "canMove" to true),
                        ),
                    ),
                ),
                "damaged" to listOf(
                    mapOf("kind" to "incomplete", "requestId" to 31, "artist" to "Ottavio Riva",
                        "title" to "Vol. 3 – In taxi fino al mare", "expected" to 11, "found" to 9),
                ),
                "stuck" to emptyList<Any>(),
                "pathsKnown" to true, "indexedAt" to iso(-7_200), "indexing" to false, "trashDays" to 30,
            )
    }
}
