package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Release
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
        val viewModel = HomeViewModel(games, settings, FakeDeviceAccess(), noUpdates())
        assertEquals(Player.Unnamed, viewModel.state.value.player)

        settings.settings.value = settings.settings.value.copy(nickname = nickname("Lenny"))
        assertEquals(Player.Named(nickname("Lenny")), viewModel.state.value.player)
    }

    @Test
    fun `does not create a game without a nickname`() {
        HomeViewModel(games, FakeSettingsRepository(), FakeDeviceAccess(), noUpdates()).createGame()
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `sends a single request then shows the error`() {
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), noUpdates())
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
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), noUpdates())
        viewModel.createGame()
        assertTrue(viewModel.state.value.openLobby)
        games.state.value = joinedGame()
        assertTrue(viewModel.state.value.toPrepare)
        games.state.value = joinedGame(hostId = "u2")
        assertFalse(viewModel.state.value.toPrepare)
        viewModel.onLobbyOpened()
        assertFalse(viewModel.state.value.openLobby)
    }

    @Test
    fun `looks for a game to resume at startup only`() {
        games.state.value = GameState.Unknown
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), noUpdates())
        assertEquals(listOf("resume"), games.requests)
        games.state.value = joinedGame()
        assertEquals(gameCode("K7Q2"), viewModel.state.value.currentGame)

        HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), noUpdates())
        assertEquals(1, games.requests.size)
    }

    @Test
    fun `explains a removal until acknowledged`() {
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), noUpdates())
        games.state.value = GameState.None(removed = true)
        assertEquals(GameError.NOT_IN_GAME, viewModel.state.value.error)
        viewModel.clearError()
        assertNull(viewModel.state.value.error)
        assertEquals(GameState.None(), games.state.value)
    }

    @Test
    fun `offers plus once, and never to a player in a game`() {
        val settings = FakeSettingsRepository(nickname("Lenny"))
        games.state.value = GameState.Unknown
        val viewModel = HomeViewModel(games, settings, FakeDeviceAccess(), noUpdates())
        assertFalse(viewModel.state.value.offerPlus)
        games.state.value = joinedGame()
        games.answer.complete(null)
        assertFalse(viewModel.state.value.offerPlus)

        games.state.value = GameState.None()
        assertTrue(viewModel.state.value.offerPlus)
        viewModel.onPlusOffered()
        games.state.value = joinedGame()
        games.state.value = GameState.None()
        assertFalse(viewModel.state.value.offerPlus)

        settings.settings.value = settings.settings.value.copy(plusSeen = true)
        assertFalse(HomeViewModel(games, settings, FakeDeviceAccess(), noUpdates()).state.value.offerPlus)
    }

    @Test
    fun `does not create a game without location`() {
        val access = FakeDeviceAccess(Access(preciseLocation = true, locationOn = false, installs = true, unrestrictedBattery = true))
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), access, noUpdates())
        assertFalse(viewModel.state.value.canJoin)
        viewModel.createGame()
        assertTrue(games.requests.isEmpty())

        access.state.value = access.state.value.copy(locationOn = true)
        assertTrue(viewModel.state.value.canJoin)
        viewModel.createGame()
        assertEquals(listOf("create Lenny"), games.requests)
    }

    @Test
    fun `an old version cannot create a game, but can go back to its own`() {
        val release = Release("1.0", "https://github.com/Glocus26/Planque/x.apk", 10, "0".repeat(64))
        val viewModel = HomeViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), updates(release))
        assertEquals("1.0", viewModel.state.value.update)
        viewModel.createGame()
        assertTrue(viewModel.state.value.askUpdate)
        assertFalse(viewModel.state.value.creating)
        assertFalse(games.requests.any { it.startsWith("create") })

        games.state.value = joinedGame()
        assertEquals(gameCode("K7Q2"), viewModel.state.value.currentGame)
    }
}
