package me.paluello.jade.core.server

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import me.paluello.jade.core.http.HttpRequest
import me.paluello.jade.core.http.HttpResponse
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.http.buildUrl
import me.paluello.jade.core.i18n.AppLanguage
import me.paluello.jade.core.i18n.tr
import me.paluello.jade.core.jellyfin.JellyfinError
import me.paluello.jade.core.jellyfin.ServerAddress
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.URI
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

sealed class JadeServerError(message: String) : Exception(message) {
    object InvalidAddress : JadeServerError("invalid address")
    /** Nothing answers at that address. */
    object Unreachable : JadeServerError("unreachable")
    /** The same, for a server paired through iroh: it has no address to check and any network will do. */
    object PairedUnreachable : JadeServerError("paired server unreachable")
    /** Something answers, but it is not a Jade-Server. */
    object NotJadeServer : JadeServerError("not jade-server")
    /** The saved access is no longer valid: connect again. */
    object Unauthorized : JadeServerError("unauthorized")
    class Api(val code: String, val apiMessage: String) : JadeServerError("$code: $apiMessage")
    /** The album is already in the library (`409 already_in_library`): nothing was requested. */
    class AlreadyInLibrary(val album: OwnedAlbum) : JadeServerError("already in library")
    object Decoding : JadeServerError("decoding")

    /** Message shown to the person, in the app language. */
    val localized: String
        get() = when (this) {
            InvalidAddress -> tr("L'indirizzo non è valido.")
            Unreachable -> tr("Non trovo Jade-Server a quell'indirizzo. Controlla che sia acceso e che il telefono sia nella stessa rete.")
            PairedUnreachable -> tr("Non riesco a collegarmi a Jade-Server. Controlla che sia acceso e che il telefono abbia internet, poi riprova.")
            NotJadeServer -> tr("A quell'indirizzo risponde qualcosa, ma non è Jade-Server.")
            Unauthorized -> tr("Jade-Server non riconosce il tuo accesso a Jellyfin. Esci e rientra in Jade, poi riprova.")
            is Api -> apiText(code) ?: apiMessage
            is AlreadyInLibrary -> tr("Ce l'hai già in libreria: %s – %s.", album.artist, album.name)
            Decoding -> tr("Jade-Server ha risposto in un formato inatteso. Forse va aggiornato.")
        }

    companion object {
        private fun apiText(code: String): String? = when (code) {
            "jellyfin_unreachable" -> tr("Jade-Server non riesce a raggiungere Jellyfin.")
            "catalog_unavailable" -> tr("MusicBrainz non risponde in questo momento. Riprova tra poco.")
            "not_found" -> tr("Non trovato.")
            "no_edition" -> tr("Questo album non ha edizioni da scaricare.")
            "no_tracks" -> tr("Questa edizione non ha l'elenco dei brani su MusicBrainz.")
            "invalid_state" -> tr("Questa azione non è più possibile: la richiesta è cambiata nel frattempo.")
            "unknown_candidate" -> tr("Questa copia non è più disponibile.")
            "busy" -> tr("L'album si sta spostando nella libreria, riprova tra un momento.")
            "admin_only" -> tr("Solo un amministratore di Jellyfin può farlo.")
            "no_seed" -> tr("Scegli un brano, un album o un artista.")
            "would_remove_all" -> tr("Di ogni album deve restare almeno una copia.")
            "not_a_duplicate" -> tr("La libreria è cambiata: ricarica il controllo e riprova.")
            "confirm_required" -> tr("Serve la conferma prima di spostare file.")
            "already_exists" -> tr("Nella libreria c'è già una cartella con quel nome.")
            else -> null
        }
    }
}

/** Message, in the app language, for any error from Jade-Server calls. */
val Throwable.jadeServerMessage: String get() = (this as? JadeServerError)?.localized ?: (message ?: tr("Errore sconosciuto"))

internal val serverJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

/** Client for the Jade-Server API (`/api/v1`). */
class JadeServerClient(
    val baseUrl: String,
    val token: String? = null,
    private val transport: HttpTransport,
    private val timeoutSeconds: Long = 45,
    /**
     * Called when nothing answers at [baseUrl]: puts the way to the server back in order and returns the
     * address to try once more (a new one if it changed), or null when there is no way.
     */
    private val recover: (suspend () -> String?)? = null,
) {
    constructor(link: JadeServerLink, transport: HttpTransport) : this(link.baseUrl, link.token, transport)

    // region Requests

    private fun request(method: String, path: String, query: List<Pair<String, String>> = emptyList(), body: ByteArray? = null): HttpRequest {
        val headers = mutableMapOf("Accept" to "application/json")
        if (token != null) headers["Authorization"] = "Bearer $token"
        if (body != null) headers["Content-Type"] = "application/json"
        return HttpRequest(method, buildUrl(baseUrl, "api/v1/$path", query), headers, body, timeoutSeconds)
    }

    private suspend fun send(request: HttpRequest): ByteArray {
        val response = try {
            transport.send(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val url = (if (canRepeat(request, e)) recover?.invoke() else null) ?: throw JadeServerError.Unreachable
            try {
                transport.send(moved(request, url))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw JadeServerError.Unreachable
            }
        }
        if (response.status in 200..299) return response.body
        val body = runCatching { serverJson.decodeFromString(ApiErrorBody.serializer(), response.text) }.getOrNull()
        if (body != null) {
            if (response.status == 401 && body.error.code in setOf("invalid_token", "not_signed_in")) throw JadeServerError.Unauthorized
            val owned = body.error.album
            if (body.error.code == "already_in_library" && owned != null) throw JadeServerError.AlreadyInLibrary(owned)
            throw JadeServerError.Api(body.error.code, body.error.message)
        }
        throw if (response.status == 401) JadeServerError.Unauthorized else JadeServerError.NotJadeServer
    }

    private fun <T> decode(serializer: KSerializer<T>, data: ByteArray): T = try {
        serverJson.decodeFromString(serializer, data.decodeToString())
    } catch (e: Exception) {
        throw JadeServerError.Decoding
    }

    private suspend inline fun <reified T> get(path: String, query: List<Pair<String, String>> = emptyList()): T =
        decode(serializer<T>(), send(request("GET", path, query)))

    private suspend inline fun <reified T> post(path: String, json: JsonObject? = null): T =
        decode(serializer<T>(), send(request("POST", path, body = (json ?: JsonObject(emptyMap())).toString().encodeToByteArray())))

    // endregion

    suspend fun health(): ServerHealth {
        val health: ServerHealth = try {
            get("health")
        } catch (e: JadeServerError.Decoding) {
            throw JadeServerError.NotJadeServer
        }
        if (health.name != "Jade-Server") throw JadeServerError.NotJadeServer
        return health
    }

    private fun challenge(): Pair<String, HttpRequest> {
        val nonce = IdentityProof.nonce()
        return nonce to request("GET", "identity", listOf("nonce" to nonce))
    }

    /** Whether anything answers, without waiting for the services behind the server (as [health] does). */
    suspend fun isAnswering(): Boolean = answerTo(challenge().second) != null

    /** Asks the server to prove it is the one paired with this phone. Use it on a client without a token. */
    suspend fun identity(key: String): ServerIdentity {
        val (nonce, request) = challenge()
        val response = answerTo(request) ?: return ServerIdentity.UNREACHABLE
        if (response.status == 200) {
            val reply = runCatching { serverJson.decodeFromString(IdentityReply.serializer(), response.text) }.getOrNull()
            return if (reply?.proof == IdentityProof.proof(nonce, key)) ServerIdentity.PROVEN else ServerIdentity.OTHER
        }
        return try {
            health()
            ServerIdentity.UNPROVEN
        } catch (_: JadeServerError) {
            ServerIdentity.OTHER
        }
    }

    private suspend fun answerTo(request: HttpRequest): HttpResponse? = try {
        transport.send(request)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Signs in with the Jellyfin session the app already has: no password to type. */
    suspend fun signIn(jellyfinToken: String): JadeServerLink {
        val response: LoginResponse = post("auth/jellyfin", buildJsonObject { put("token", jellyfinToken) })
        return JadeServerLink(baseUrl, response.token, response.user)
    }

    suspend fun searchAlbums(query: String): List<CatalogAlbum> =
        get<SearchAlbumsResponse>("catalog/search", listOf("q" to query, "type" to "album")).albums

    suspend fun searchArtists(query: String): List<CatalogArtist> =
        get<SearchArtistsResponse>("catalog/search", listOf("q" to query, "type" to "artist")).artists

    suspend fun searchSongs(query: String): List<CatalogSong> =
        get<SearchTracksResponse>("catalog/search", listOf("q" to query, "type" to "track")).tracks

    suspend fun artist(id: String): CatalogArtistDetail = get("catalog/artists/$id")
    suspend fun album(id: String): CatalogAlbumDetail = get("catalog/albums/$id")

    /** Asks for an album. Throws [JadeServerError.AlreadyInLibrary] when the server finds it in the library, unless [force]. */
    suspend fun requestAlbum(releaseGroupId: String, releaseId: String?, force: Boolean = false): CreateRequestResponse =
        post("requests", buildJsonObject {
            put("releaseGroupId", releaseGroupId)
            if (releaseId != null) put("releaseId", releaseId)
            if (force) put("force", true)
        })

    suspend fun requests(): List<AlbumRequest> = get<RequestList>("requests").requests
    suspend fun request(id: Int): AlbumRequest = get("requests/$id")
    /** Whether Soulseek, Jellyfin and the disk work. Older servers (before 1.3) answer 404. */
    suspend fun status(): ServerStatus = get("status")
    /** How to reach the server through iroh from outside home (Jade-Server 1.5+). */
    suspend fun bridge(): BridgeInfo = get("bridge")
    suspend fun summary(): RequestSummary = get("requests/summary")
    suspend fun approve(id: Int): AlbumRequest = post("requests/$id/approve")

    suspend fun reject(id: Int, reason: String?, tryAnother: Boolean): AlbumRequest =
        post("requests/$id/reject", buildJsonObject {
            put("tryAnother", tryAnother)
            if (!reason.isNullOrEmpty()) put("reason", reason)
        })

    suspend fun pick(id: Int, candidateId: Int): AlbumRequest = post("requests/$id/pick", buildJsonObject { put("candidateId", candidateId) })
    suspend fun retry(id: Int): AlbumRequest = post("requests/$id/retry")
    suspend fun cancel(id: Int): AlbumRequest = decode(AlbumRequest.serializer(), send(request("DELETE", "requests/$id")))

    /** Sends finished plays (at most 1,000 at a time). The server ignores ones it already has. */
    suspend fun sendPlays(plays: List<PlayUpload>): Int {
        val body = buildJsonArray {
            for (p in plays) add(buildJsonObject {
                put("trackId", p.trackId)
                put("startedAt", p.startedAt.truncatedTo(ChronoUnit.SECONDS).toString())
                put("secondsPlayed", p.secondsPlayed)
                put("durationSeconds", p.durationSeconds)
                put("skipped", p.skipped)
                put("source", p.source)
                if (p.context != null) put("context", p.context)
            })
        }
        return decode(PlaysAccepted.serializer(), send(request("POST", "plays", body = body.toString().encodeToByteArray()))).accepted
    }

    // region Mixes

    suspend fun mixes(language: String = AppLanguage.code, zone: ZoneId = ZoneId.systemDefault()): List<MixSummary> =
        get<MixList>("mixes", mixQuery(language, zone)).mixes

    suspend fun mix(id: String, language: String = AppLanguage.code, zone: ZoneId = ZoneId.systemDefault()): MixDetail =
        get("mixes/${pathSafe(id)}", mixQuery(language, zone))

    /** "Altri brani": the mix made again with other songs (same id). Some mixes come back as they were. */
    suspend fun refreshMix(id: String, language: String = AppLanguage.code, zone: ZoneId = ZoneId.systemDefault()): MixDetail =
        decode(MixDetail.serializer(), send(request("POST", "mixes/${pathSafe(id)}/refresh", mixQuery(language, zone), "{}".encodeToByteArray())))

    suspend fun mixOptions(language: String = AppLanguage.code): MixOptions = get("mixes/options", listOf("lang" to language))

    /** "Crea un mix": a new mix (kind `custom`, kept 7 days). 409 `learning` and 404 `nothing_found` come as [JadeServerError.Api]. */
    suspend fun createMix(mood: String?, seed: MixSeed?, minutes: Int, language: String = AppLanguage.code, zone: ZoneId = ZoneId.systemDefault()): MixDetail {
        val body = buildJsonObject {
            put("minutes", minutes)
            if (mood != null) put("mood", mood)
            if (seed != null) put("seed", buildJsonObject { put("kind", seed.kind); put("value", seed.value) })
        }
        return decode(MixDetail.serializer(), send(request("POST", "mixes", mixQuery(language, zone), body.toString().encodeToByteArray())))
    }

    suspend fun deleteMix(id: String) {
        send(request("DELETE", "mixes/${pathSafe(id)}"))
    }

    // endregion

    // region Suggestions

    suspend fun forYou(limit: Int = 50): SuggestionList = get("suggestions/for-you", listOf("limit" to limit.toString()))
    suspend fun rediscover(limit: Int = 30): SuggestionList = get("suggestions/rediscover", listOf("limit" to limit.toString()))

    /** A radio from a song, an album or an artist (by name); give one of them. */
    suspend fun radio(trackId: String? = null, albumId: String? = null, artist: String? = null, limit: Int = 50): SuggestionList {
        val query = mutableListOf("limit" to limit.toString())
        if (trackId != null) query += "trackId" to trackId
        if (albumId != null) query += "albumId" to albumId
        if (artist != null) query += "artist" to artist
        return get("suggestions/radio", query)
    }

    /** [kind] is "track", "album" or "artist"; [key] is the song or album id, or the artist's name. */
    suspend fun hide(kind: String, key: String, label: String) {
        send(request("POST", "suggestions/hidden", body = buildJsonObject {
            put("kind", kind); put("key", key); put("label", label)
        }.toString().encodeToByteArray()))
    }

    suspend fun unhide(kind: String, key: String) {
        send(request("DELETE", "suggestions/hidden", listOf("kind" to kind, "key" to key)))
    }

    suspend fun hidden(): List<HiddenSuggestion> = get<HiddenList>("suggestions/hidden").items
    suspend fun libraryHealth(): LibraryHealth = get("library/health")

    /** Starts reading the library again now (administrators only). */
    suspend fun indexLibrary() { send(request("POST", "library/index", body = "{}".encodeToByteArray())) }

    // region Library checkup (administrators)

    suspend fun libraryCheckup(): LibraryCheckup = get("library/checkup")

    /** Moves the chosen copies (their `id`) into the server's trash. The person has confirmed it in the app. */
    suspend fun moveToTrash(folders: List<String>): List<MovedCopy> =
        post<MovedCopies>("library/checkup/move-to-trash", buildJsonObject {
            put("folders", buildJsonArray { folders.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            put("confirm", true)
        }).moved

    suspend fun trash(): List<TrashItem> = get<TrashList>("library/trash").items

    suspend fun restore(item: TrashItem) {
        send(request("POST", "library/trash/restore", body = buildJsonObject {
            put("batch", item.batch); put("folder", item.folder)
        }.toString().encodeToByteArray()))
    }

    // endregion

    suspend fun playsSummary(): PlaysSummary = get("plays/summary")

    // Lyrics (server 1.4 and later; older servers answer 404)
    suspend fun lyricsReport(trackId: String): LyricsReport = get("lyrics/tracks/$trackId")

    /** Songs whose lyrics the server changed after `since` (the `until` of the previous answer; null the first time). */
    suspend fun lyricsChanges(since: String?): LyricsChanges = get("lyrics/changes", since?.let { listOf("since" to it) } ?: emptyList())

    /** Tells the server, without the person doing anything, that a song's lyrics were opened and closed at once. */
    suspend fun sendLyricsSignal(trackId: String, kind: String = "closed_quickly"): Boolean =
        post<SignalRecorded>("lyrics/signals", buildJsonObject { put("trackId", trackId); put("kind", kind) }).recorded

    // endregion

    companion object {
        const val DEFAULT_PORT = 8484

        /**
         * A read can always be asked again. Anything else only if it never left the phone, so that an
         * album is not requested twice when just the answer was lost.
         */
        internal fun canRepeat(request: HttpRequest, error: Throwable): Boolean =
            request.method == "GET" || generateSequence(error) { it.cause }.take(5).any {
                it is ConnectException || it is UnknownHostException || it is NoRouteToHostException
            }

        /** The same request at another address of the same server. */
        internal fun moved(request: HttpRequest, base: String): HttpRequest {
            val path = request.url.indexOf("/api/v1/")
            return if (path < 0) request else request.copy(url = base.trimEnd('/') + request.url.substring(path))
        }

        internal fun mixQuery(language: String, zone: ZoneId): List<Pair<String, String>> {
            val offset = zone.rules.getOffset(Instant.now()).totalSeconds / 60
            return listOf("lang" to language, "tz" to zone.id, "tzOffset" to offset.toString())
        }

        internal fun pathSafe(id: String): String = me.paluello.jade.core.http.encode(id)

        /** Where Jade-Server probably is: the same machine as Jellyfin, port 8484. */
        fun guesses(nearJellyfin: String): List<String> {
            val host = try { URI(nearJellyfin).host } catch (e: Exception) { null }
            if (host.isNullOrEmpty()) return emptyList()
            val h = if (host.contains(":") && !host.startsWith("[")) "[$host]" else host
            return listOf("http://$h:$DEFAULT_PORT", "https://$h:$DEFAULT_PORT")
        }

        /** Base URLs to try for what the person typed. Without a port, 8484 is tried after the plain address. */
        fun candidates(input: String): List<String> {
            val parsed = try { ServerAddress.candidates(input) } catch (e: JellyfinError) { throw JadeServerError.InvalidAddress }
            val result = mutableListOf<String>()
            for (url in parsed) {
                val uri = URI(url)
                if (uri.port < 0) {
                    val path = uri.rawPath ?: ""
                    val h = if (uri.host.contains(":") && !uri.host.startsWith("[")) "[${uri.host}]" else uri.host
                    result += "${uri.scheme}://$h:$DEFAULT_PORT$path"
                }
                result += url
            }
            // Without a scheme ServerAddress puts https first; at home Jade-Server is usually plain http.
            return result.filter { it.startsWith("http://") } + result.filter { !it.startsWith("http://") }
        }

        /** The first address that answers as a Jade-Server, with its health. */
        suspend fun find(among: List<String>, transport: HttpTransport, timeoutSeconds: Long = 3): Pair<String, ServerHealth>? {
            for (url in among) {
                val client = JadeServerClient(url, transport = transport, timeoutSeconds = timeoutSeconds)
                val health = try { client.health() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (health != null) return url to health
            }
            return null
        }
    }
}

