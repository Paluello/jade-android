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
                "GET suggestions/hidden" -> return 200 to mapOf("items" to listOf(mapOf("kind" to "artist", "key" to "Enzo Jannacci", "label" to "Enzo Jannacci")))
                "GET library/health" -> return 200 to libraryHealth
                "GET library/checkup" -> return 200 to checkup
                "GET library/trash" -> return 200 to mapOf("items" to emptyList<Any>())
                "GET plays/summary" -> return 200 to mapOf("total" to 1284, "counted" to 1131, "skipped" to 153, "countedLast24h" to 37, "lastPlayedAt" to iso(-600))
                "POST plays" -> return 200 to mapOf("accepted" to 0)
                "POST library/index", "POST suggestions/hidden" -> return 200 to mapOf("ok" to true)
            }
            if (method == "GET" && path.startsWith("catalog/albums/")) return 200 to albumDetail(path.removePrefix("catalog/albums/"))
            if (method == "GET" && path.startsWith("catalog/artists/")) return 200 to mapOf("id" to "demo-mb-bigthief", "name" to "Big Thief", "albums" to albums)
            if (path.startsWith("requests/")) {
                val id = path.removePrefix("requests/").takeWhile { it.isDigit() }.toIntOrNull()
                requests.firstOrNull { it["id"] == id }?.let { return 200 to it }
            }
            return 404 to mapOf("error" to mapOf("code" to "not_found", "message" to "Non c'è nella demo."))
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
            "sources" to listOf(mapOf("id" to "import", "name" to "Cartella di importazione", "ok" to true)),
        )

        private val artists = listOf(mapOf("id" to "demo-mb-bigthief", "name" to "Big Thief", "disambiguation" to "Band indie folk di Brooklyn", "country" to "US"))

        private fun album(id: String, title: String, year: Int, inLibrary: Boolean = false, requestId: Int? = null, requestState: String? = null) =
            buildMap<String, Any> {
                put("id", id); put("title", title); put("artist", "Big Thief"); put("artistId", "demo-mb-bigthief")
                put("year", year); put("type", "Album"); put("inLibrary", inLibrary)
                if (requestId != null) put("requestId", requestId)
                if (requestState != null) put("requestState", requestState)
            }

        private val albums = listOf(
            album("demo-rg-dragon", "Dragon New Warm Mountain I Believe in You", 2022, inLibrary = true),
            album("demo-rg-capacity", "Capacity", 2017, requestId = 41, requestState = "awaiting_approval"),
            album("demo-rg-twohands", "Two Hands", 2019),
            album("demo-rg-ufof", "U.F.O.F.", 2019),
            album("demo-rg-masterpiece", "Masterpiece", 2016),
        )

        private val songs = listOf(
            mapOf("id" to "demo-rec-1", "title" to "Not", "artist" to "Big Thief", "lengthMs" to 366_000, "album" to albums[2]),
            mapOf("id" to "demo-rec-2", "title" to "Paul", "artist" to "Big Thief", "lengthMs" to 255_000, "album" to albums[4]),
            mapOf("id" to "demo-rec-3", "title" to "Cattails", "artist" to "Big Thief", "lengthMs" to 214_000, "album" to albums[3]),
        )

        private val capacityTracks = listOf("Pretty Things", "Shark Smile", "Capacity", "Watering", "Coma", "Great White Shark",
            "Mythological Beauty", "Objects", "Haley", "Mary", "Black Diamonds")

        private fun tracks(titles: List<String>) = titles.mapIndexed { index, title ->
            mapOf("disc" to 1, "position" to index + 1, "title" to title, "lengthMs" to 160_000 + (index * 37_000) % 140_000)
        }

        private fun albumDetail(id: String): Map<String, Any?> {
            val summary = albums.firstOrNull { it["id"] == id } ?: albums[2]
            val titles = if (id == "demo-rg-capacity") capacityTracks else (1..10).map { "Brano $it" }
            return buildMap {
                put("id", summary["id"]); put("title", summary["title"]); put("artist", "Big Thief"); put("year", summary["year"])
                put("defaultEditionId", "$id-ed"); put("inLibrary", summary["inLibrary"])
                put("editions", listOf(mapOf(
                    "id" to "$id-ed", "title" to summary["title"], "date" to "${summary["year"]}", "country" to "XW",
                    "status" to "Official", "formats" to listOf("Digital Media"), "trackCount" to titles.size, "tracks" to tracks(titles),
                )))
                summary["requestId"]?.let { put("requestId", it) }
            }
        }

        private val importSource = mapOf(
            "id" to 1, "source" to "import", "sourceName" to "Cartella di importazione", "username" to "",
            "folder" to "Big Thief - Capacity (2017) [FLAC]", "format" to "flac", "trackCount" to 11,
            "sizeBytes" to 312_000_000, "score" to 0.97, "autoOk" to true, "status" to "picked",
        )

        private val requests: List<Map<String, Any?>>
            get() {
                val me = mapOf("id" to "demo", "name" to "mattia")
                return listOf(
                    mapOf(
                        "id" to 41, "user" to me, "state" to "awaiting_approval", "releaseGroupId" to "demo-rg-capacity",
                        "releaseId" to "demo-rg-capacity-ed", "artist" to "Big Thief", "title" to "Capacity", "year" to 2017,
                        "trackCount" to 11, "createdAt" to iso(-3_000), "updatedAt" to iso(-1_200), "finishedAt" to iso(-1_200),
                        "checks" to mapOf("tracksMatch" to true, "durationsOk" to true, "tagged" to true, "cover" to true, "jellyfinRefreshed" to true),
                        "source" to importSource, "tracks" to tracks(capacityTracks),
                    ),
                    mapOf(
                        "id" to 42, "user" to me, "state" to "downloading", "releaseGroupId" to "demo-rg-exuvia",
                        "releaseId" to "demo-rg-exuvia-ed", "artist" to "Caparezza", "title" to "Exuvia", "year" to 2021,
                        "trackCount" to 13, "progress" to 0.62, "stepDetail" to "8 brani su 13", "createdAt" to iso(-900), "updatedAt" to iso(-20),
                    ),
                    mapOf(
                        "id" to 43, "user" to mapOf("id" to "demo-2", "name" to "Giulia"), "state" to "queued", "releaseGroupId" to "demo-rg-dalla",
                        "releaseId" to "demo-rg-dalla-ed", "artist" to "Lucio Dalla", "title" to "Lucio Dalla", "year" to 1979,
                        "trackCount" to 9, "createdAt" to iso(-300), "updatedAt" to iso(-300),
                    ),
                    mapOf(
                        "id" to 39, "user" to me, "state" to "approved", "releaseGroupId" to "demo-rg-strangeways",
                        "releaseId" to "demo-rg-strangeways-ed", "artist" to "The Smiths", "title" to "Strangeways, Here We Come",
                        "year" to 1987, "trackCount" to 10, "createdAt" to iso(-90_000), "updatedAt" to iso(-80_000), "finishedAt" to iso(-80_000),
                    ),
                    mapOf(
                        "id" to 37, "user" to me, "state" to "approved", "releaseGroupId" to "demo-rg-alba",
                        "releaseId" to "demo-rg-alba-ed", "artist" to "Brunori Sas", "title" to "A casa tutto bene",
                        "year" to 2017, "trackCount" to 11, "createdAt" to iso(-260_000), "updatedAt" to iso(-250_000), "finishedAt" to iso(-250_000),
                    ),
                )
            }

        // Song ids of the demo library: Smiths 1–10, Yellow House 11–14, Big Thief 15–22, Caparezza 23–27, Brunori Sas 28–32, Jannacci 33–36.
        private val forYou = listOf(
            mapOf("trackId" to "demo-t-9", "name" to "There Is a Light That Never Goes Out", "artist" to "The Smiths", "because" to mapOf("kind" to "favorite")),
            mapOf("trackId" to "demo-t-30", "name" to "Mio fratello Alessandro", "artist" to "Brunori Sas", "because" to mapOf("kind" to "similar", "artist" to "Caparezza")),
            mapOf("trackId" to "demo-t-16", "name" to "Time Escaping", "artist" to "Big Thief", "because" to mapOf("kind" to "top", "artist" to "Big Thief")),
            mapOf("trackId" to "demo-t-34", "name" to "Ho visto un re", "artist" to "Enzo Jannacci", "because" to mapOf("kind" to "genre", "tag" to "cantautorato")),
            mapOf("trackId" to "demo-t-25", "name" to "La caduta di Atlante", "artist" to "Caparezza", "because" to mapOf("kind" to "top", "artist" to "Caparezza")),
            mapOf("trackId" to "demo-t-19", "name" to "Dragon New Warm Mountain I Believe in You", "artist" to "Big Thief", "because" to mapOf("kind" to "tags", "artist" to "Yellow House", "tag" to "indie folk")),
        )

        private val rediscover = listOf(
            mapOf("trackId" to "demo-t-33", "name" to "Vengo anch'io. No, tu no", "artist" to "Enzo Jannacci", "because" to mapOf("kind" to "rediscover", "months" to 5)),
            mapOf("trackId" to "demo-t-2", "name" to "Frankly, Mr. Shankly", "artist" to "The Smiths", "because" to mapOf("kind" to "rediscover", "months" to 14)),
            mapOf("trackId" to "demo-t-28", "name" to "Il mondo si divide", "artist" to "Brunori Sas", "because" to mapOf("kind" to "rediscover", "months" to 4)),
            mapOf("trackId" to "demo-t-20", "name" to "Sparrow", "artist" to "Big Thief", "because" to mapOf("kind" to "rediscover", "months" to 3)),
        )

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
                        "artist" to "The Smiths", "title" to "The Queen Is Dead", "reason" to "musicbrainz",
                        "copies" to listOf(
                            mapOf("id" to "The Smiths/The Queen Is Dead (1986)", "name" to "The Queen Is Dead", "artist" to "The Smiths",
                                "albumId" to "demo-al-smiths", "tracks" to 10, "formats" to listOf("FLAC"), "sizeBytes" to 298_000_000,
                                "recommended" to true, "canMove" to true),
                            mapOf("id" to "The Smiths/The Queen Is Dead (2017 Remaster)", "name" to "The Queen Is Dead (2017 Remaster)",
                                "artist" to "The Smiths", "tracks" to 10, "formats" to listOf("MP3"), "sizeBytes" to 98_000_000,
                                "recommended" to false, "addedByJade" to mapOf("requestId" to 12, "at" to iso(-1_200_000)), "canMove" to true),
                        ),
                    ),
                    mapOf(
                        "artist" to "Caparezza", "title" to "Prisoner 709", "reason" to "name",
                        "copies" to listOf(
                            mapOf("id" to "Caparezza/Prisoner 709 (2017)", "name" to "Prisoner 709", "artist" to "Caparezza",
                                "albumId" to "demo-al-caparezza", "tracks" to 16, "formats" to listOf("FLAC"), "sizeBytes" to 412_000_000,
                                "recommended" to true, "canMove" to true),
                            mapOf("id" to "Caparezza/Prisoner 709", "name" to "Prisoner 709", "artist" to "Caparezza", "tracks" to 14,
                                "formats" to listOf("MP3"), "sizeBytes" to 121_000_000, "recommended" to false, "canMove" to true),
                        ),
                    ),
                ),
                "damaged" to listOf(
                    mapOf("kind" to "incomplete", "requestId" to 31, "artist" to "Brunori Sas",
                        "title" to "Vol. 3 – Il cammino di Santiago in taxi", "expected" to 11, "found" to 9),
                ),
                "stuck" to emptyList<Any>(),
                "pathsKnown" to true, "indexedAt" to iso(-7_200), "indexing" to false, "trashDays" to 30,
            )
    }
}
