package me.paluello.jade.core.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer

/**
 * What Jade keeps to reach Jade-Server and Jellyfin from outside home, through iroh (server 1.5 and later).
 * Read at home from `GET /api/v1/bridge` (or received when pairing with a code) and saved on the phone;
 * the app dials [ticket] and passes [token] in the first frame of each stream.
 */
@Serializable
data class BridgeInfo(
    val status: String = "",
    val ticket: String? = null,
    val token: String,
    val alpn: String = "jade/bridge/1",
    val endpointId: String? = null,
) {
    /** Usable from outside: the server was online when it gave its ticket. */
    val isUsable: Boolean get() = !ticket.isNullOrEmpty()
}

/** The few rules of the bridge protocol, kept apart from iroh so they can be tested on the JVM. */
object JadeBridge {
    val alpn: ByteArray = "jade/bridge/1".encodeToByteArray()

    /** What the stream leads to on the server's side. */
    enum class Target(val raw: String) { JELLYFIN("jellyfin"), SERVER("server") }

    /** The server's first answer. [token] comes only when a phone is paired with a one-time code. */
    @Serializable
    data class Reply(val ok: Boolean, val message: String? = null, val token: String? = null)

    /** A pairing link from the server's /pair page: `jade://pair?t=<ticket>&c=<code>&n=<name>`. */
    data class PairInvite(val ticket: String, val code: String, val name: String) {
        companion object {
            /** Reads the link from a QR or from pasted text (spaces and new lines around it are fine). */
            fun parse(text: String): PairInvite? {
                val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
                if (uri.scheme != "jade" || uri.host != "pair") return null
                val items = (uri.rawQuery ?: "").split("&").mapNotNull { part ->
                    val i = part.indexOf('=')
                    if (i <= 0) null else part.substring(0, i) to URLDecoder.decode(part.substring(i + 1), "UTF-8")
                }.toMap()
                fun value(name: String) = items[name]?.takeIf { it.isNotEmpty() }
                val ticket = value("t") ?: return null
                val code = value("c") ?: return null
                return PairInvite(ticket, code, value("n") ?: "Jade-Server")
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** The first frame of a pairing stream: the one-time code in place of the token. */
    fun pairHeader(code: String): ByteArray = frame(buildJsonObject { put("token", code); put("target", "pair") }.toString())

    /** The first frame of a stream: 4 bytes of length (big endian), then JSON. */
    fun header(token: String, target: Target): ByteArray =
        frame(buildJsonObject { put("token", token); put("target", target.raw) }.toString())

    internal fun frame(body: String): ByteArray {
        val bytes = body.encodeToByteArray()
        return ByteBuffer.allocate(4 + bytes.size).putInt(bytes.size).put(bytes).array()
    }

    /** The server's answer and any bytes that came after it in [buffer]; null while it is incomplete. */
    fun reply(buffer: ByteArray): Pair<Reply, ByteArray>? {
        if (buffer.size < 4) return null
        val length = ByteBuffer.wrap(buffer, 0, 4).int
        if (length < 0 || length > 64 * 1024) throw JadeServerError.Decoding
        if (buffer.size < 4 + length) return null
        val reply = json.decodeFromString(Reply.serializer(), buffer.copyOfRange(4, 4 + length).decodeToString())
        return reply to buffer.copyOfRange(4 + length, buffer.size)
    }

    /** The same address as [url] (path included, e.g. a Jellyfin behind /jellyfin), on this phone's tunnel. */
    fun local(url: String, port: Int): String {
        val uri = runCatching { URI(url) }.getOrNull()
        val path = uri?.rawPath?.trimEnd('/') ?: ""
        return "http://127.0.0.1:$port$path"
    }
}
