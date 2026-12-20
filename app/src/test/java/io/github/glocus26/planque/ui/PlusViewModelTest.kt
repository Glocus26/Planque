package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.ui.plus.PlusUiState.Payment
import io.github.glocus26.planque.ui.plus.PlusViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlusViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val settings = FakeSettingsRepository(nickname("Lenny"))
    private val games = FakeGameRepository()
    private val clock = ServerClock(elapsed = { 0 }, fallback = { 42 })

    private fun viewModel() = PlusViewModel(settings, games, clock)

    @Test
    fun `pays once, then shows the card after the party`() = runTest {
        val viewModel = viewModel()
        assertTrue(settings.settings.value.plusSeen)
        viewModel.pay()
        viewModel.pay()
        advanceTimeBy(PlusViewModel.PROCESSING_MILLIS - 1)
        assertEquals(Payment.PROCESSING, viewModel.state.value.payment)
        assertFalse(settings.settings.value.profile.plus)

        advanceUntilIdle()
        assertEquals(Payment.ACCEPTED, viewModel.state.value.payment)
        assertTrue(settings.settings.value.profile.plus)
        assertEquals(42L, settings.settings.value.plusSince)
        assertFalse(viewModel.state.value.member)

        viewModel.onUnlockShown()
        assertTrue(viewModel.state.value.member)
    }

    @Test
    fun `a failed payment can be tried again`() = runTest {
        val viewModel = viewModel()
        settings.writesFail = true
        viewModel.pay()
        advanceUntilIdle()
        assertEquals(Payment.FAILED, viewModel.state.value.payment)
        assertFalse(settings.settings.value.profile.plus)

        settings.writesFail = false
        viewModel.pay()
        advanceUntilIdle()
        assertEquals(Payment.ACCEPTED, viewModel.state.value.payment)
    }

    @Test
    fun `giving it back also gives back the avatar and the agent`() = runTest {
        settings.settings.value = settings.settings.value.copy(profile = Profile(Avatar.DRAGON, plus = true))
        games.state.value = gameWith(Agent.RABBIT)
        games.answer.complete(null)
        viewModel().leave()
        assertEquals(Profile(), settings.settings.value.profile)
        assertEquals(listOf("agent null"), games.requests)
    }

    @Test
    fun `giving it back keeps an agent open to all`() = runTest {
        settings.settings.value = settings.settings.value.copy(profile = Profile(plus = true))
        games.state.value = gameWith(Agent.SCOUT)
        viewModel().leave()
        assertEquals(Profile(), settings.settings.value.profile)
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `closes when the game starts`() {
        games.state.value = joinedGame()
        val viewModel = viewModel()
        assertFalse(viewModel.state.value.closed)
        games.state.value = started()
        assertTrue(viewModel.state.value.closed)
        // Ouverte pendant une partie, elle reste.
        assertFalse(viewModel().state.value.closed)
    }

    private fun gameWith(agent: Agent): GameState.Joined = joinedGame().run {
        copy(lobby = lobby.copy(players = lobby.players.map { it.copy(agent = agent) }))
    }

    private fun started() = joinedGame().run { copy(lobby = lobby.copy(startedAt = 1)) }
}
