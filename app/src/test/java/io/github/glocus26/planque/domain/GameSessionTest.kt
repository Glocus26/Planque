package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.LocationTracker.Event
import io.github.glocus26.planque.ui.FakeGameRepository
import io.github.glocus26.planque.ui.FakeItemRepository
import io.github.glocus26.planque.ui.FakeVoiceCues
import io.github.glocus26.planque.ui.FakeVoiceLink
import io.github.glocus26.planque.ui.SilentAlerts
import io.github.glocus26.planque.ui.joinedGame
import io.github.glocus26.planque.ui.noRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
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

/** Partie de 45 min, avance de 5 min, révélation toutes les 5 min. */
@OptIn(ExperimentalCoroutinesApi::class)
class GameSessionTest {

    private val minute = 60_000L
    private val center = GeoPoint(48.85, 2.35)
    private val games = FakeGameRepository(running(Role.FUGITIVE)).apply { answer = CompletableDeferred(null as GameError?) }
    private val positions = MutableSharedFlow<Event>(replay = 1)
    private val incoming = MutableSharedFlow<TeamPosition>()
    private val sent = mutableListOf<GeoPoint>()
    private val rounds = mutableListOf<Int>()
    private val intervals = mutableListOf<Long>()
    private val server = FakeItemRepository()
    private val alerts = mutableListOf<String>()

    private fun running(role: Role): GameState.Joined {
        val joined = joinedGame()
        return joined.copy(
            lobby = joined.lobby.copy(
                startedAt = 0,
                zone = Zone.Circle(center, 500),
                players = joined.lobby.players.map { it.copy(role = role) },
            ),
        )
    }

    private val voice = FakeVoiceLink()

    private fun TestScope.session() = GameSession(
        games = games,
        locations = { interval ->
            intervals += interval
            positions
        },
        team = { _, round, _, _, outgoing ->
            channelFlow {
                rounds += round
                launch { outgoing.collect { sent += it } }
                incoming.collect { send(it) }
            }
        },
        clock = ServerClock(elapsed = { currentTime }, fallback = { currentTime }),
        alerts = object : GameAlerts by SilentAlerts {
            override fun huntersReleased() { alerts += "release" }
            override fun revealed() { alerts += "reveal" }
            override fun leftZone() { alerts += "zone" }
            override fun paused() { alerts += "paused" }
            override fun resumed() { alerts += "resumed" }
            override fun captured() { alerts += "captured" }
            override fun gameOver() { alerts += "over" }
        },
        voice = VoiceChat(games, voice, FakeVoiceCues()),
        items = GameItems(server, ServerClock(elapsed = { currentTime }, fallback = { currentTime }), SilentAlerts),
        tracks = noRecord(),
    )

    private fun at(metersNorth: Double, accuracy: Float = 5f) =
        Event.Moved(GeoPoint(center.latitude + metersNorth / 111_320, center.longitude), accuracy)

    @Test
    fun `a fugitive answers every reveal until the end`() = runTest {
        val session = session()
        positions.emit(at(0.0))
        val run = launch { session.run() }
        advanceTimeBy(5 * minute + 1)
        assertEquals(listOf("release"), alerts)
        assertTrue(games.requests.isEmpty())
        advanceTimeBy(5 * minute)
        assertEquals(listOf("signature 1"), games.requests)
        advanceTimeBy(40 * minute)
        assertTrue(run.isCompleted)
        assertEquals((1..8).map { "signature $it" }, games.requests)
        assertEquals("over", alerts.last())
        assertFalse(session.state.value.running)
    }

    @Test
    fun `follows its team to the new channel without stopping`() = runTest {
        val session = session()
        val run = launch { session.run() }
        runCurrent()
        val game = running(Role.FUGITIVE)
        games.state.value = game.copy(lobby = game.lobby.copy(teamRound = 1))
        runCurrent()
        assertEquals(listOf(0, 1), rounds)
        assertTrue(session.state.value.running)
        assertTrue(alerts.isEmpty())
        run.cancel()
    }

    @Test
    fun `a failed reveal is retried, and waits for a position`() = runTest {
        games.answer = CompletableDeferred(GameError.OFFLINE)
        val run = launch { session().run() }
        advanceTimeBy(11 * minute)
        assertTrue(games.requests.isEmpty())
        positions.emit(at(0.0))
        runCurrent()
        assertEquals(1, games.requests.size)
        games.answer = CompletableDeferred(null as GameError?)
        advanceTimeBy(2 * minute)
        assertEquals(listOf("signature 1", "signature 1"), games.requests)
        run.cancel()
    }

    @Test
    fun `hears its team for the length of the game`() = runTest {
        val run = launch { session().run() }
        runCurrent()
        assertEquals(1, voice.joins)
        voice.link.send(VoiceLink.Event.Connection(true))
        advanceTimeBy(5 * minute + 1_000)
        // Le salon commun est quitté, celui du camp pas encore rejoint.
        assertEquals(1, voice.joins)
        advanceTimeBy(1_500)
        assertEquals(2, voice.joins)
        advanceTimeBy(46 * minute)
        assertTrue(run.isCompleted)
        assertEquals(2, voice.joins)
    }

    @Test
    fun `hunters never send a signature`() = runTest {
        games.state.value = running(Role.HUNTER)
        positions.emit(at(0.0))
        session().run()
        assertTrue(games.requests.isEmpty())
    }

    @Test
    fun `shares moves, not standing still`() = runTest {
        val run = launch { session().run() }
        positions.emit(at(0.0))
        advanceTimeBy(55_000)
        assertEquals(1, sent.size)
        positions.emit(at(5.0))
        advanceTimeBy(3_000)
        assertEquals(1, sent.size)
        positions.emit(at(30.0))
        advanceTimeBy(10_001)
        assertEquals(2, sent.size)
        advanceTimeBy(10 * minute)
        assertEquals(12, sent.size)
        run.cancel()
    }

    private val presences get() = server.requests.count { it == "presence" }

    @Test
    fun `signals its presence during the hunt, when sure of it and moving`() = runTest {
        val run = launch { session().run() }
        positions.emit(at(0.0))
        advanceTimeBy(5 * minute)
        assertEquals(0, presences)
        positions.emit(at(0.0, accuracy = 60f))
        advanceTimeBy(20_000)
        assertEquals(0, presences)
        positions.emit(at(0.0))
        advanceTimeBy(30_000)
        assertEquals(1, presences)
        positions.emit(at(30.0))
        advanceTimeBy(10_001)
        assertEquals(2, presences)
        run.cancel()
    }

    @Test
    fun `follows the player closely only while the map is visible`() = runTest {
        val session = session()
        val run = launch { session.run() }
        runCurrent()
        session.watch(true)
        runCurrent()
        session.watch(false)
        runCurrent()
        assertEquals(listOf(10_000L, 1_000L, 10_000L), intervals)
        run.cancel()
    }

    @Test
    fun `forgets silent teammates and ignores itself`() = runTest {
        val session = session()
        val run = launch { session.run() }
        runCurrent()
        incoming.emit(TeamPosition("u2", center))
        incoming.emit(TeamPosition("u1", center))
        runCurrent()
        assertEquals(setOf("u2"), session.state.value.teammates.keys)
        advanceTimeBy(4 * minute)
        assertTrue(session.state.value.teammates.isEmpty())
        run.cancel()
    }

    @Test
    fun `warns once when leaving the zone, if sure`() = runTest {
        val session = session()
        val run = launch { session.run() }
        runCurrent()
        for (event in listOf(at(600.0, accuracy = 200f), at(600.0), at(700.0), at(100.0, accuracy = 200f))) {
            positions.emit(event)
            runCurrent()
        }
        assertEquals(listOf("zone"), alerts)
        assertTrue(session.state.value.outsideZone)
        positions.emit(at(100.0))
        runCurrent()
        assertFalse(session.state.value.outsideZone)
        run.cancel()
    }

    private fun captured(role: Role, endedAt: Long? = null): GameState.Joined {
        val game = running(role)
        return game.copy(
            lobby = game.lobby.copy(endedAt = endedAt, players = game.lobby.players.map { it.copy(capturedAt = 1) }),
        )
    }

    @Test
    fun `a captured fugitive is out, an infected one hunts`() = runTest {
        val session = session()
        val out = launch { session.run() }
        runCurrent()
        games.state.value = captured(Role.FUGITIVE)
        runCurrent()
        assertTrue(out.isCompleted)
        assertEquals(listOf("captured"), alerts)

        games.state.value = running(Role.FUGITIVE)
        val infected = launch { session.run() }
        runCurrent()
        games.state.value = captured(Role.HUNTER)
        runCurrent()
        assertTrue(infected.isActive)
        assertTrue(session.state.value.running)
        games.state.value = captured(Role.HUNTER, endedAt = 5)
        runCurrent()
        assertTrue(infected.isCompleted)
        assertEquals("over", alerts.last())
    }

    @Test
    fun `stops when the host stops the game`() = runTest {
        val run = launch { session().run() }
        runCurrent()
        games.state.value = joinedGame()
        runCurrent()
        assertTrue(run.isCompleted)
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `zones know what they contain`() {
        val square = Zone.Polygon(
            listOf(GeoPoint(48.0, 2.0), GeoPoint(48.0, 2.1), GeoPoint(48.1, 2.1), GeoPoint(48.1, 2.0)),
        )
        assertTrue(GeoPoint(48.05, 2.05) in square)
        assertFalse(GeoPoint(48.05, 2.15) in square)
        assertFalse(GeoPoint(47.95, 2.05) in square)
        assertTrue(at(499.0).point in Zone.Circle(center, 500))
        assertFalse(at(502.0).point in Zone.Circle(center, 500))
    }

    @Test
    fun `counts satellites until a position arrives, then keeps it`() = runTest {
        val session = session()
        val run = launch { session.run() }
        runCurrent()
        positions.emit(Event.Searching(3))
        runCurrent()
        assertNull(session.state.value.own)
        assertEquals(3, session.state.value.satellites)
        positions.emit(at(0.0))
        positions.emit(Event.Searching(0))
        runCurrent()
        assertEquals(at(0.0), session.state.value.own)
        run.cancel()
    }

    @Test
    fun `a pause keeps the service but sends nothing`() = runTest {
        val session = session()
        val run = launch { session.run() }
        positions.emit(at(0.0))
        advanceTimeBy(6 * minute + 1)
        val before = sent.size
        val playing = games.state.value as GameState.Joined
        games.state.value = playing.copy(lobby = playing.lobby.copy(pausedAt = currentTime))
        advanceTimeBy(60 * minute)
        assertTrue(session.state.value.paused)
        assertEquals(before, sent.size)
        assertTrue("over" !in alerts)

        games.state.value = playing.copy(lobby = playing.lobby.copy(startedAt = 60 * minute, launchedAt = 0))
        runCurrent()
        assertTrue(session.state.value.running && !session.state.value.paused)
        assertEquals(listOf("paused", "resumed"), alerts.filter { it.endsWith("ed") && it != "captured" })
        run.cancel()
    }

    @Test
    fun `with hidden roles, hunters are revealed too and nobody shares a position`() = runTest {
        val game = running(Role.HUNTER)
        games.state.value = game.copy(lobby = game.lobby.copy(settings = game.lobby.settings.copy(mode = GameMode.HIDDEN)))
        positions.emit(Event.Moved(center, 5f))
        val run = launch { session().run() }
        advanceTimeBy(10 * minute + 1)
        assertEquals(listOf("signature 1"), games.requests)
        assertEquals(emptyList<GeoPoint>(), sent)
        assertEquals(0, presences)
        run.cancel()
    }

    @Test
    fun `the host can cut the head start short`() = runTest {
        val run = launch { session().run() }
        advanceTimeBy(2 * minute)
        assertTrue(alerts.isEmpty())
        val playing = games.state.value as GameState.Joined
        games.state.value = playing.copy(lobby = playing.lobby.copy(startedAt = currentTime - 5 * minute, launchedAt = 0))
        runCurrent()
        assertEquals(listOf("release"), alerts)
        assertEquals(2, voice.joins)
        advanceTimeBy(minute)
        assertEquals(listOf("release"), alerts)
        run.cancel()
    }
}
