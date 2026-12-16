package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameSession
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemKind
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
    private val itemServer = FakeItemRepository()

    private fun started(): GameState.Joined = joinedGame().run { copy(lobby = lobby.copy(startedAt = 0)) }

    private fun viewModel(): GameViewModel {
        val clock = ServerClock(elapsed = { 0 }, fallback = { now })
        val items = GameItems(itemServer, clock, SilentAlerts)
        val session = GameSession(games, { emptyFlow() }, { _, _, _, _, _ -> emptyFlow() }, clock, SilentAlerts, VoiceChat(games, FakeVoiceLink(), FakeVoiceCues()), items)
        return GameViewModel(games, session, items, clock)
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
    fun `shows why an item did not work`() = runTest {
        val viewModel = viewModel()
        itemServer.answer = itemServer.answer.copy(error = ItemError.NO_REVEAL_LEFT)
        viewModel.use(Item("i1", ItemKind.BEACON, GeoPoint(48.85, 2.35)))
        assertEquals(ItemError.NO_REVEAL_LEFT, viewModel.state.first { it.itemError != null }.itemError)

        // Le radar a besoin d'une position : l'objet n'est pas gaspillé.
        viewModel.use(Item("i2", ItemKind.RADAR, GeoPoint(48.85, 2.35)))
        assertEquals(ItemError.NO_POSITION, viewModel.state.first { it.itemError == ItemError.NO_POSITION }.itemError)
        assertEquals(listOf("use i1"), itemServer.requests)
        assertNull(viewModel.state.first { it.itemError == null }.itemError)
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
