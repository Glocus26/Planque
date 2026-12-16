package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.GameAlerts
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameSession
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.Timeline.Phase
import io.github.glocus26.planque.domain.VoiceChat
import io.github.glocus26.planque.ui.game.GameViewModel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GameViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private var now = 0L
    private val games = FakeGameRepository(started())

    private fun started(): GameState.Joined = joinedGame().run { copy(lobby = lobby.copy(startedAt = 0)) }

    private fun viewModel(): GameViewModel {
        val clock = ServerClock(elapsed = { 0 }, fallback = { now })
        val alerts = object : GameAlerts {
            override fun huntersReleased() = Unit
            override fun revealed() = Unit
            override fun leftZone() = Unit
            override fun gameOver() = Unit
        }
        val session = GameSession(games, { emptyFlow() }, { _, _, _, _ -> emptyFlow() }, clock, alerts, VoiceChat(games, FakeVoiceLink(), FakeVoiceCues()))
        return GameViewModel(games, session, clock)
    }

    @Test
    fun `counts down to the next moments`() = runTest {
        now = 61_500
        var state = viewModel().state.first { it.game != null }
        assertTrue(state.phase is Phase.HeadStart)
        assertEquals(239L, state.remainingSeconds)
        assertNull(state.nextRevealSeconds)

        now = 6 * 60_000
        state = viewModel().state.first { it.game != null }
        assertEquals(44 * 60L, state.remainingSeconds)
        assertEquals(4 * 60L, state.nextRevealSeconds)

        now = 50 * 60_000
        assertEquals(Phase.Over, viewModel().state.first { it.game != null }.phase)
    }

    @Test
    fun `goes back to the lobby or home`() = runTest {
        games.state.value = joinedGame()
        assertTrue(viewModel().state.first { it.game != null }.backToLobby)
        games.state.value = GameState.None()
        assertTrue(viewModel().state.first { it.closed }.closed)
    }

    @Test
    fun `shows why stopping failed`() = runTest {
        val viewModel = viewModel()
        games.answer.complete(GameError.OFFLINE)
        viewModel.stop()
        assertEquals(listOf("stop"), games.requests)
        assertEquals(GameError.OFFLINE, viewModel.state.first { it.error != null }.error)
    }
}
