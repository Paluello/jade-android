package me.paluello.jade.core

import kotlinx.coroutines.test.runTest
import me.paluello.jade.core.http.HttpRequest
import me.paluello.jade.core.http.HttpResponse
import me.paluello.jade.core.http.HttpTransport
import me.paluello.jade.core.http.TransportException
import me.paluello.jade.core.http.TransportTimeout
import me.paluello.jade.core.server.DirectWay
import me.paluello.jade.core.server.IdentityProof
import me.paluello.jade.core.server.JadeServerClient
import me.paluello.jade.core.server.JadeServerError
import me.paluello.jade.core.server.directCandidates
import me.paluello.jade.core.server.findDirect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.ConnectException
import java.util.concurrent.CopyOnWriteArrayList

private const val HEALTH = """{"name":"Jade-Server","version":"1.8.4","jellyfin":"ok","slskd":"ok"}"""
private const val LAN = "http://192.168.1.171:8484"
private const val VPN = "http://100.64.0.1:8484"

/** Answers from a script and keeps what was asked. */
private class ScriptedTransport(val answer: (HttpRequest) -> Pair<Int, String>) : HttpTransport {
    val requests = CopyOnWriteArrayList<HttpRequest>()
    override suspend fun send(request: HttpRequest): HttpResponse {
        requests += request
        val (status, body) = answer(request)
        return HttpResponse(status, body.encodeToByteArray())
    }
}

private fun refused(): Nothing = throw TransportException("refused", ConnectException("refused"))

/** Reaching Jade-Server without iroh, and getting back to it when the way is gone. */
class DirectWayTests {
    /** A Jade-Server that knows [key], as jade-server 1.8.4 answers. */
    private fun identityReply(request: HttpRequest, key: String): Pair<Int, String> {
        if ("/api/v1/identity?" !in request.url) return 200 to HEALTH
        return 200 to """{"name":"Jade-Server","proof":"${IdentityProof.proof(request.url.substringAfter("nonce="), key)}"}"""
    }

    /** The same value is checked in jade-server (tests/test_bridge.py) and in the iPhone app. */
    @Test fun proofMatchesTheServer() =
        assertEquals("285b7385d072c258cacd0e416e7c49dc79e2e8afe7b37e6a23b44f13f3d941ff", IdentityProof.proof("ab".repeat(32), "t0k"))

    /** The server refuses anything but 32 to 128 lowercase hexadecimal digits. */
    @Test fun nonceIsWhatTheServerAccepts() {
        assertTrue(Regex("^[0-9a-f]{64}$").matches(IdentityProof.nonce()))
        assertTrue(IdentityProof.nonce() != IdentityProof.nonce())
    }

    @Test fun directWayIsTheAddressThatProvesItself() = runTest {
        val transport = ScriptedTransport { if (it.url.startsWith(VPN)) identityReply(it, "t0k") else refused() }
        assertEquals(DirectWay(VPN, true), JadeServerClient.findDirect(listOf(LAN, VPN), "t0k", transport))
        assertTrue("no access is sent before the proof", transport.requests.all { "Authorization" !in it.headers })
    }

    @Test fun anotherServerAtTheSameAddressIsRefused() = runTest {
        assertNull(JadeServerClient.findDirect(listOf(LAN), "t0k", ScriptedTransport { identityReply(it, "someone else's") }))
        assertNull(JadeServerClient.findDirect(listOf(LAN), "t0k", ScriptedTransport { 200 to "<html>router</html>" }))
    }

    @Test fun anOlderServerIsFoundButNotProven() = runTest {
        val transport = ScriptedTransport { if (it.url.endsWith("/health")) 200 to HEALTH else 404 to """{"detail":"Not Found"}""" }
        assertEquals(DirectWay(LAN, false), JadeServerClient.findDirect(listOf(LAN), "t0k", transport))
    }

    @Test fun nobodyAnswers() = runTest {
        assertNull(JadeServerClient.findDirect(listOf(LAN, VPN), "t0k", ScriptedTransport { refused() }))
        assertNull(JadeServerClient.findDirect(emptyList(), "t0k", ScriptedTransport { refused() }))
    }

    @Test fun candidatesSkipTheStandInAddress() {
        assertEquals(listOf(LAN, VPN, "https://100.64.0.1:8484"), JadeServerClient.directCandidates(LAN, "http://100.64.0.1:8899"))
        assertEquals(emptyList<String>(), JadeServerClient.directCandidates("http://jade-server.iroh", null))
    }

    // The bridge's local port is dead; opened again, it answers on a new one.
    private val dead = "http://127.0.0.1:50001"
    private val reopened = "http://127.0.0.1:50002"
    private fun deadBridge(failure: () -> Nothing) = ScriptedTransport { if (it.url.startsWith(dead)) failure() else 200 to HEALTH }

    @Test fun aDeadBridgeIsOpenedAgainAndTheCallRepeated() = runTest {
        val transport = deadBridge(::refused)
        val client = JadeServerClient(dead, "tok", transport, recover = { reopened })
        assertEquals("Jade-Server", client.health().name)
        assertEquals(listOf("$dead/api/v1/health", "$reopened/api/v1/health"), transport.requests.map { it.url })
        assertEquals("Bearer tok", transport.requests.last().headers["Authorization"])
    }

    @Test fun withoutAWayBackTheServerIsUnreachable() = runTest {
        val transport = deadBridge(::refused)
        try {
            JadeServerClient(dead, transport = transport, recover = { null }).health()
            fail()
        } catch (e: JadeServerError) {
            assertEquals(JadeServerError.Unreachable, e)
        }
        assertEquals(1, transport.requests.size)
    }

    /** When the answer is lost the server may have done the work already: a request is not sent twice. */
    @Test fun aWriteIsRepeatedOnlyIfItNeverLeft() = runTest {
        val cases = listOf<Pair<() -> Nothing, Int>>(
            { throw TransportException("unexpected end of stream") } to 1,
            { throw TransportTimeout() } to 1,
            ::refused to 2,
        )
        for ((failure, sent) in cases) {
            val transport = deadBridge(failure)
            runCatching { JadeServerClient(dead, "tok", transport, recover = { reopened }).requestAlbum("rg", null) }
            assertEquals(sent, transport.requests.size)
        }
    }
}
