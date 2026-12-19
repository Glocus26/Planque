package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameSession
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.ItemAnswer
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemKind
import io.github.glocus26.planque.domain.LocationTracker
import io.github.glocus26.planque.domain.Power
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.TeamItems
import io.github.glocus26.planque.domain.Timeline.Phase
import io.github.glocus26.planque.domain.VoiceChat
import io.github.glocus26.planque.domain.moved
import io.github.glocus26.planque.ui.game.Aim
import io.github.glocus26.planque.ui.game.GameViewModel
import io.github.glocus26.planque.ui.game.PowersState
import io.github.glocus26.planque.ui.game.PowersState.Status
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GameViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private var now = 0L
    private val games = FakeGameRepository(started())
    private val itemServer = FakeItemRepository()
    private val access = FakeDeviceAccess()
    private val settings = FakeSettingsRepository()

    private fun started(): GameState.Joined = joinedGame().run { copy(lobby = lobby.copy(startedAt = 0)) }

    private fun viewModel(): GameViewModel {
        val clock = ServerClock(elapsed = { 0 }, fallback = { now })
        val items = GameItems(itemServer, clock, SilentAlerts)
        val session = GameSession(games, { emptyFlow() }, { _, _, _, _, _ -> emptyFlow() }, clock, SilentAlerts, VoiceChat(games, FakeVoiceLink(), FakeVoiceCues()), items, noRecord())
        return GameViewModel(games, session, items, clock, access, settings)
    }

    @Test
    fun `counts down to the next moments`() = runTest {
        now = 61_500
        var state = viewModel().state.first { it.game != null }
        assertTrue(state.phase is Phase.HeadStart)
        assertEquals(239L, state.remainingSeconds)
        assertNull(state.nextRevealSeconds)

        now = 6 * 60_000
        state = viewModel().state.first { it.game != null }
        assertEquals(44 * 60L, state.remainingSeconds)
        assertEquals(4 * 60L, state.nextRevealSeconds)

        now = 50 * 60_000
        assertEquals(Phase.Over, viewModel().state.first { it.game != null }.phase)
    }

    @Test
    fun `goes back to the lobby or home`() = runTest {
        games.state.value = joinedGame()
        assertTrue(viewModel().state.first { it.game != null }.backToLobby)
        games.state.value = GameState.None()
        assertTrue(viewModel().state.first { it.closed }.closed)
    }

    @Test
    fun `shows why an item did not work`() = runTest {
        val viewModel = viewModel()
        itemServer.answer = itemServer.answer.copy(error = ItemError.NO_REVEAL_LEFT)
        viewModel.use(Item("i1", ItemKind.BEACON, GeoPoint(48.85, 2.35)))
        assertEquals(ItemError.NO_REVEAL_LEFT, viewModel.state.first { it.itemError != null }.itemError)

        // Le radar a besoin d'une position : l'objet n'est pas gaspillé.
        viewModel.use(Item("i2", ItemKind.RADAR, GeoPoint(48.85, 2.35)))
        assertEquals(ItemError.NO_POSITION, viewModel.state.first { it.itemError == ItemError.NO_POSITION }.itemError)
        assertEquals(listOf("use i1"), itemServer.requests)
        assertNull(viewModel.state.first { it.itemError == null }.itemError)
    }

    @Test
    fun `waits for a direction before using the band`() = runTest {
        now = 6 * 60_000
        val place = GeoPoint(48.85, 2.35)
        itemServer.answer = ItemAnswer(
            TeamItems(true, emptyList(), emptyList(), power = Power(Agent.SCOUT, readyAt = 7 * 60_000, ultimateUsed = true)),
        )
        val clock = ServerClock(elapsed = { 0 }, fallback = { now })
        val items = GameItems(itemServer, clock, SilentAlerts)
        val session = GameSession(
            games, { flowOf(LocationTracker.Event.Moved(place, 5f)) }, { _, _, _, _, _ -> emptyFlow() },
            clock, SilentAlerts, VoiceChat(games, FakeVoiceLink(), FakeVoiceCues()), items, noRecord(),
        )
        val run = launch { session.run() }
        runCurrent()
        val viewModel = GameViewModel(games, session, items, clock, access, settings)
        val powers = viewModel.state.first { it.powers != null }.powers
        assertEquals(PowersState(Agent.SCOUT, Status.Recharging(60), Status.Used), powers)

        viewModel.aimAt(place.moved(300.0, 0.0)) // un simple toucher de la carte
        viewModel.usePower(ultimate = false)
        assertEquals(Aim.Power, viewModel.state.first { it.aim != null }.aim)
        assertTrue(itemServer.requests.none { it.startsWith("ability") })
        viewModel.aimAt(place.moved(300.0, 0.0))
        runCurrent()
        assertTrue("ability 0" in itemServer.requests)
        run.cancel()
    }

    @Test
    fun `shows why stopping failed`() = runTest {
        val viewModel = viewModel()
        games.answer.complete(GameError.OFFLINE)
        viewModel.stop()
        assertEquals(listOf("stop"), games.requests)
        assertEquals(GameError.OFFLINE, viewModel.state.first { it.error != null }.error)
    }

    @Test
    fun `blocks the game while location is missing`() = runTest {
        now = 6 * 60_000
        val viewModel = viewModel()
        assertFalse(viewModel.state.first { it.game != null }.locationMissing)
        // L'autorisation d'installer ne compte plus une fois en partie.
        access.state.value = Access(preciseLocation = true, locationOn = false)
        assertTrue(viewModel.state.first { it.locationMissing }.locationMissing)
        access.state.value = Access(preciseLocation = true, locationOn = true)
        assertFalse(viewModel.state.first { it.game != null && !it.locationMissing }.locationMissing)

        access.state.value = Access()
        now = 50 * 60_000
        assertFalse(viewModel().state.first { it.game != null }.locationMissing)
    }

    @Test
    fun `a pause stops the clock and only its author or the host ends it`() = runTest {
        now = 20 * 60_000
        val lobby = started().lobby.copy(pausedAt = 6 * 60_000L, pausedBy = "someone")
        games.state.value = started().copy(lobby = lobby.copy(hostId = "someone"))
        val state = viewModel().state.first { it.pause != null }
        assertEquals(44 * 60L, state.remainingSeconds)
        assertEquals(false, state.pause?.canResume)
        games.state.value = started().copy(lobby = lobby.copy(hostId = "someone", pausedBy = "u1"))
        assertEquals(true, viewModel().state.first { it.pause != null }.pause?.canResume)
    }

    @Test
    fun `in Classic, the host can capture a fugitive`() = runTest {
        val game = started()
        val (host, free) = game.lobby.players
        val players = listOf(
            host, free,
            free.copy(id = "u3", role = Role.HUNTER),
            free.copy(id = "u4", capturedAt = 1),
        )
        val lobby = game.lobby.copy(players = players)
        assertEquals(listOf("u2"), game.copy(lobby = lobby).suspects.map { it.id })
        for (mode in GameMode.entries - GameMode.CLASSIC) {
            assertTrue(game.copy(lobby = lobby.copy(settings = lobby.settings.copy(mode = mode))).suspects.isEmpty())
        }

        val viewModel = viewModel()
        games.answer.complete(GameError.NOT_FUGITIVE)
        viewModel.forceCapture("u2")
        assertEquals(listOf("force capture u2"), games.requests)
        assertEquals(GameError.NOT_FUGITIVE, viewModel.state.first { it.error != null }.error)
    }

    @Test
    fun `the prison closes once on a fresh capture`() = runTest {
        now = 10 * 60_000
        val game = started()
        fun caught(at: Long) = game.copy(
            lobby = game.lobby.copy(players = game.lobby.players.map { if (it.id == "u1") it.copy(capturedAt = at) else it }),
        )
        val viewModel = viewModel()
        assertFalse(viewModel.state.first { it.game != null }.caged)
        games.state.value = caught(at = 5 * 60_000)
        assertFalse(viewModel.state.first { it.game?.self?.capturedAt != null }.caged)
        games.state.value = caught(at = now - 1_000)
        assertTrue(viewModel.state.first { it.caged }.caged)
        viewModel.onCageShown()
        assertFalse(viewModel.state.first { !it.caged }.caged)
    }

    @Test
    fun `asks the server to release the hunters`() = runTest {
        val viewModel = viewModel()
        games.answer.complete(GameError.NOT_HOST)
        viewModel.skipHeadStart()
        assertEquals(listOf("skip head start"), games.requests)
        assertEquals(GameError.NOT_HOST, viewModel.state.first { it.error != null }.error)
    }
}
