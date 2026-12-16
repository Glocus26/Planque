package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.ItemsState.News
import io.github.glocus26.planque.domain.LocationTracker.Event.Moved
import io.github.glocus26.planque.ui.FakeItemRepository
import io.github.glocus26.planque.ui.SilentAlerts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GamePowersTest {

    private val center = GeoPoint(48.85, 2.35)
    private val timeline = Timeline(0, GameSettings(GameMode.CLASSIC, 45, 5, 5))
    private val positions = MutableStateFlow<Moved?>(Moved(center, 5f))
    private val server = FakeItemRepository()
    private lateinit var items: GameItems

    private fun owning(agent: Agent, tracking: Tracking? = null) {
        server.answer = ItemAnswer(
            TeamItems(true, emptyList(), emptyList(), power = Power(agent, 0, false), tracking = tracking),
        )
    }

    private fun TestScope.follow(role: Role = Role.FUGITIVE): Job {
        items = GameItems(server, ServerClock(elapsed = { currentTime }, fallback = { currentTime }), SilentAlerts)
        return launch { items.follow(role, timeline, positions) }.also { runCurrent() }
    }

    private val reports get() = server.requests.count { it == "report" }

    @Test
    fun `uses a power and follows its own arrow`() = runTest {
        owning(Agent.PHANTOM)
        val follow = follow(Role.HUNTER)
        assertNull(items.usePower(ultimate = false))
        assertEquals(News.PowerUsed(Agent.PHANTOM, false), items.state.value.news)
        items.on(TeamEvent.CompassHeading(server.lastProbe, 90))
        assertEquals(News.Heading(90), items.state.value.news)

        // Le Radar n'est pas une flèche.
        val arrow = server.lastProbe
        items.usePower(ultimate = true)
        items.on(TeamEvent.CompassHeading(arrow, 180))
        assertEquals(News.Heading(180), items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `aims the band at the place shown on the map`() = runTest {
        owning(Agent.SCOUT)
        val follow = follow()
        assertEquals(ItemError.POWER_UNAVAILABLE, items.usePower(ultimate = false))
        assertNull(items.usePower(ultimate = false, towards = center.moved(0.0, -300.0)))
        assertTrue("ability 270" in server.requests)
        val band = checkNotNull(items.state.value.observed)
        assertTrue(center.moved(40.0, -500.0) in band)
        assertFalse(center.moved(60.0, -500.0) in band)
        assertFalse(center.moved(0.0, 50.0) in band)
        advanceTimeBy(12_001)
        assertNull(items.state.value.observed)
        follow.cancel()
    }

    @Test
    fun `says why a power did not work`() = runTest {
        owning(Agent.WATCHER)
        val follow = follow()
        server.answer = server.answer.copy(error = ItemError.NOT_READY)
        assertEquals(ItemError.NOT_READY, items.usePower(ultimate = true))
        server.answer = server.answer.copy(error = ItemError.UNAVAILABLE)
        assertEquals(ItemError.POWER_UNAVAILABLE, items.usePower(ultimate = true))
        assertNull(items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `reports its position only while a power needs it`() = runTest {
        val tracking = Tracking(until = 60_000, everyMillis = 5_000)
        owning(Agent.RABBIT, tracking)
        server.reports += PositionAnswer(tracking, spotted = false, ran = 4)
        server.reports += PositionAnswer(tracking, spotted = true, ran = 9)
        server.reports += PositionAnswer(null, spotted = false)
        val follow = follow()
        advanceTimeBy(5_001)
        assertEquals(1, reports)
        assertEquals(4, items.state.value.ran)
        assertNull(items.state.value.news)
        advanceTimeBy(5_000)
        assertEquals(9, items.state.value.ran)
        assertEquals(News.SeenByOpponents, items.state.value.news)
        advanceTimeBy(60_000)
        assertEquals(3, reports)
        assertNull(items.state.value.ran)
        follow.cancel()
    }

    @Test
    fun `stops reporting in time even without an answer`() = runTest {
        owning(Agent.RABBIT, Tracking(until = 21_000, everyMillis = 5_000))
        val follow = follow()
        advanceTimeBy(120_000)
        assertEquals(4, reports)
        follow.cancel()
    }

    @Test
    fun `gives its past positions when asked`() {
        val passed = RecentPositions()
        assertEquals(emptyList<PastPosition>(), passed.at(0))
        passed.add(0, center)
        for (second in 100..200 step 10) passed.add(second * 1000L, center.moved(second.toDouble(), 0.0))
        // Avant 100 s, il n'avait pas bougé.
        assertEquals(
            listOf(
                PastPosition(1, center.moved(160.0, 0.0)),
                PastPosition(2, center.moved(100.0, 0.0)),
                PastPosition(3, center),
            ),
            passed.at(220_000),
        )
    }

    @Test
    fun `keeps one circle per followed player and past minute`() = runTest {
        owning(Agent.WATCHER)
        val follow = follow()
        val circle = Zone.Circle(center, 40)
        val moved = Zone.Circle(center.moved(20.0, 0.0), 40)
        items.on(TeamEvent.RadarContact(circle, "h1"))
        items.on(TeamEvent.RadarContact(moved, "h1"))
        items.on(TeamEvent.RadarContact(circle, "h2"))
        assertEquals(listOf(moved, circle), items.state.value.contacts.map { it.area })
        assertEquals(News.Spotted(2), items.state.value.news)
        for (minutes in 1..3) items.on(TeamEvent.RadarContact(circle, "h1", minutes))
        assertEquals(5, items.state.value.contacts.size)
        assertEquals(News.Spotted(2), items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `an alarm rings until the intruder has left`() = runTest {
        owning(Agent.WATCHER)
        val follow = follow()
        items.on(TeamEvent.Alarm("s1"))
        assertEquals(News.AlarmRinging, items.state.value.news)
        advanceTimeBy(15_000)
        items.on(TeamEvent.Alarm("s1"))
        advanceTimeBy(21_000)
        assertTrue("s1" in items.state.value.ringing)
        advanceTimeBy(1_001)
        assertTrue(items.state.value.ringing.isEmpty())
        follow.cancel()
    }
}
