package me.paluello.jade.core.server

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import me.paluello.jade.core.http.HttpTransport
import java.net.URI
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Whether an address leads to the Jade-Server this phone is paired with. Asked before sending any access
 * there: on someone else's Wi-Fi another device may have the same address as the server at home.
 */
enum class ServerIdentity {
    /** It knows the secret of the pairing. */
    PROVEN,
    /** A Jade-Server older than 1.8.4, which can't prove it. */
    UNPROVEN,
    /** Something else, or another Jade-Server. */
    OTHER,
    UNREACHABLE,
}

/** Where Jade-Server answers without iroh. [proven] is false for servers before 1.8.4. */
data class DirectWay(val url: String, val proven: Boolean)

@Serializable
internal data class IdentityReply(val proof: String = "")

/** The two sides of `GET /api/v1/identity`: a random number, and what only the paired server can make of it. */
object IdentityProof {
    private val random = SecureRandom()

    fun nonce(): String = hex(ByteArray(32).also { random.nextBytes(it) })

    /** What the server must answer to [nonce]: both sides know [key] (the bridge token), nobody else does. */
    fun proof(nonce: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.encodeToByteArray(), "HmacSHA256"))
        return hex(mac.doFinal("jade-identity:$nonce".encodeToByteArray()))
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 0xFF) }
}

/**
 * Where Jade-Server may answer directly: the address saved at home, then the machine Jellyfin is on
 * (which with a VPN also has an address that works away from home).
 */
fun JadeServerClient.Companion.directCandidates(saved: String, jellyfin: String?): List<String> {
    // "….iroh" stands for an address nobody knows (paired with the QR).
    val host = runCatching { URI(saved).host }.getOrNull()
    val known = if (host == null || host.endsWith(".iroh")) emptyList() else listOf(saved.trimEnd('/'))
    return (known + (jellyfin?.let { guesses(it) } ?: emptyList())).distinct()
}

/**
 * Asks all the addresses at once. The first that proves to be the paired server wins; otherwise, once all
 * have answered, an older Jade-Server that can't prove it.
 */
suspend fun JadeServerClient.Companion.findDirect(
    among: List<String>, key: String, transport: HttpTransport, timeoutSeconds: Long = 3,
): DirectWay? = coroutineScope {
    val answers = Channel<Pair<Int, ServerIdentity>>(Channel.UNLIMITED)
    val asking = among.mapIndexed { index, url ->
        launch { answers.send(index to JadeServerClient(url, transport = transport, timeoutSeconds = timeoutSeconds).identity(key)) }
    }
    var older: Int? = null
    repeat(among.size) {
        val (index, identity) = answers.receive()
        if (identity == ServerIdentity.PROVEN) {
            asking.forEach { it.cancel() }
            return@coroutineScope DirectWay(among[index], true)
        }
        if (identity == ServerIdentity.UNPROVEN) older = minOf(older ?: index, index)
    }
    older?.let { DirectWay(among[it], false) }
}
