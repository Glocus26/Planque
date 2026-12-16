package io.github.glocus26.planque.domain

import io.github.glocus26.planque.data.FileTrackStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TracksTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val here = GeoPoint(48.85, 2.35)
    private fun step(id: String, at: Long, north: Double) = TrackStep(id, Role.FUGITIVE, at, here.moved(north, 0.0))

    @Test
    fun `keeps only useful steps of the latest game`() = runTest {
        val store = FileTrackStore(folder.root, Dispatchers.Unconfined)
        val recorder = TrackRecorder(store, ServerClock(elapsed = { 0 }, fallback = { 5 }))
        fun own(north: Double) = SessionState(own = LocationTracker.Event.Moved(here.moved(north, 0.0), 5f))
        val mate = SessionState.Teammate(here, 0)
        recorder.record("a", "u1", Role.FUGITIVE, flowOf(own(0.0), own(3.0), own(20.0).copy(teammates = mapOf("u2" to mate))))
        assertEquals(listOf("u1", "u2", "u1").sorted(), store.load("a").map { it.playerId }.sorted())

        store.add("b", listOf(step("u1", 1, 0.0)))
        assertTrue(store.load("a").isEmpty())
        assertEquals(listOf(step("u1", 1, 0.0)), store.load("b"))
    }

    @Test
    fun `ignores a line cut short`() = runTest {
        val store = FileTrackStore(folder.root, Dispatchers.Unconfined)
        store.add("a", listOf(step("u1", 1, 0.0)))
        folder.root.resolve("a.csv").appendText("u1;FUGITIVE;12")
        assertEquals(1, store.load("a").size)
    }

    @Test
    fun `shows what was travelled at any time`() {
        val replay = Replay(listOf(step("u1", 100, 0.0), step("u1", 200, 100.0), step("u1", 300, 250.0), step("u2", 250, 0.0)))
        assertEquals(100L to 300L, replay.start to replay.end)
        assertEquals(listOf("u1" to 2), replay.trails(200).map { it.playerId to it.points.size })
        assertEquals(2, replay.trails(300).size)
        assertEquals(250.0, replay.meters("u1").toDouble(), 2.0)
        assertTrue(Replay(emptyList()).isEmpty)
    }
}
