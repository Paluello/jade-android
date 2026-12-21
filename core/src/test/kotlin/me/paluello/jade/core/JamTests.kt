package me.paluello.jade.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import me.paluello.jade.core.jam.JamClock
import me.paluello.jade.core.jam.JamCodec
import me.paluello.jade.core.jam.JamEdit
import me.paluello.jade.core.jam.JamFrame
import me.paluello.jade.core.jam.JamInvite
import me.paluello.jade.core.jam.JamMessage
import me.paluello.jade.core.jam.JamOpening
import me.paluello.jade.core.jam.JamQueueRules
import me.paluello.jade.core.jam.JamRoomState
import me.paluello.jade.core.jam.JamStreamRequest
import me.paluello.jade.core.jam.JamTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JamTests {
    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)
    private fun track(id: String) = JamTrack(id = id, name = "Song $id", durationSeconds = 200.0)

    // What the iPhone app (Swift Codable) sends: these must keep reading the same.
    @Test fun readsIphoneMessages() {
        val state = JamCodec.decodeMessage(parse(
            """{"state":{"_0":{"hostName":"Mattia","queue":[{"id":"a","name":"A","durationSeconds":200}],"currentIndex":0,"isPlaying":true,"positionSeconds":10,"hostTimeMs":1000,"addedBy":[null],"guests":[{"id":"g","name":"Luca"}],"revision":3}}}""",
        )) as JamMessage.State
        assertEquals("Mattia", state.state.hostName)
        assertEquals(listOf<String?>(null), state.state.addedBy)
        assertEquals(3, state.state.revision)

        val edit = JamCodec.decodeMessage(parse("""{"edit":{"_0":{"move":{"from":2,"to":0,"trackId":"x"}}}}""")) as JamMessage.Edit
        assertEquals(JamEdit.Move(2, 0, "x"), edit.edit)
        assertEquals(JamMessage.Welcome("g1"), JamCodec.decodeMessage(parse("""{"welcome":{"guestId":"g1"}}""")))
        assertEquals(JamMessage.Pong(5, 9), JamCodec.decodeMessage(parse("""{"pong":{"guestTimeMs":5,"hostTimeMs":9}}""")))

        val media = JamCodec.decodeOpening(parse("""{"media":{"_0":{"kind":"audio","id":"t","offset":0}}}""")) as JamOpening.Media
        assertEquals(JamStreamRequest(JamStreamRequest.Kind.AUDIO, "t", 0, null), media.request)
        assertEquals(JamOpening.Control("Luca", 1), JamCodec.decodeOpening(parse("""{"control":{"name":"Luca","version":1}}""")))
        assertNull(JamCodec.decodeMessage(parse("""{"somethingNew":{}}""")))
    }

    @Test fun writesLikeTheIphone() {
        assertEquals("""{"edit":{"_0":{"add":{"tracks":[{"id":"a","name":"Song a","durationSeconds":200.0}],"next":true}}}}""",
            JamCodec.encode(JamMessage.Edit(JamEdit.Add(listOf(track("a")), true))).toString())
        assertEquals("""{"media":{"_0":{"kind":"cover","id":"al","offset":0}}}""",
            JamCodec.encode(JamOpening.Media(JamStreamRequest(JamStreamRequest.Kind.COVER, "al"))).toString())
        assertEquals("""{"albumTracks":{"requestId":4,"albumId":"al"}}""", JamCodec.encode(JamMessage.AlbumTracks(4, "al")).toString())
    }

    @Test fun everyMessageRoundTrips() {
        val state = JamRoomState("H", listOf(track("a"), track("b")), 0, true, 1.5, 99, listOf(null, "Luca"), emptyList(), 7)
        val messages = listOf(
            JamMessage.Ping(1), JamMessage.Edit(JamEdit.Remove(1, "b")), JamMessage.Search(1, "x"), JamMessage.AlbumTracks(2, "al"),
            JamMessage.Welcome("g"), JamMessage.Pong(1, 2), JamMessage.State(state), JamMessage.SearchResults(3, listOf(track("a")), emptyList()),
            JamMessage.Tracks(4, emptyList()), JamMessage.Refused("no"), JamMessage.Closed("bye"),
        )
        for (message in messages) assertEquals(message, JamCodec.decodeMessage(JamCodec.encode(message)))
    }

    @Test fun framesCarryTheirLength() {
        val frame = JamFrame.encode(JamMessage.Ping(42))
        assertEquals(frame.size - 4, JamFrame.length(frame))
    }

    @Test fun clockUsesTheFastestPing() {
        val clock = JamClock()
        clock.add(sentMs = 0, hostMs = 5_100, receivedMs = 400)
        clock.add(sentMs = 1_000, hostMs = 6_020, receivedMs = 1_040)
        assertEquals(5_000.0, clock.offsetMs, 1.0)
        assertEquals(7_000L, clock.hostTime(2_000))
    }

    @Test fun expectedPositionMovesWhilePlaying() {
        val state = JamRoomState("H", listOf(track("a")), 0, true, 10.0, 1_000)
        assertEquals(13.0, state.expectedPosition(4_000), 0.001)
        assertEquals(200.0, state.expectedPosition(999_000), 0.001)
        assertEquals(10.0, state.copy(isPlaying = false).expectedPosition(4_000), 0.001)
    }

    @Test fun invitesRoundTrip() {
        val link = JamInvite.link("endpointabc123", "Mattia P")
        assertEquals(JamInvite.Parsed("endpointabc123", "Mattia P"), JamInvite.parse(link))
        assertEquals(JamInvite.Parsed("endpointabc", null), JamInvite.parse("  endpointabc \n"))
        assertNull(JamInvite.parse("jade://pair?t=x&c=y"))
    }

    @Test fun queueRulesDropStaleEdits() {
        val ids = listOf("a", "b", "c", "d")
        assertNull(JamQueueRules.check(JamEdit.Remove(0, "a"), ids, 0))
        assertNull(JamQueueRules.check(JamEdit.Remove(2, "b"), ids, 0))
        assertEquals(JamEdit.Remove(2, "c"), JamQueueRules.check(JamEdit.Remove(2, "c"), ids, 0))
        assertNull(JamQueueRules.check(JamEdit.Move(0, 1, "c"), ids, 0))
        assertTrue(JamQueueRules.check(JamEdit.Move(2, 0, "d"), ids, 0) != null)
    }

    @Test fun movesLikeTheIphoneList() {
        val queue = listOf("a", "b", "c", "d").map(::track)
        // "Suona dopo": the last one goes first among the upcoming.
        assertEquals(listOf("a", "d", "b", "c"), JamQueueRules.applied(JamEdit.Move(2, 0, "d"), queue, 0).first.map { it.id })
        // Down by one: to is the place before which it goes in the old list.
        assertEquals(listOf("a", "c", "b", "d"), JamQueueRules.applied(JamEdit.Move(0, 2, "b"), queue, 0).first.map { it.id })
        val (added, current) = JamQueueRules.applied(JamEdit.Add(listOf(track("x")), next = true), queue, 0)
        assertEquals(listOf("a", "x", "b", "c", "d"), added.map { it.id })
        assertEquals(0, current)
        val (removed, index) = JamQueueRules.applied(JamEdit.Remove(0, "a"), queue, 2)
        assertEquals(listOf("b", "c", "d"), removed.map { it.id })
        assertEquals(1, index)
    }
}
