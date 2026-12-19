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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Partie de 45 min, avance de 5 min, un radar posé au centre. */
@OptIn(ExperimentalCoroutinesApi::class)
class GameItemsTest {

    private val center = GeoPoint(48.85, 2.35)
    private val radar = Item("i1", ItemKind.RADAR, center)
    private val timeline = Timeline(0, GameSettings(GameMode.CLASSIC, 45, 5, 5))
    private val positions = MutableStateFlow<Moved?>(null)
    private val server = FakeItemRepository().apply { answer = ItemAnswer(TeamItems(false, listOf(radar), emptyList())) }
    private val felt = mutableListOf<String>()
    private val alerts = object : GameAlerts by SilentAlerts {
        override fun contact() { felt += "contact" }
        override fun mustWalk() { felt += "walk" }
    }
    private lateinit var items: GameItems

    private fun TestScope.follow(role: Role = Role.FUGITIVE): Job {
        items = GameItems(server, ServerClock(elapsed = { currentTime }, fallback = { currentTime }), alerts)
        return launch { items.follow(role, timeline, positions) }.also { runCurrent() }
    }

    private fun TestScope.moveTo(metersNorth: Double, accuracy: Float = 5f) {
        positions.value = Moved(GeoPoint(center.latitude + metersNorth / 111_320, center.longitude), accuracy)
        runCurrent()
    }

    private val picks get() = server.requests.count { it.startsWith("pick") }

    @Test
    fun `picks an item when close enough and sure of it`() = runTest {
        val follow = follow()
        moveTo(50.0)
        moveTo(21.0)
        moveTo(0.0, accuracy = 60f)
        assertEquals(0, picks)

        server.answer = ItemAnswer(TeamItems(false, emptyList(), listOf(radar)), picked = ItemKind.RADAR)
        moveTo(14.0)
        assertEquals(1, picks)
        assertEquals(News.Picked(ItemKind.RADAR), items.state.value.news)
        assertEquals(listOf(radar), items.state.value.items?.owned)
        moveTo(0.0)
        assertEquals(1, picks)
        advanceTimeBy(30_001)
        assertNull(items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `tries again at the next position after a lost answer`() = runTest {
        val follow = follow()
        server.answer = ItemAnswer(items = null, error = ItemError.NETWORK)
        moveTo(5.0)
        moveTo(4.0)
        assertEquals(1, picks)
        advanceTimeBy(5_001)
        moveTo(5.0)
        assertEquals(2, picks)
        assertNull(items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `hunters pick nothing before their release`() = runTest {
        val follow = follow(Role.HUNTER)
        moveTo(0.0)
        assertEquals(0, picks)
        advanceTimeBy(5 * 60_000L)
        moveTo(1.0)
        assertEquals(1, picks)
        follow.cancel()
    }

    @Test
    fun `reloads until the server answers, then when told to`() = runTest {
        val known = server.answer
        server.answer = ItemAnswer(items = null, error = ItemError.NETWORK)
        val follow = follow()
        assertNull(items.state.value.items)
        server.answer = known
        advanceTimeBy(10_001)
        assertEquals(known.items, items.state.value.items)
        val before = server.requests.size
        items.on(TeamEvent.ItemsChanged)
        runCurrent()
        assertEquals(before + 1, server.requests.size)
        follow.cancel()
    }

    @Test
    fun `radar shows circles for a while, or says it found nobody`() = runTest {
        val follow = follow()
        moveTo(200.0)
        assertNull(items.use(radar))
        assertEquals(News.Searching(ItemKind.RADAR), items.state.value.news)
        val area = Zone.Circle(center, 60)
        items.on(TeamEvent.RadarContact(area))
        runCurrent()
        assertEquals(News.Spotted(1), items.state.value.news)
        advanceTimeBy(20_000)
        items.on(TeamEvent.RadarContact(area))
        runCurrent()
        assertEquals(2, items.state.value.contacts.size)
        advanceTimeBy(10_001)
        assertEquals(1, items.state.value.contacts.size)
        advanceTimeBy(20_000)
        assertTrue(items.state.value.contacts.isEmpty())

        items.use(radar)
        advanceTimeBy(8_001)
        assertEquals(News.NothingFound(ItemKind.RADAR), items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `the compass only answers its owner`() = runTest {
        val follow = follow()
        moveTo(200.0)
        items.use(Item("i2", ItemKind.COMPASS, center))
        items.on(TeamEvent.CompassHeading("autre", 90))
        assertEquals(News.Searching(ItemKind.COMPASS), items.state.value.news)
        items.on(TeamEvent.CompassHeading(server.lastProbe, 180))
        assertEquals(News.Heading(180), items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `a new search replaces the result of the last one`() = runTest {
        val follow = follow()
        moveTo(200.0)
        items.on(TeamEvent.RadarContact(Zone.Circle(center, 60)))
        items.use(radar)
        assertEquals(News.Searching(ItemKind.RADAR), items.state.value.news)
        follow.cancel()
    }

    private fun mission(kind: Mission.Kind) = Mission("m1", kind, Mission.Challenge.SIGNAL, center)

    private fun offer(mission: Mission) {
        server.answer = ItemAnswer(TeamItems(false, emptyList(), emptyList(), listOf(mission)))
    }

    @Test
    fun `a mission opens nearby and holds a little further`() = runTest {
        offer(mission(Mission.Kind.PUBLIC))
        val follow = follow()
        moveTo(25.0)
        assertNull(items.state.value.nearby)
        moveTo(10.0)
        assertEquals("m1", items.state.value.nearby?.id)
        moveTo(28.0)
        assertEquals("m1", items.state.value.nearby?.id)
        moveTo(35.0)
        assertNull(items.state.value.nearby)
        follow.cancel()
    }

    @Test
    fun `a hunter waiting next to a mission can start it once released`() = runTest {
        offer(mission(Mission.Kind.RELAY))
        val follow = follow(Role.HUNTER)
        moveTo(0.0)
        assertNull(items.state.value.nearby)
        advanceTimeBy(5 * 60_000L + 1)
        assertEquals("m1", items.state.value.nearby?.id)
        follow.cancel()
    }

    @Test
    fun `a quiet mission closes after the last reveal`() = runTest {
        offer(mission(Mission.Kind.QUIET))
        val follow = follow()
        moveTo(0.0)
        assertEquals("m1", items.state.value.nearby?.id)
        advanceTimeBy(46 * 60_000L)
        moveTo(1.0)
        assertNull(items.state.value.nearby)
        follow.cancel()
    }

    @Test
    fun `tells which side won a public mission`() = runTest {
        val follow = follow()
        items.on(TeamEvent.MissionWon(Role.HUNTER))
        assertEquals(News.PublicMission(ours = false), items.state.value.news)
        items.on(TeamEvent.MissionWon(Role.FUGITIVE))
        assertEquals(News.PublicMission(ours = true), items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `a contact stops the fugitive and calls the hunter, once`() = runTest {
        for ((role, alert) in listOf(Role.FUGITIVE to "walk", Role.HUNTER to "contact")) {
            felt.clear()
            val follow = follow(role)
            for (end in listOf(60_000, 90_000)) {
                val encounter = Encounter("u2", currentTime + end, null)
                server.answer = ItemAnswer(TeamItems(false, emptyList(), emptyList(), encounters = listOf(encounter)))
                items.on(TeamEvent.Touch)
                runCurrent()
            }
            assertEquals(listOf(alert), felt)
            follow.cancel()
        }
    }

    @Test
    fun `looks for a contact, and says when there is nobody`() = runTest {
        val follow = follow(Role.HUNTER)
        assertEquals(ItemError.NO_POSITION, items.contact())
        moveTo(200.0)
        assertNull(items.contact())
        assertEquals(News.SearchingContact, items.state.value.news)
        advanceTimeBy(8_001)
        assertEquals(News.NoContact, items.state.value.news)

        items.contact()
        server.answer = ItemAnswer(
            TeamItems(false, emptyList(), emptyList(), encounters = listOf(Encounter("u2", currentTime + 60_000, null))),
        )
        items.on(TeamEvent.Touch)
        runCurrent()
        assertNull(items.state.value.news)
        assertEquals("u2", items.state.value.items?.encounters?.single()?.playerId)
        server.answer = ItemAnswer(TeamItems(false, emptyList(), emptyList()))
        advanceTimeBy(60_001)
        assertTrue(items.state.value.items?.encounters.orEmpty().isEmpty())
        follow.cancel()
    }

    @Test
    fun `holds an open zone while standing in it`() = runTest {
        val zones = listOf(ExtractionZone("real", center, false))
        server.answer = ItemAnswer(TeamItems(false, emptyList(), emptyList(), zones = zones))
        val follow = follow()
        moveTo(20.0)
        assertEquals(0, server.requests.count { it.startsWith("hold") })
        advanceTimeBy(27 * 60_000L + 30_001)
        assertEquals(1, server.requests.count { it == "hold real" })
        advanceTimeBy(20_000)
        assertEquals(3, server.requests.count { it == "hold real" })
        items.on(TeamEvent.Extraction(25, contested = false, zoneId = "real"))
        runCurrent()
        assertEquals(25, items.state.value.extraction?.percent)
        moveTo(60.0)
        advanceTimeBy(25_001)
        assertNull(items.state.value.extraction)
        assertEquals(3, server.requests.count { it == "hold real" })
        follow.cancel()
    }

    @Test
    fun `answers a probe only with a known position`() = runTest {
        val follow = follow()
        items.on(TeamEvent.Probe("p1"))
        moveTo(200.0)
        items.on(TeamEvent.Probe("p2"))
        assertEquals(listOf("answer p2"), server.requests.filter { it.startsWith("answer") })
        follow.cancel()
    }

    @Test
    fun `reloads the map at each step of the game`() = runTest {
        val follow = follow()
        val before = server.requests.count { it == "load" }
        // Départ des chasseurs à 5 min : les objets apparaissent. Zones à un tiers de la chasse, 20 min.
        advanceTimeBy(5 * 60_000L + 1_001)
        assertEquals(before + 1, server.requests.count { it == "load" })
        assertNull(items.state.value.news)
        advanceTimeBy(15 * 60_000L)
        assertEquals(before + 2, server.requests.count { it == "load" })
        assertEquals(News.StageReached(Timeline.Stage.ZONES), items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `a camera watches the chosen place and only answers its owner`() = runTest {
        val follow = follow(Role.HUNTER)
        moveTo(100.0)
        val camera = Item("i2", ItemKind.CAMERA, center)
        assertNull(items.use(camera, at = center))
        assertEquals(Zone.Circle(center, 150), items.state.value.observed)
        assertEquals(News.Searching(ItemKind.CAMERA), items.state.value.news)
        items.on(TeamEvent.Watched("other"))
        assertEquals(News.Searching(ItemKind.CAMERA), items.state.value.news)
        items.on(TeamEvent.Watched(server.lastProbe))
        assertEquals(News.Watched, items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `a decoy leaves the map once found`() = runTest {
        val follow = follow(Role.HUNTER)
        val area = Zone.Circle(center, 40)
        items.on(TeamEvent.RadarContact(area, playerId = "u2"))
        items.on(TeamEvent.RadarContact(area, playerId = "u3"))
        items.on(TeamEvent.DecoyFound("u2"))
        assertEquals(listOf("u3"), items.state.value.contacts.map { it.playerId })
        assertEquals(News.DecoyFound, items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `the pact is opened on time, retried, then dropped`() = runTest {
        val pact = Pact(Pact.Gain.TRUCE, Pact.Cost.CAP, until = 150_000)
        server.answer = ItemAnswer(TeamItems(false, emptyList(), emptyList(), pactAt = 60_000))
        server.offers += ItemAnswer(items = null, error = ItemError.NETWORK)
        server.offers += ItemAnswer(items = null, pact = pact)
        val follow = follow()
        advanceTimeBy(60_000)
        assertTrue("open pact" !in server.requests)
        advanceTimeBy(11_001)
        assertEquals(pact, items.state.value.pact)

        val known = server.answer
        server.answer = ItemAnswer(items = null, error = ItemError.NETWORK)
        assertEquals(ItemError.NETWORK, items.answerPact(true))
        assertEquals(pact, items.state.value.pact)
        server.answer = known
        assertNull(items.answerPact(true))
        assertNull(items.state.value.pact)
        assertEquals(News.PactSigned, items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `the radio names those who answer its owner only`() = runTest {
        val follow = follow()
        moveTo(100.0)
        assertNull(items.contact())
        items.on(TeamEvent.Identified("autre", "u9", ally = true))
        assertEquals(News.SearchingContact, items.state.value.news)
        follow.cancel()
    }

    @Test
    fun `a flare shows everyone with their side`() = runTest {
        val follow = follow()
        moveTo(100.0)
        val flare = Item("f1", ItemKind.FLARE, center)
        assertNull(items.use(flare, at = center))
        assertEquals(News.Searching(ItemKind.FLARE), items.state.value.news)
        items.on(TeamEvent.Lit("u2", Role.HUNTER, Zone.Circle(center, 40)))
        items.on(TeamEvent.Lit("u3", Role.FUGITIVE, Zone.Circle(center, 40)))
        assertEquals(News.Lit(2), items.state.value.news)
        assertEquals(listOf(Role.HUNTER, Role.FUGITIVE), items.state.value.contacts.map { it.role })
        follow.cancel()
    }
}
