package io.github.glocus26.planque.ui

import io.github.glocus26.planque.ui.nickname.NicknameUiState.Problem
import io.github.glocus26.planque.ui.nickname.NicknameViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class NicknameViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val settings = FakeSettingsRepository()
    private val games = FakeGameRepository()
    private lateinit var viewModel: NicknameViewModel

    // Après la règle : le ViewModel lance une coroutine dès sa création.
    @Before
    fun setUp() {
        viewModel = NicknameViewModel(settings, games)
    }

    @Test
    fun `first launch has no current nickname`() {
        assertTrue(viewModel.state.value.loaded)
        assertNull(viewModel.state.value.current)
    }

    @Test
    fun `saves a valid nickname`() {
        viewModel.save(" Lenny ")
        assertEquals(nickname("Lenny"), settings.settings.value.nickname)
        assertTrue(viewModel.state.value.saved)
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `renames the player in the current game`() {
        games.state.value = joinedGame()
        viewModel.save("Zoé")
        assertEquals(listOf("join K7Q2 Zoé"), games.requests)
        assertFalse(viewModel.state.value.saved)
        games.answer.complete(null)
        assertTrue(viewModel.state.value.saved)
    }

    @Test
    fun `shows then clears validation errors`() {
        viewModel.save("a")
        assertEquals(Problem.TOO_SHORT, viewModel.state.value.problem)
        viewModel.onEdited()
        assertNull(viewModel.state.value.problem)
        assertNull(settings.settings.value.nickname)
    }

    @Test
    fun `can retry after a failed write`() {
        settings.writesFail = true
        viewModel.save("Lenny")
        assertEquals(Problem.SAVE_FAILED, viewModel.state.value.problem)
        assertFalse(viewModel.state.value.saved)

        settings.writesFail = false
        viewModel.save("Lenny")
        assertTrue(viewModel.state.value.saved)
    }
}
