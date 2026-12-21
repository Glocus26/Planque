package io.github.glocus26.planque.domain

import io.github.glocus26.planque.ui.FakeGameRepository
import io.github.glocus26.planque.ui.FakeSettingsRepository
import io.github.glocus26.planque.ui.joinedGame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AdBreakTest {

    private val games = FakeGameRepository(joinedGame())
    private val settings = FakeSettingsRepository()

    private fun TestScope.ads() =
        AdBreak(games, ServerClock(elapsed = { currentTime }, fallback = { currentTime }), settings)

    private fun lobby(adAt: Long?, startedAt: Long? = null) =
        joinedGame().run { copy(lobby = lobby.copy(adAt = adAt, startedAt = startedAt)) }

    @Test
    fun `shows the ad until it is over`() = runTest {
        val shown = mutableListOf<Long?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { ads().current.toList(shown) }
        assertEquals(listOf<Long?>(null), shown)
        games.state.value = lobby(adAt = 1_000)
        // Un autre changement du salon ne la relance pas.
        games.state.value = lobby(adAt = 1_000).copy(connected = true)
        advanceTimeBy(1_000 + AdBreak.DURATION)
        assertEquals(listOf(null, 1_000L), shown)
        advanceTimeBy(AdBreak.GRACE + 1)
        assertEquals(listOf(null, 1_000L, null), shown)
    }

    @Test
    fun `closes as soon as the game starts`() = runTest {
        val shown = mutableListOf<Long?>()
        games.state.value = lobby(adAt = 0)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { ads().current.toList(shown) }
        games.state.value = lobby(adAt = null, startedAt = 10)
        assertEquals(listOf(0L, null), shown)
    }

    @Test
    fun `a Planque+ member never sees it`() = runTest {
        val shown = mutableListOf<Long?>()
        settings.setProfile(Profile(plus = true))
        games.state.value = lobby(adAt = 1_000)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { ads().current.toList(shown) }
        advanceTimeBy(1_000 + AdBreak.DURATION)
        assertEquals(listOf<Long?>(null), shown)
    }

    @Test
    fun `an old ad is not shown`() = runTest {
        val shown = mutableListOf<Long?>()
        games.state.value = lobby(adAt = -60_000)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { ads().current.toList(shown) }
        assertEquals(listOf<Long?>(null), shown)
    }

    @Test
    fun `a failed ad never holds the game back`() = runTest {
        games.state.value = lobby(adAt = 1_000)
        games.answer.complete(GameError.SERVER)
        ads().play()
        assertEquals(0L, currentTime)
    }
}
