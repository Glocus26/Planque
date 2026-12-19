package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.CurrentLocation
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.map.ZoneEditorUiState.LocationProblem
import io.github.glocus26.planque.ui.map.ZoneEditorUiState.Shape
import io.github.glocus26.planque.ui.map.ZoneEditorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ZoneEditorViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val games = FakeGameRepository(joinedGame())
    private var located: CurrentLocation.Result = CurrentLocation.Result.NotFound
    private val here = GeoPoint(48.85, 2.35)
    private val corners = listOf(here, GeoPoint(48.86, 2.35), GeoPoint(48.86, 2.37))

    private fun editor() = ZoneEditorViewModel(games) { located }

    @Test
    fun `places then moves a circle and frames it once`() {
        val editor = editor()
        assertNull(editor.state.value.zone)
        editor.onMapTapped(here)
        assertEquals(Zone.Circle(here, 500), editor.state.value.zone)
        assertNotNull(editor.state.value.frame)
        editor.onFramed()

        editor.setRadius(800)
        editor.onCenterMoved(corners[1])
        editor.onMapTapped(corners[2])
        assertEquals(Zone.Circle(corners[2], 800), editor.state.value.zone)
        assertNull(editor.state.value.frame)
    }

    @Test
    fun `draws a polygon in one gesture, then starts again`() {
        val editor = editor()
        editor.onTraced(corners)
        assertTrue(editor.state.value.points.isEmpty())
        editor.setShape(Shape.POLYGON)
        editor.onMapTapped(here)
        assertNull(editor.state.value.zone)
        assertTrue(editor.state.value.tracing)
        editor.onTraced(listOf(here))
        assertEquals(Zone.Problem.INCOMPLETE, editor.state.value.problem)

        editor.onTraced(corners)
        assertEquals(Zone.Polygon(corners), editor.state.value.zone)
        assertFalse(editor.state.value.tracing)
        editor.onTraced(corners.reversed())
        assertEquals(corners, editor.state.value.points)
        editor.clearTrace()
        assertTrue(editor.state.value.tracing)
    }

    @Test
    fun `starts from the current zone`() {
        val zone = Zone.Polygon(corners)
        games.state.value = joinedGame().let { it.copy(lobby = it.lobby.copy(zone = zone)) }
        val state = editor().state.value
        assertEquals(Shape.POLYGON, state.shape)
        assertEquals(zone, state.zone)
        assertEquals(zone, state.frame?.zone)
    }

    @Test
    fun `saves once and keeps the drawing after an error`() {
        val editor = editor()
        editor.save()
        assertTrue(games.requests.isEmpty())
        editor.onMapTapped(here)
        editor.save()
        editor.save()
        assertEquals(1, games.requests.size)
        games.answer.complete(GameError.OFFLINE)
        assertEquals(GameError.OFFLINE, editor.state.value.error)
        assertFalse(editor.state.value.saved)
        assertNotNull(editor.state.value.zone)
    }

    @Test
    fun `shows the phone position or explains the failure`() {
        val editor = editor()
        editor.locate()
        assertEquals(LocationProblem.NOT_FOUND, editor.state.value.locationProblem)
        located = CurrentLocation.Result.Found(here)
        editor.locate()
        assertNull(editor.state.value.locationProblem)
        assertEquals(Zone.Circle(here, 500), editor.state.value.frame?.zone)
        assertNull(editor.state.value.zone)
    }

    @Test
    fun `closes when no longer host`() {
        val editor = editor()
        assertFalse(editor.state.value.closed)
        games.state.value = joinedGame(hostId = "u2")
        assertTrue(editor.state.value.closed)
        games.state.value = GameState.None(removed = true)
        assertTrue(editor.state.value.closed)
    }
}
