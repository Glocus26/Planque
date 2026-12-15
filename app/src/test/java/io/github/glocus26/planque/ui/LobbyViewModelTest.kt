package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.ui.lobby.LobbyViewModel
import io.github.glocus26.planque.ui.lobby.playerRows
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LobbyViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val games = FakeGameRepository(joinedGame())

    @Test
    fun `runs one action at a time and shows its error`() {
        val viewModel = LobbyViewModel(games)
        viewModel.toggleReady()
        viewModel.setRole("u2", Role.HUNTER)
        assertEquals(listOf("ready true"), games.requests)
        assertTrue(viewModel.state.value.busy)

        games.answer.complete(GameError.OFFLINE)
        assertFalse(viewModel.state.value.busy)
        assertEquals(GameError.OFFLINE, viewModel.state.value.error)
    }

    @Test
    fun `clears the error once reconnected`() {
        val viewModel = LobbyViewModel(games)
        games.answer.complete(GameError.OFFLINE)
        viewModel.toggleReady()
        games.state.value = joinedGame().copy(connected = true)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun `reports saved settings only on success`() {
        val viewModel = LobbyViewModel(games)
        val settings = joinedGame().lobby.settings.copy(durationMinutes = 60)
        games.answer.complete(GameError.SERVER)
        viewModel.saveSettings(settings)
        assertFalse(viewModel.state.value.settingsSaved)

        games.answer = CompletableDeferred(null as GameError?)
        viewModel.saveSettings(settings)
        assertTrue(viewModel.state.value.settingsSaved)
    }

    @Test
    fun `closes when the game is over`() {
        val viewModel = LobbyViewModel(games)
        assertFalse(viewModel.state.value.closed)
        games.state.value = GameState.None(removed = true)
        assertTrue(viewModel.state.value.closed)
    }

    @Test
    fun `closes if the game cannot be resumed`() {
        games.state.value = GameState.Unknown
        val viewModel = LobbyViewModel(games)
        assertEquals(listOf("resume"), games.requests)
        assertFalse(viewModel.state.value.closed)
        games.answer.complete(GameError.OFFLINE)
        assertTrue(viewModel.state.value.closed)
    }

    @Test
    fun `marks absent players only when presence is known`() {
        val game = joinedGame(hostId = "u2")
        assertTrue(game.playerRows().none { it.offline || it.manageable })

        val connected = game.copy(connected = true, onlineIds = setOf("u1"))
        assertEquals(listOf(false, true), connected.playerRows().map { it.offline })
        assertEquals(listOf(false, true), connected.playerRows().map { it.isHost })
    }
}
