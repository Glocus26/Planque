package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.TrackStep
import io.github.glocus26.planque.ui.replay.ReplayViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReplayViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val games = FakeGameRepository(joinedGame().run { copy(lobby = lobby.copy(startedAt = 0)) })
    private val store = FakeTrackStore()

    @Test
    fun `opens on the whole path then goes back in time`() {
        val here = GeoPoint(48.85, 2.35)
        store.steps += TrackStep("u1", Role.HUNTER, 0, here)
        store.steps += TrackStep("u1", Role.HUNTER, 100_000, GeoPoint(48.86, 2.35))
        val viewModel = ReplayViewModel(games, store)
        assertEquals(2, viewModel.state.value.trails.single().points.size)
        assertEquals(1_112.0, viewModel.state.value.ownMeters.toDouble(), 5.0)
        viewModel.seek(0.5f)
        assertEquals(50L, viewModel.state.value.seconds)
        assertEquals(1, viewModel.state.value.trails.single().points.size)
        viewModel.togglePlay()
        assertTrue(viewModel.state.value.playing)
        viewModel.togglePlay()
        assertFalse(viewModel.state.value.playing)
    }

    @Test
    fun `says when nothing was recorded`() {
        val viewModel = ReplayViewModel(games, store)
        assertTrue(viewModel.state.value.empty)
        viewModel.togglePlay()
        assertFalse(viewModel.state.value.playing)
    }
}
