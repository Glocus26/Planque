package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.ui.home.HomeUiState.Player
import io.github.glocus26.planque.ui.home.HomeViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val games = FakeGameRepository()

    @Test
    fun `follows the stored nickname`() {
        val settings = FakeSettingsRepository()
        val viewModel = HomeViewModel(games, settings)
        assertEquals(Player.Unnamed, viewModel.state.value.player)

        settings.settings.value = settings.settings.value.copy(nickname = nickname("Lenny"))
        assertEquals(Player.Named(nickname("Lenny")), viewModel.state.value.player)
    }

    @Test
    fun `does not create a game without a nickname`() {
        HomeViewModel(games, FakeSettingsRepository()).createGame()
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `sends a single request then shows the error`() {
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")))
        viewModel.createGame()
        viewModel.createGame()
        assertEquals(listOf("create Lenny"), games.requests)
        assertTrue(viewModel.state.value.creating)

        games.answer.complete(GameError.OFFLINE)
        assertFalse(viewModel.state.value.creating)
        assertFalse(viewModel.state.value.openLobby)
        assertEquals(GameError.OFFLINE, viewModel.state.value.error)

        viewModel.clearError()
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun `opens the lobby once after creating`() {
        games.answer.complete(null)
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")))
        viewModel.createGame()
        assertTrue(viewModel.state.value.openLobby)
        viewModel.onLobbyOpened()
        assertFalse(viewModel.state.value.openLobby)
    }

    @Test
    fun `looks for a game to resume at startup only`() {
        games.state.value = GameState.Unknown
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")))
        assertEquals(listOf("resume"), games.requests)
        games.state.value = joinedGame()
        assertEquals(gameCode("K7Q2"), viewModel.state.value.currentGame)

        HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")))
        assertEquals(1, games.requests.size)
    }

    @Test
    fun `explains a removal until acknowledged`() {
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")))
        games.state.value = GameState.None(removed = true)
        assertEquals(GameError.NOT_IN_GAME, viewModel.state.value.error)
        viewModel.clearError()
        assertNull(viewModel.state.value.error)
        assertEquals(GameState.None(), games.state.value)
    }
}
