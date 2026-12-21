package me.paluello.jade.jam

import computer.iroh.BiStream
import computer.iroh.Endpoint
import computer.iroh.EndpointBuilder
import computer.iroh.RecvStream
import computer.iroh.RelayMode
import computer.iroh.SendStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.paluello.jade.core.jam.Jam
import me.paluello.jade.core.jam.JamCodec
import me.paluello.jade.core.jam.JamFrame
import me.paluello.jade.core.jam.JamMessage
import me.paluello.jade.core.jam.JamOpening
import me.paluello.jade.core.jam.JamStreamResponse

/** One iroh stream that carries framed JSON messages (see JamFrame), and after them, for a file, plain bytes. */
class JamChannel(private val sendStream: SendStream, private val recvStream: RecvStream) {
    constructor(stream: BiStream) : this(stream.send(), stream.recv())

    private val writeLock = Mutex()
    private var buffer = ByteArray(0)

    suspend fun writeRaw(bytes: ByteArray) = writeLock.withLock { sendStream.writeAll(bytes) }
    suspend fun write(message: JamMessage) = writeRaw(JamFrame.encode(message))
    suspend fun write(opening: JamOpening) = writeRaw(JamFrame.encode(opening))
    suspend fun write(response: JamStreamResponse) = writeRaw(JamFrame.encode(response))

    /** The next frame as JSON, or null when the other side closed the stream. */
    suspend fun nextElement(): JsonElement? {
        while (true) {
            val length = JamFrame.length(buffer)
            if (length != null) {
                if (length > JamFrame.MAX_LENGTH) throw JamFrame.TooLarge(length)
                if (buffer.size >= 4 + length) {
                    val body = buffer.copyOfRange(4, 4 + length)
                    buffer = buffer.copyOfRange(4 + length, buffer.size)
                    return Json.parseToJsonElement(body.decodeToString())
                }
            }
            val data = recvStream.read(CHUNK)
            if (data.isEmpty()) return null
            buffer += data
        }
    }

    /** The next message this app understands (newer kinds are skipped), or null at the end of the stream. */
    suspend fun nextMessage(): JamMessage? {
        while (true) {
            val element = nextElement() ?: return null
            JamCodec.decodeMessage(element)?.let { return it }
        }
    }

    suspend fun nextOpening(): JamOpening? = nextElement()?.let { JamCodec.decodeOpening(it) }

    suspend fun nextResponse(): JamStreamResponse? =
        nextElement()?.let { runCatching { JamCodec.json.decodeFromJsonElement(JamStreamResponse.serializer(), it) }.getOrNull() }

    /** Plain bytes after the messages (a file), or null at the end of the stream. */
    suspend fun nextRaw(): ByteArray? {
        if (buffer.isNotEmpty()) {
            val out = buffer
            buffer = ByteArray(0)
            return out
        }
        val data = recvStream.read(CHUNK)
        return if (data.isEmpty()) null else data
    }

    suspend fun finish() { runCatching { sendStream.finish() } }

    /** Tells the other side to stop sending (the player no longer needs the rest of a file). */
    suspend fun stopReading() { runCatching { recvStream.stop(0UL) } }

    private companion object {
        val CHUNK: UInt = 64u * 1024u
    }
}

/** What host and guests share about iroh: how to open an endpoint. */
object JamNetwork {
    /** A new endpoint, with a new identity each time: an invite stops working once its room is closed. */
    suspend fun bind(accepting: Boolean, relay: String?): Endpoint {
        val builder = EndpointBuilder()
        builder.applyN0()
        if (!relay.isNullOrBlank()) builder.relayMode(RelayMode.customFromUrls(listOf(relay)))
        if (accepting) builder.alpns(listOf(Jam.alpn))
        return builder.bind()
    }

    /** Waits until the endpoint has its home relay, so the invite says how to reach it from anywhere. */
    suspend fun waitOnline(endpoint: Endpoint, millis: Long = 8_000) {
        withTimeoutOrNull(millis) { endpoint.online() }
    }

    fun nowMs(): Long = System.currentTimeMillis()
}
