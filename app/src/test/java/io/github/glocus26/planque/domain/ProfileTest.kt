package io.github.glocus26.planque.domain

import io.github.glocus26.planque.ui.FakeGameRepository
import io.github.glocus26.planque.ui.FakeSettingsRepository
import io.github.glocus26.planque.ui.MainDispatcherRule
import io.github.glocus26.planque.ui.joinedGame
import io.github.glocus26.planque.ui.profile.ProfileViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val settings = FakeSettingsRepository()
    private val games = FakeGameRepository(joinedGame())

    @Test
    fun `sends the avatar once per change`() = runTest(UnconfinedTestDispatcher()) {
        games.answer.complete(null)
        val sync = launch { ProfileSync(settings, games).run() }
        assertTrue(games.requests.isEmpty())
        settings.setProfile(Profile(Avatar.FOX))
        games.state.value = joinedGame().copy(connected = true)
        assertEquals(listOf("profile FOX false"), games.requests)
        sync.cancel()
    }

    @Test
    fun `plus avatars need plus, and leave with it`() {
        val viewModel = ProfileViewModel(settings)
        viewModel.choose(Avatar.DRAGON)
        assertEquals(Profile(), settings.settings.value.profile)
        viewModel.setPlus(true)
        viewModel.choose(Avatar.DRAGON)
        assertEquals(Profile(Avatar.DRAGON, plus = true), settings.settings.value.profile)
        viewModel.setPlus(false)
        assertEquals(Profile(), settings.settings.value.profile)
        viewModel.choose(Avatar.FOX)
        viewModel.choose(Avatar.FOX)
        assertEquals(Profile(), settings.settings.value.profile)
    }
}
