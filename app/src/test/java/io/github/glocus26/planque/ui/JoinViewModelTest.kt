package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.Release
import io.github.glocus26.planque.ui.join.JoinUiState
import io.github.glocus26.planque.ui.join.JoinUiState.Problem
import io.github.glocus26.planque.ui.join.JoinViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class JoinViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val games = FakeGameRepository()
    private lateinit var viewModel: JoinViewModel

    @Before
    fun setUp() {
        viewModel = JoinViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), noUpdates())
    }

    @Test
    fun `reports a bad code without calling the server`() {
        viewModel.join("K7")
        assertEquals(Problem.IncompleteCode, viewModel.state.value.problem)
        viewModel.join("K7Q0")
        assertEquals(Problem.InvalidCharacter, viewModel.state.value.problem)
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `editing the code clears the error`() {
        viewModel.join("")
        viewModel.onCodeEdited()
        assertEquals(JoinUiState(), viewModel.state.value)
    }

    @Test
    fun `sends the normalized code once and shows the refusal`() {
        viewModel.join("k7q2")
        viewModel.join("k7q2")
        assertEquals(listOf("join K7Q2 Lenny"), games.requests)
        assertTrue(viewModel.state.value.joining)

        games.answer.complete(GameError.GAME_NOT_FOUND)
        assertEquals(JoinUiState(problem = Problem.Refused(GameError.GAME_NOT_FOUND)), viewModel.state.value)
    }

    @Test
    fun `opens the lobby once accepted`() {
        games.answer.complete(null)
        viewModel.join("K7Q2")
        assertEquals(JoinUiState(joined = true), viewModel.state.value)
    }

    @Test
    fun `requires a nickname`() {
        val unnamed = JoinViewModel(games, FakeSettingsRepository(), FakeDeviceAccess(), noUpdates())
        unnamed.join("K7Q2")
        assertEquals(JoinUiState(problem = Problem.NoNickname), unnamed.state.value)
    }

    @Test
    fun `requires location to join`() {
        val access = FakeDeviceAccess(Access(preciseLocation = false, locationOn = true, installs = true, unrestrictedBattery = true))
        val viewModel = JoinViewModel(games, FakeSettingsRepository(nickname("Lenny")), access, noUpdates())
        viewModel.join("K7Q2")
        assertEquals(Problem.NoAccess, viewModel.state.value.problem)
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `requires the latest version to join`() {
        val release = Release("1.0", "https://github.com/Glocus26/Planque/x.apk", 10, "0".repeat(64))
        val viewModel = JoinViewModel(games, FakeSettingsRepository(nickname("Lenny")), FakeDeviceAccess(), updates(release))
        viewModel.join("K7Q2")
        assertEquals(Problem.Outdated("1.0"), viewModel.state.value.problem)
        assertTrue(games.requests.isEmpty())
    }
}
