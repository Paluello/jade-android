package me.paluello.jade.core.jellyfin

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import me.paluello.jade.core.http.HttpRequest
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.http.TransportException
import me.paluello.jade.core.http.TransportTimeout
import me.paluello.jade.core.http.buildUrl
import java.time.Instant
import me.paluello.jade.core.i18n.tr

/** Client for the Jellyfin HTTP API used by Jade. */
class JellyfinClient(
    val baseUrl: String,
    val identity: ClientIdentity,
    private val transport: HttpTransport,
    val token: String? = null,
) {
    constructor(session: JellyfinSession, identity: ClientIdentity, transport: HttpTransport) :
        this(session.baseUrl, identity, transport, session.accessToken)

    fun withToken(token: String) = JellyfinClient(baseUrl, identity, transport, token)

    suspend fun publicInfo(timeoutSeconds: Long = 15): PublicServerInfo =
        get("System/Info/Public", timeoutSeconds = timeoutSeconds)

    suspend fun authenticate(username: String, password: String): JellyfinSession {
        val body = buildJsonObject { put("Username", username); put("Pw", password) }.toString().encodeToByteArray()
        val data = send(request("POST", "Users/AuthenticateByName", body = body))
        val result = decode(AuthenticationResult.serializer(), data)
        return JellyfinSession(baseUrl, result.serverId, result.user.id, result.user.name, result.accessToken)
    }

    /**
     * One page of the music library. Artists come from `/Artists/AlbumArtists`, so only artists
     * with albums show up; albums and tracks from `/Items`. Pages can be large, so they get more time.
     */
    suspend fun items(userId: String, kind: ItemKind, startIndex: Int, limit: Int, minDateLastSaved: Instant?): ItemsPage {
        val query = mutableListOf(
            "userId" to userId,
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "SortBy" to "SortName",
            "SortOrder" to "Ascending",
            "Fields" to ITEM_FIELDS,
            "EnableImageTypes" to "Primary",
            "EnableTotalRecordCount" to "true",
            "EnableUserData" to "true",
        )
        // Not `MinDateLastSaved`: Jellyfin 10.9 and 10.10 answer 500 to it (its SQL parameter is bound
        // under the wrong name). This one filters on the same date, in those versions and in 10.11.
        if (minDateLastSaved != null) query += "MinDateLastSavedForUser" to JellyfinDate.format(minDateLastSaved)
        if (kind == ItemKind.ARTIST) return get("Artists/AlbumArtists", query, ITEM_PAGE_TIMEOUT)
        query += "IncludeItemTypes" to kind.raw
        query += "Recursive" to "true"
        return get("Items", query, ITEM_PAGE_TIMEOUT)
    }

    /** Marks or unmarks an item as a favourite ("Brani piaciuti"). */
    suspend fun setFavorite(userId: String, itemId: String, isFavorite: Boolean) {
        send(request(if (isFavorite) "POST" else "DELETE", "UserFavoriteItems/$itemId", listOf("userId" to userId)))
    }

    /** Jellyfin's own "Instant Mix" from a song, album or artist: the radio used when Jade-Server is not there. */
    suspend fun instantMix(userId: String, itemId: String, limit: Int = 100): ItemsPage =
        get("Items/$itemId/InstantMix", listOf("userId" to userId, "Limit" to limit.toString(), "EnableImages" to "false"))

    /** Tells Jellyfin that the user listened to an item at [date] (also plays made offline and sent later). */
    suspend fun markPlayed(userId: String, itemId: String, date: Instant) {
        send(request("POST", "UserPlayedItems/$itemId", listOf("userId" to userId, "datePlayed" to JellyfinDate.format(date))))
    }

    /** The user's audio playlists (Jellyfin returns them all at once: there are never many). */
    suspend fun playlists(userId: String): ItemsPage = get("Items", listOf(
        "userId" to userId,
        "IncludeItemTypes" to tr("Playlist"),
        "MediaTypes" to "Audio",
        "Recursive" to "true",
        "SortBy" to "SortName",
        "Fields" to "SortName,DateCreated,ChildCount",
        "EnableImageTypes" to "Primary",
    ), ITEM_PAGE_TIMEOUT)

    /** One page of a playlist, in playlist order. */
    suspend fun playlistItems(userId: String, playlistId: String, startIndex: Int, limit: Int): ItemsPage =
        get("Playlists/$playlistId/Items", listOf(
            "userId" to userId,
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "Fields" to ITEM_FIELDS,
            "EnableImageTypes" to "Primary",
            "EnableTotalRecordCount" to "true",
            "EnableUserData" to "true",
        ), ITEM_PAGE_TIMEOUT)

    /** Lyrics stored on the server (Jellyfin 10.9+), or null when the song has none. */
    suspend fun lyrics(itemId: String): Lyrics? {
        val dto: LyricDto = try {
            get("Audio/$itemId/Lyrics")
        } catch (e: JellyfinError.Http) {
            if (e.code == 404) return null else throw e
        }
        return dto.toLyrics()
    }

    // region Request plumbing

    internal val authorizationHeader: String
        get() {
            fun q(s: String) = s.replace("\"", "'")
            var header = "MediaBrowser Client=\"Jade\", Device=\"${q(identity.deviceName)}\", DeviceId=\"${q(identity.deviceId)}\", Version=\"${q(identity.appVersion)}\""
            if (token != null) header += ", Token=\"$token\""
            return header
        }

    internal fun request(method: String, path: String, query: List<Pair<String, String>> = emptyList(),
                         body: ByteArray? = null, timeoutSeconds: Long = 15): HttpRequest {
        val headers = mutableMapOf("Authorization" to authorizationHeader, "Accept" to "application/json")
        if (body != null) headers["Content-Type"] = "application/json"
        return HttpRequest(method, buildUrl(baseUrl, path, query), headers, body, timeoutSeconds)
    }

    internal suspend fun send(request: HttpRequest): ByteArray {
        val response = try {
            transport.send(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: JellyfinError) {
            throw e
        } catch (e: TransportTimeout) {
            throw JellyfinError.TimedOut
        } catch (e: TransportException) {
            throw JellyfinError.ServerUnreachable
        } catch (e: Exception) {
            throw JellyfinError.ServerUnreachable
        }
        return when (response.status) {
            in 200..299 -> response.body
            401 -> throw JellyfinError.InvalidCredentials
            else -> throw JellyfinError.Http(response.status)
        }
    }

    internal suspend inline fun <reified T> get(path: String, query: List<Pair<String, String>> = emptyList(),
                                                timeoutSeconds: Long = 15): T =
        decode(serializer<T>(), send(request("GET", path, query, timeoutSeconds = timeoutSeconds)))

    internal fun <T> decode(serializer: KSerializer<T>, data: ByteArray): T = try {
        jellyfinJson.decodeFromString(serializer, data.decodeToString())
    } catch (e: Exception) {
        throw JellyfinError.Decoding
    }

    // endregion

    companion object {
        val MINIMUM_VERSION = listOf(10, 10, 0)
        const val ITEM_FIELDS = "SortName,DateCreated,ProductionYear,AlbumArtist,AlbumArtists,ArtistItems,Container"
        const val ITEM_PAGE_TIMEOUT = 60L

        /** Finds the first address that answers as a Jellyfin server and checks its version. */
        suspend fun connect(input: String, identity: ClientIdentity, transport: HttpTransport): Pair<JellyfinClient, PublicServerInfo> {
            for (candidate in ServerAddress.candidates(input)) {
                val client = JellyfinClient(candidate, identity, transport)
                val info = try {
                    // Short timeout: a plain-http server (e.g. on Tailscale) must not keep the https attempt waiting.
                    client.publicInfo(timeoutSeconds = 5)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    continue
                }
                if (!isSupported(info.version)) throw JellyfinError.UnsupportedVersion(info.version)
                return client to info
            }
            throw JellyfinError.ServerUnreachable
        }

        fun isSupported(version: String): Boolean {
            val parts = version.split(".").map { it.toIntOrNull() }
            if (parts.isEmpty() || parts.any { it == null }) return false
            val numbers = parts.filterNotNull()
            for (i in MINIMUM_VERSION.indices) {
                val have = numbers.getOrElse(i) { 0 }
                if (have != MINIMUM_VERSION[i]) return have > MINIMUM_VERSION[i]
            }
            return true
        }
    }
}

@kotlinx.serialization.Serializable
private data class AuthenticationResult(
    @kotlinx.serialization.SerialName("AccessToken") val accessToken: String,
    @kotlinx.serialization.SerialName("ServerId") val serverId: String,
    @kotlinx.serialization.SerialName("User") val user: User,
) {
    @kotlinx.serialization.Serializable
    data class User(@kotlinx.serialization.SerialName("Id") val id: String, @kotlinx.serialization.SerialName("Name") val name: String)
}

/** URLs the player and image views load directly: the token goes in the query. */
object JellyfinUrls {
    fun audioStream(session: JellyfinSession, deviceId: String, itemId: String): String =
        buildUrl(session.baseUrl, "Audio/$itemId/universal", listOf(
            "UserId" to session.userId,
            "DeviceId" to deviceId,
            "api_key" to session.accessToken,
            // What ExoPlayer plays as it is; anything else (ALAC, WMA…) the server converts to AAC over HLS.
            "Container" to "opus,webm|opus,mp3,aac,m4a|aac,m4b|aac,flac,ogg,oga,wav",
            "TranscodingContainer" to "mp4",
            "TranscodingProtocol" to "hls",
            "AudioCodec" to "aac",
            "MaxStreamingBitrate" to "140000000",
        ))

    /** The original file, as stored on the server: what Jade keeps for offline listening. */
    fun download(session: JellyfinSession, itemId: String): String =
        buildUrl(session.baseUrl, "Items/$itemId/Download", listOf("api_key" to session.accessToken))

    /** The file as it is, with byte ranges: what Ascolta insieme sends to the guests. */
    fun staticAudio(session: JellyfinSession, itemId: String): String =
        buildUrl(session.baseUrl, "Audio/$itemId/stream", listOf("static" to "true", "api_key" to session.accessToken))

    fun userImage(session: JellyfinSession, maxWidth: Int): String =
        buildUrl(session.baseUrl, "Users/${session.userId}/Images/Primary", listOf("maxWidth" to maxWidth.toString(), "quality" to "90"))

    fun image(session: JellyfinSession, itemId: String, tag: String?, maxWidth: Int): String {
        val query = mutableListOf("maxWidth" to maxWidth.toString(), "quality" to "90")
        if (tag != null) query.add(0, "tag" to tag)
        return buildUrl(session.baseUrl, "Items/$itemId/Images/Primary", query)
    }
}
