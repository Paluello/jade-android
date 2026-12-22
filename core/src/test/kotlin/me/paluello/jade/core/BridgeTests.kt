package me.paluello.jade.core

import me.paluello.jade.core.server.JadeBridge
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeTests {
    @Test fun headerIsLengthThenJson() {
        val frame = JadeBridge.header("abc", JadeBridge.Target.JELLYFIN)
        val body = frame.copyOfRange(4, frame.size).decodeToString()
        assertEquals(body.length, ((frame[0].toInt() and 0xff) shl 24) or ((frame[1].toInt() and 0xff) shl 16) or ((frame[2].toInt() and 0xff) shl 8) or (frame[3].toInt() and 0xff))
        assertTrue(body.contains("\"token\":\"abc\"") && body.contains("\"target\":\"jellyfin\""))
    }

    @Test fun replyWaitsForTheWholeFrameAndKeepsWhatFollows() {
        val frame = JadeBridge.header("x", JadeBridge.Target.SERVER) // any frame works as a shape
        val reply = """{"ok":true,"token":"t1"}""".encodeToByteArray()
        val bytes = java.nio.ByteBuffer.allocate(4 + reply.size + 3).putInt(reply.size).put(reply).put(byteArrayOf(1, 2, 3)).array()
        assertNull(JadeBridge.reply(bytes.copyOfRange(0, 5)))
        val (parsed, rest) = JadeBridge.reply(bytes)!!
        assertTrue(parsed.ok)
        assertEquals("t1", parsed.token)
        assertArrayEquals(byteArrayOf(1, 2, 3), rest)
        assertTrue(frame.size > 4)
    }

    @Test fun pairInviteFromQrOrPaste() {
        val invite = JadeBridge.PairInvite.parse("  jade://pair?t=endpointabc&c=ABCD-EFGH-JKLM&n=Casa%20mia\n")!!
        assertEquals("endpointabc", invite.ticket)
        assertEquals("ABCD-EFGH-JKLM", invite.code)
        assertEquals("Casa mia", invite.name)
        assertEquals("Jade-Server", JadeBridge.PairInvite.parse("jade://pair?t=a&c=b")!!.name)
        assertNull(JadeBridge.PairInvite.parse("jade://jam?t=a&c=b"))
        assertNull(JadeBridge.PairInvite.parse("jade://pair?t=a"))
    }

    @Test fun localKeepsThePath() {
        assertEquals("http://127.0.0.1:5000/jellyfin", JadeBridge.local("https://casa.it/jellyfin/", 5000))
        assertEquals("http://127.0.0.1:5001", JadeBridge.local("http://192.168.1.171:8899", 5001))
    }
}
