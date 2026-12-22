package me.paluello.jade.core.jam

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * "Ascolta insieme": one phone (the host) plays its music and sends it, through iroh, to up to five
 * friends' phones, wherever they are. Everyone sees the same queue and can add, remove and move songs.
 * This file holds what both sides agree on (messages, queue rules, timing), the same as the iPhone app,
 * so an Android phone and an iPhone can share a room. The network and the audio live in the app.
 */
object Jam {
    /** The iroh protocol name. Same as on iPhone. */
    val alpn: ByteArray = "jade/jam/1".encodeToByteArray()
    const val PROTOCOL_VERSION = 1
    /** Guests in a room besides the host. */
    const val MAX_GUESTS = 5
}

/** A song as guests see it: what to show and how long it lasts. The audio comes from the host. */
@Serializable
data class JamTrack(
    val id: String,
    val name: String,
    val artist: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationSeconds: Double? = null,
    /** File type on the host ("flac", "mp3", "m4a"...). */
    val container: String? = null,
)

/** An album in the host's library, found by a guest's search. */
@Serializable
data class JamAlbum(val id: String, val name: String, val artist: String? = null, val year: Int? = null)

@Serializable
data class JamGuest(val id: String, val name: String)

/** Everything a guest needs to show the room and play in step with the host. */
@Serializable
data class JamRoomState(
    val hostName: String,
    val queue: List<JamTrack> = emptyList(),
    /** Position of the song playing in [queue]; null when nothing plays. */
    val currentIndex: Int? = null,
    val isPlaying: Boolean = false,
    /** Where the song was, in seconds, at [hostTimeMs] (the host's clock). */
    val positionSeconds: Double = 0.0,
    val hostTimeMs: Long = 0,
    /** Who added each song (by position in [queue]), when a guest did. */
    val addedBy: List<String?> = emptyList(),
    val guests: List<JamGuest> = emptyList(),
    /** Goes up at every change, so a guest can drop an older state that arrives late. */
    val revision: Int = 0,
) {
    val current: JamTrack? get() = currentIndex?.let { queue.getOrNull(it) }

    /** The songs after the one playing. */
    val upcoming: List<JamTrack>
        get() {
            val index = currentIndex ?: return emptyList()
            return if (index + 1 < queue.size) queue.subList(index + 1, queue.size) else emptyList()
        }

    /** Where the song should be now, by the host's clock. */
    fun expectedPosition(atHostTimeMs: Long): Double {
        if (!isPlaying) return positionSeconds
        val elapsed = (atHostTimeMs - hostTimeMs) / 1000.0
        val position = positionSeconds + max(0.0, elapsed)
        val duration = current?.durationSeconds
        return if (duration != null && duration > 0) min(position, duration) else position
    }
}

/**
 * What a guest asks the host to change in the queue. Positions are checked against the song id, so an
 * edit made on a queue that has changed in the meantime is dropped instead of hitting another song.
 */
sealed interface JamEdit {
    /** [next]: right after the song playing; otherwise at the end. */
    data class Add(val tracks: List<JamTrack>, val next: Boolean) : JamEdit
    /** Position in the whole queue. The song playing can't be removed. */
    data class Remove(val position: Int, val trackId: String) : JamEdit
    /**
     * [from] and [to] count from the first upcoming song. As on iPhone, [to] is the place *before* which
     * the song goes in the list as it was (so moving down by one is to = from + 2).
     */
    data class Move(val from: Int, val to: Int, val trackId: String) : JamEdit
}

sealed interface JamMessage {
    // Guest → host
    data class Ping(val guestTimeMs: Long) : JamMessage
    data class Edit(val edit: JamEdit) : JamMessage
    data class Search(val requestId: Int, val text: String) : JamMessage
    data class AlbumTracks(val requestId: Int, val albumId: String) : JamMessage
    // Host → guest
    data class Welcome(val guestId: String) : JamMessage
    data class Pong(val guestTimeMs: Long, val hostTimeMs: Long) : JamMessage
    data class State(val state: JamRoomState) : JamMessage
    data class SearchResults(val requestId: Int, val tracks: List<JamTrack>, val albums: List<JamAlbum>) : JamMessage
    data class Tracks(val requestId: Int, val tracks: List<JamTrack>) : JamMessage
    /** The host said no (room full, old app...). */
    data class Refused(val reason: String) : JamMessage
    /** The host closed the room or sent the guest away. */
    data class Closed(val reason: String) : JamMessage
}

/** Asks the host for part of a file (a song or a cover), on a stream of its own. */
@Serializable
data class JamStreamRequest(
    val kind: Kind,
    /** Song id for audio, album id for a cover. */
    val id: String,
    val offset: Long = 0,
    /** Bytes wanted; null for "to the end". */
    val length: Long? = null,
) {
    @Serializable
    enum class Kind { @SerialName("audio") AUDIO, @SerialName("cover") COVER }
}

/** The host's answer before the bytes: the whole size of the file and what kind of file it is. */
@Serializable
data class JamStreamResponse(
    val ok: Boolean,
    val totalLength: Long = 0,
    val contentType: String? = null,
    val message: String? = null,
)

/** The first frame of every stream a guest opens: the room's conversation, or a piece of a file. */
sealed interface JamOpening {
    data class Control(val name: String, val version: Int) : JamOpening
    data class Media(val request: JamStreamRequest) : JamOpening
}

/**
 * Messages as JSON, written exactly as the iPhone app's Swift `Codable` writes them, so the two apps
 * understand each other: a case with labels is `{"case":{"label":…}}`, a case with one unlabelled
 * value is `{"case":{"_0":…}}`, and empty values are left out.
 */
object JamCodec {
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    private fun case(name: String, body: JsonObject) = buildJsonObject { put(name, body) }
    private fun single(name: String, value: JsonElement) = case(name, buildJsonObject { put("_0", value) })

    fun encode(edit: JamEdit): JsonElement = when (edit) {
        is JamEdit.Add -> case("add", buildJsonObject { put("tracks", json.encodeToJsonElement(edit.tracks)); put("next", edit.next) })
        is JamEdit.Remove -> case("remove", buildJsonObject { put("position", edit.position); put("trackId", edit.trackId) })
        is JamEdit.Move -> case("move", buildJsonObject { put("from", edit.from); put("to", edit.to); put("trackId", edit.trackId) })
    }

    fun encode(message: JamMessage): JsonElement = when (message) {
        is JamMessage.Ping -> case("ping", buildJsonObject { put("guestTimeMs", message.guestTimeMs) })
        is JamMessage.Edit -> single("edit", encode(message.edit))
        is JamMessage.Search -> case("search", buildJsonObject { put("requestId", message.requestId); put("text", message.text) })
        is JamMessage.AlbumTracks -> case("albumTracks", buildJsonObject { put("requestId", message.requestId); put("albumId", message.albumId) })
        is JamMessage.Welcome -> case("welcome", buildJsonObject { put("guestId", message.guestId) })
        is JamMessage.Pong -> case("pong", buildJsonObject { put("guestTimeMs", message.guestTimeMs); put("hostTimeMs", message.hostTimeMs) })
        is JamMessage.State -> single("state", json.encodeToJsonElement(message.state))
        is JamMessage.SearchResults -> case("searchResults", buildJsonObject {
            put("requestId", message.requestId)
            put("tracks", json.encodeToJsonElement(message.tracks))
            put("albums", json.encodeToJsonElement(message.albums))
        })
        is JamMessage.Tracks -> case("tracks", buildJsonObject { put("requestId", message.requestId); put("tracks", json.encodeToJsonElement(message.tracks)) })
        is JamMessage.Refused -> case("refused", buildJsonObject { put("reason", message.reason) })
        is JamMessage.Closed -> case("closed", buildJsonObject { put("reason", message.reason) })
    }

    fun encode(opening: JamOpening): JsonElement = when (opening) {
        is JamOpening.Control -> case("control", buildJsonObject { put("name", opening.name); put("version", opening.version) })
        is JamOpening.Media -> single("media", json.encodeToJsonElement(opening.request))
    }

    private fun only(element: JsonElement): Pair<String, JsonObject>? {
        val obj = element as? JsonObject ?: return null
        val (key, value) = obj.entries.singleOrNull() ?: return null
        return key to (value as? JsonObject ?: return null)
    }

    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.long(key: String) = getValue(key).jsonPrimitive.long

    fun decodeEdit(element: JsonElement): JamEdit? = runCatching {
        val (key, body) = only(element) ?: return null
        when (key) {
            "add" -> JamEdit.Add(json.decodeFromJsonElement(body.getValue("tracks")), body.getValue("next").jsonPrimitive.boolean)
            "remove" -> JamEdit.Remove(body.int("position"), body.str("trackId"))
            "move" -> JamEdit.Move(body.int("from"), body.int("to"), body.str("trackId"))
            else -> null
        }
    }.getOrNull()

    /** Null for a message this app doesn't know (a newer app) or can't read. */
    fun decodeMessage(element: JsonElement): JamMessage? = runCatching {
        val (key, body) = only(element) ?: return null
        when (key) {
            "ping" -> JamMessage.Ping(body.long("guestTimeMs"))
            "edit" -> decodeEdit(body.getValue("_0"))?.let { JamMessage.Edit(it) }
            "search" -> JamMessage.Search(body.int("requestId"), body.str("text"))
            "albumTracks" -> JamMessage.AlbumTracks(body.int("requestId"), body.str("albumId"))
            "welcome" -> JamMessage.Welcome(body.str("guestId"))
            "pong" -> JamMessage.Pong(body.long("guestTimeMs"), body.long("hostTimeMs"))
            "state" -> JamMessage.State(json.decodeFromJsonElement(body.getValue("_0")))
            "searchResults" -> JamMessage.SearchResults(body.int("requestId"), json.decodeFromJsonElement(body.getValue("tracks")), json.decodeFromJsonElement(body.getValue("albums")))
            "tracks" -> JamMessage.Tracks(body.int("requestId"), json.decodeFromJsonElement(body.getValue("tracks")))
            "refused" -> JamMessage.Refused(body.str("reason"))
            "closed" -> JamMessage.Closed(body.str("reason"))
            else -> null
        }
    }.getOrNull()

    fun decodeOpening(element: JsonElement): JamOpening? = runCatching {
        val (key, body) = only(element) ?: return null
        when (key) {
            "control" -> JamOpening.Control(body.str("name"), body.int("version"))
            "media" -> JamOpening.Media(json.decodeFromJsonElement(body.getValue("_0")))
            else -> null
        }
    }.getOrNull()
}

/** Each message is JSON preceded by its length in 4 bytes (big-endian). */
object JamFrame {
    /** Larger than any real message. */
    const val MAX_LENGTH = 4 shl 20

    class TooLarge(val length: Int) : Exception("frame too large: $length")

    fun encode(element: JsonElement): ByteArray = bytes(JamCodec.json.encodeToString(JsonElement.serializer(), element).encodeToByteArray())

    fun bytes(body: ByteArray): ByteArray {
        if (body.size > MAX_LENGTH) throw TooLarge(body.size)
        val out = ByteArray(4 + body.size)
        out[0] = (body.size ushr 24).toByte(); out[1] = (body.size ushr 16).toByte()
        out[2] = (body.size ushr 8).toByte(); out[3] = body.size.toByte()
        body.copyInto(out, 4)
        return out
    }

    /** Length of the frame at the start of [buffer], once its 4 bytes have arrived. */
    fun length(buffer: ByteArray, size: Int = buffer.size): Int? {
        if (size < 4) return null
        return (buffer[0].toInt() and 0xFF shl 24) or (buffer[1].toInt() and 0xFF shl 16) or
            (buffer[2].toInt() and 0xFF shl 8) or (buffer[3].toInt() and 0xFF)
    }

    fun encode(message: JamMessage) = encode(JamCodec.encode(message))
    fun encode(opening: JamOpening) = encode(JamCodec.encode(opening))
    fun encode(response: JamStreamResponse) = encode(JamCodec.json.encodeToJsonElement(response))
}

/**
 * Clock offset between a guest and the host, measured with pings like NTP. The sample with the
 * shortest round trip is the most trustworthy.
 */
class JamClock(private val keep: Int = 8) {
    private data class Sample(val offsetMs: Double, val roundTripMs: Double)
    private val samples = ArrayDeque<Sample>()

    /** [sentMs] and [receivedMs] on the guest's clock; [hostMs] on the host's. */
    @Synchronized
    fun add(sentMs: Long, hostMs: Long, receivedMs: Long) {
        val roundTrip = (receivedMs - sentMs).toDouble()
        if (roundTrip < 0) return
        samples.addLast(Sample(hostMs - (sentMs + receivedMs) / 2.0, roundTrip))
        while (samples.size > keep) samples.removeFirst()
    }

    val isReady: Boolean @Synchronized get() = samples.isNotEmpty()
    /** Host time minus guest time, in milliseconds. */
    val offsetMs: Double @Synchronized get() = samples.minByOrNull { it.roundTripMs }?.offsetMs ?: 0.0
    val roundTripMs: Double? @Synchronized get() = samples.minOfOrNull { it.roundTripMs }

    fun hostTime(fromGuestMs: Long): Long = fromGuestMs + offsetMs.roundToLong()
}

/** When a guest's player should jump to catch up with the host. */
object JamSync {
    /** Small differences are not heard across two houses; jumping for them would make the music stutter. */
    const val TOLERANCE = 1.0
    fun needsSeek(actual: Double, expected: Double, tolerance: Double = TOLERANCE) = abs(actual - expected) > tolerance
}

/** The invite a host shares: a link that opens Jade on the guest's phone with the room's iroh ticket. */
object JamInvite {
    data class Parsed(val ticket: String, val hostName: String?)

    fun link(ticket: String, hostName: String): String =
        "jade://jam?t=${encode(ticket)}&n=${encode(hostName)}"

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Reads a link (jade://jam?t=…) or a bare ticket pasted as text. */
    fun parse(text: String): Parsed? {
        val trimmed = text.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull()
        if (uri != null && uri.scheme == "jade" && uri.host == "jam") {
            val items = (uri.rawQuery ?: "").split("&").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i) to URLDecoder.decode(part.substring(i + 1), "UTF-8")
            }.toMap()
            val ticket = items["t"]?.takeIf { it.isNotEmpty() } ?: return null
            return Parsed(ticket, items["n"]?.takeIf { it.isNotEmpty() })
        }
        // iroh endpoint tickets start with "endpoint" and are letters and digits only.
        if (trimmed.startsWith("endpoint") && trimmed.all { it.isLetterOrDigit() }) return Parsed(trimmed, null)
        return null
    }
}

/** File types, from the container Jellyfin names (it can name several: "mov,mp4,m4a,3gp,3g2,mj2"). */
object JamContentType {
    private fun single(container: String): String? = when (container) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a", "mp4", "aac", "alac" -> "audio/mp4"
        "wav" -> "audio/wav"
        "aiff", "aif" -> "audio/aiff"
        "ogg", "opus" -> "audio/ogg"
        else -> null
    }

    fun mime(container: String?): String =
        (container ?: "").lowercase().split(",").firstNotNullOfOrNull { single(it.trim()) } ?: "application/octet-stream"

    /** What the iPhone writes in the answer (a Uniform Type Identifier), kept the same for iPhone guests. */
    fun uti(container: String?): String = when (mime(container)) {
        "audio/mpeg" -> "public.mp3"
        "audio/flac" -> "org.xiph.flac"
        "audio/mp4" -> "com.apple.m4a-audio"
        "audio/wav" -> "com.microsoft.waveform-audio"
        "audio/aiff" -> "public.aiff-audio"
        "audio/ogg" -> "org.xiph.ogg-audio"
        else -> "public.audio"
    }
}

/** Checks a guest's edit against the host's queue as it is now. The host applies only edits that pass. */
object JamQueueRules {
    /** A whole long album is fine; a thousand songs at once is a mistake or abuse. */
    const val MAX_TRACKS_PER_ADD = 200

    /** The checked edit, or null when the queue changed under the guest: the host just sends its state again. */
    fun check(edit: JamEdit, queueIds: List<String>, currentIndex: Int?): JamEdit? = when (edit) {
        is JamEdit.Add -> if (edit.tracks.isEmpty()) null else edit.copy(tracks = edit.tracks.take(MAX_TRACKS_PER_ADD))
        is JamEdit.Remove ->
            if (edit.position in queueIds.indices && edit.position != currentIndex && queueIds[edit.position] == edit.trackId) edit else null
        is JamEdit.Move -> {
            val base = (currentIndex ?: -1) + 1
            val upcoming = if (base < queueIds.size) queueIds.subList(base, queueIds.size) else emptyList()
            if (edit.from in upcoming.indices && upcoming[edit.from] == edit.trackId && edit.to in 0..upcoming.size) edit else null
        }
    }

    /** Where a [JamEdit.Move] puts the song once it is taken out of the list (for lists that insert at a plain index). */
    fun target(move: JamEdit.Move): Int = if (move.to > move.from) move.to - 1 else move.to

    /** The same edit applied to a plain list (the guest's screen shows it at once, before the host answers). */
    fun applied(edit: JamEdit, queue: List<JamTrack>, currentIndex: Int?): Pair<List<JamTrack>, Int?> {
        val list = queue.toMutableList()
        var current = currentIndex
        when (edit) {
            is JamEdit.Add -> {
                val index = current
                if (index != null && edit.next) {
                    list.addAll(min(index + 1, list.size), edit.tracks)
                } else {
                    if (list.isEmpty()) current = 0
                    list.addAll(edit.tracks)
                }
            }
            is JamEdit.Remove -> {
                if (edit.position in list.indices && edit.position != current) {
                    list.removeAt(edit.position)
                    val index = current
                    if (index != null && edit.position < index) current = index - 1
                }
            }
            is JamEdit.Move -> {
                val base = (current ?: -1) + 1
                if (base <= list.size) {
                    val tail = list.subList(base, list.size).toMutableList()
                    if (edit.from in tail.indices) {
                        val moving = tail.removeAt(edit.from)
                        tail.add(target(edit).coerceIn(0, tail.size), moving)
                        return (list.subList(0, base) + tail) to current
                    }
                }
            }
        }
        return list to current
    }
}
