package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.VoiceLink.Event
import io.github.glocus26.planque.domain.VoiceState.Status
import io.github.glocus26.planque.ui.FakeGameRepository
import io.github.glocus26.planque.ui.FakeVoiceCues
import io.github.glocus26.planque.ui.FakeVoiceLink
import io.github.glocus26.planque.ui.joinedGame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceChatTest {

    private val games = FakeGameRepository(joinedGame())
    private val link = FakeVoiceLink()
    private val cues = FakeVoiceCues()
    private val unlocked = MutableStateFlow<Boolean?>(true)
    private val audience = MutableStateFlow(VoiceChat.Audience.TEAM)
    private val voice = VoiceChat(games, link, cues)
    private val status get() = voice.state.value.status

    private fun started(): GameState.Joined = joinedGame().run { copy(lobby = lobby.copy(startedAt = 0)) }

    private suspend fun TestScope.receive(vararg events: Event) {
        events.forEach { link.link.send(it) }
        runCurrent()
    }

    @Test
    fun `the lobby voice waits for the player to join`() = runTest {
        val follow = launch { voice.followLobby() }
        runCurrent()
        assertEquals(0, link.joins)
        voice.setJoined(true)
        runCurrent()
        assertEquals(Status.CONNECTING, status)
        receive(Event.Connection(true))
        assertEquals(Status.CONNECTED, status)
        voice.setJoined(false)
        runCurrent()
        assertEquals(Status.OFF, status)
        follow.cancel()
    }

    @Test
    fun `joining one lobby does not join the next`() = runTest {
        val follow = launch { voice.followLobby() }
        voice.setJoined(true)
        runCurrent()
        games.state.value = joinedGame().run { copy(lobby = lobby.copy(id = "g2")) }
        runCurrent()
        assertEquals(Status.OFF, status)
        assertEquals(1, link.joins)
        follow.cancel()
    }

    @Test
    fun `the team voice replaces the lobby voice`() = runTest {
        val follow = launch { voice.followLobby() }
        voice.setJoined(true)
        runCurrent()
        val team = launch { voice.followGame(audience, unlocked, flowOf(0)) }
        runCurrent()
        assertEquals(1, link.joins)

        games.state.value = started()
        runCurrent()
        assertEquals(2, link.joins)
        receive(Event.Connection(true))
        assertEquals(Status.CONNECTED, status)

        voice.setJoined(false)
        runCurrent()
        assertEquals(Status.OFF, status)
        team.cancel()
        follow.cancel()
    }

    @Test
    fun `retries less and less often, then quickly again after a success`() = runTest {
        games.state.value = started()
        val team = launch { voice.followGame(audience, unlocked, flowOf(0)) }
        runCurrent()
        link.link.close()
        runCurrent()
        assertEquals(Status.UNAVAILABLE, status)
        advanceTimeBy(3_001)
        assertEquals(2, link.joins)
        link.link.close()
        advanceTimeBy(9_000)
        assertEquals(2, link.joins)
        advanceTimeBy(1_002)
        assertEquals(3, link.joins)

        receive(Event.Connection(true))
        link.link.close()
        advanceTimeBy(3_001)
        assertEquals(4, link.joins)
        team.cancel()
    }

    @Test
    fun `plays one cue per time on air`() = runTest {
        games.state.value = started()
        val team = launch { voice.followGame(audience, unlocked, flowOf(0)) }
        runCurrent()
        receive(Event.Connection(true), Event.Speakers(setOf("u2")), Event.Speakers(setOf("u2", "u3")))
        assertEquals(listOf("start"), cues.played)
        receive(Event.Speakers(emptySet()))
        assertEquals(listOf("start", "end"), cues.played)

        // Une coupure en pleine parole ferme aussi le micro à l'écran.
        receive(Event.Microphone(true), Event.Connection(false))
        assertFalse(voice.state.value.speaking)
        assertEquals(listOf("start", "end", "start", "end"), cues.played)
        team.cancel()
    }

    @Test
    fun `a button held before connecting does not open the microphone`() = runTest {
        games.state.value = started()
        voice.talk(true)
        val team = launch { voice.followGame(audience, unlocked, flowOf(0)) }
        runCurrent()
        assertFalse(link.talking!!.value)
        voice.talk(true)
        assertTrue(link.talking!!.value)
        team.cancel()
    }

    @Test
    fun `the team voice opens once a talkie is found`() = runTest {
        games.state.value = started()
        unlocked.value = null
        val team = launch { voice.followGame(audience, unlocked, flowOf(0)) }
        runCurrent()
        assertEquals(Status.CONNECTING, status)
        unlocked.value = false
        runCurrent()
        assertEquals(Status.LOCKED, status)
        assertEquals(0, link.joins)
        unlocked.value = true
        runCurrent()
        assertEquals(1, link.joins)
        team.cancel()
    }

    @Test
    fun `everyone talks before the hunt, then each team apart`() = runTest {
        games.state.value = started()
        audience.value = VoiceChat.Audience.EVERYONE
        unlocked.value = false
        val round = MutableStateFlow(0)
        val game = launch { voice.followGame(audience, unlocked, round) }
        runCurrent()
        assertTrue(voice.everyone.value)
        assertEquals(1, link.joins)
        // Un départ ou un chargement ne coupe pas la conversation.
        round.value = 1
        runCurrent()
        assertEquals(1, link.joins)

        audience.value = VoiceChat.Audience.NOBODY
        runCurrent()
        assertFalse(voice.everyone.value)
        assertEquals(Status.CONNECTING, status)
        audience.value = VoiceChat.Audience.TEAM
        runCurrent()
        assertEquals(Status.LOCKED, status)
        assertEquals(1, link.joins)
        game.cancel()
    }
}
