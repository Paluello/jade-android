package me.paluello.jade.core.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import me.paluello.jade.core.i18n.tr

enum class ItemKind(val raw: String) {
    ARTIST("MusicArtist"), ALBUM("MusicAlbum"), TRACK("Audio");

    companion object {
        fun from(raw: String?): ItemKind? = entries.firstOrNull { it.raw == raw }
    }
}

@Serializable
data class NameIdPair(@SerialName("Id") val id: String, @SerialName("Name") val name: String? = null)

/** Per-user state Jellyfin attaches to an item. */
@Serializable
data class UserItemData(
    @SerialName("IsFavorite") val isFavorite: Boolean? = null,
    /** How many times this user played it, on any client. */
    @SerialName("PlayCount") val playCount: Int? = null,
)

/** The subset of Jellyfin's `BaseItemDto` that Jade stores. */
@Serializable
data class BaseItemDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
    @SerialName("SortName") val sortName: String? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("AlbumArtists") val albumArtists: List<NameIdPair>? = null,
    @SerialName("ArtistItems") val artistItems: List<NameIdPair>? = null,
    @SerialName("AlbumId") val albumId: String? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("DateCreated") val dateCreatedRaw: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String>? = null,
    @SerialName("UserData") val userData: UserItemData? = null,
    /** "Audio", "Playlist", "Video"… */
    @SerialName("Type") val type: String? = null,
    /** Number of entries (playlists). */
    @SerialName("ChildCount") val childCount: Int? = null,
    /** Whether the song has lyrics on the server (Jellyfin 10.9+). Null when the server doesn't say. */
    @SerialName("HasLyrics") val hasLyrics: Boolean? = null,
) {
    val isFavorite: Boolean get() = userData?.isFavorite ?: false

    /** One odd date must not fail a whole page of the library. */
    val dateCreated: Instant? get() = dateCreatedRaw?.let(JellyfinDate::parse)

    val durationSeconds: Double? get() = secondsFromTicks(runTimeTicks)

    companion object {
        /** Jellyfin durations are in 100-nanosecond ticks. */
        fun secondsFromTicks(ticks: Long?): Double? = ticks?.let { it.toDouble() / 10_000_000 }
    }
}

@Serializable
data class ItemsPage(
    @SerialName("Items") val items: List<BaseItemDto> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCountRaw: Int? = null,
    @SerialName("StartIndex") val startIndex: Int = 0,
) {
    val totalRecordCount: Int get() = totalRecordCountRaw ?: items.size
}

@Serializable
data class PublicServerInfo(
    @SerialName("ServerName") val serverName: String = "",
    @SerialName("Version") val version: String = "",
    @SerialName("Id") val id: String = "",
    /** The address Jellyfin thinks it has on its own network. Can be an inner Docker address: check it answers. */
    @SerialName("LocalAddress") val localAddress: String? = null,
)

/** A signed-in Jellyfin user on one server. Stored encrypted by the app. */
@Serializable
data class JellyfinSession(
    val baseUrl: String,
    val serverId: String,
    val userId: String,
    val userName: String,
    val accessToken: String,
) {
    /** Signed in through the bridge, and Jellyfin's home address is not known yet. */
    val homeIsUnknown: Boolean get() = baseUrl == AWAY_STAND_IN

    companion object {
        /**
         * Where a session set up from away (through Jade-Server's iroh bridge) says Jellyfin is, until Jade
         * finds its real address on the home network. Never answers: the route goes through the bridge.
         */
        const val AWAY_STAND_IN = "http://jellyfin.iroh"
    }
}

/** Who is calling: sent to Jellyfin in every `Authorization` header. */
data class ClientIdentity(val deviceName: String, val deviceId: String, val appVersion: String)

/** Errors surfaced by the Jellyfin client. The app maps each case to a message in the app language. */
sealed class JellyfinError(message: String) : Exception(message) {
    object InvalidAddress : JellyfinError("invalid address")
    object ServerUnreachable : JellyfinError("server unreachable")
    /** The server answered too slowly: it is there, so the app is not offline. */
    object TimedOut : JellyfinError("timed out")
    class UnsupportedVersion(val version: String) : JellyfinError("unsupported version $version")
    object InvalidCredentials : JellyfinError("invalid credentials")
    class Http(val code: Int) : JellyfinError("http $code")
    object Decoding : JellyfinError("decoding")
    /** A Jellyfin answered, but it is not the server the person signed in to. */
    object OtherServer : JellyfinError("other server")

    /** Message shown to the person, in the app language. */
    val localized: String
        get() = when (this) {
            InvalidAddress -> tr("L'indirizzo del server non è valido.")
            ServerUnreachable -> tr("Non riesco a raggiungere il server. Controlla l'indirizzo e la connessione.")
            TimedOut -> tr("Il server ci sta mettendo troppo a rispondere. Riprova tra poco.")
            is UnsupportedVersion -> tr("Il server usa Jellyfin %s. Jade richiede Jellyfin 10.10 o successivo.", version)
            InvalidCredentials -> tr("Nome utente o password non corretti.")
            is Http -> tr("Il server ha risposto con un errore (%s).", code)
            Decoding -> tr("Il server ha risposto in un formato inatteso.")
            OtherServer -> tr("A quell'indirizzo c'è un altro server Jellyfin, non il tuo.")
        }
}

internal val jellyfinJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}
