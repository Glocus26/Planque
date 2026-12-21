package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.AdBreak
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.ItemPlaces
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.lobby.LobbyViewModel
import io.github.glocus26.planque.ui.lobby.PlayerRow
import io.github.glocus26.planque.ui.lobby.SpecialMissionUiState
import io.github.glocus26.planque.ui.lobby.SpecialMissionViewModel
import io.github.glocus26.planque.ui.lobby.teams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LobbyViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val games = FakeGameRepository(joinedGame())
    private val maps = FakeOfflineMaps()
    private var found = emptyList<GeoPoint>()
    private val settings = FakeSettingsRepository()
    private val places = ItemPlaces { _, _ -> found }
    private var now = 100_000L
    private val clock = ServerClock(elapsed = { now }, fallback = { now })

    @Test
    fun `runs one action at a time and shows its error`() {
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        viewModel.toggleReady()
        viewModel.setRole("u2", Role.HUNTER)
        assertEquals(listOf("ready true"), games.requests)
        assertTrue(viewModel.state.value.busy)

        games.answer.complete(GameError.OFFLINE)
        assertFalse(viewModel.state.value.busy)
        assertEquals(GameError.OFFLINE, viewModel.state.value.error)
    }

    @Test
    fun `plus agents need plus`() {
        games.answer.complete(null)
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        viewModel.chooseAgent(Agent.PRANK)
        assertTrue(games.requests.isEmpty())

        settings.settings.value = settings.settings.value.copy(profile = Profile(plus = true))
        viewModel.chooseAgent(Agent.PRANK)
        assertEquals("agent PRANK", games.requests.first())
    }

    @Test
    fun `clears the error once reconnected`() {
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        games.answer.complete(GameError.OFFLINE)
        viewModel.toggleReady()
        games.state.value = joinedGame().copy(connected = true)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun `reports saved settings only on success`() {
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        val settings = joinedGame().lobby.settings.copy(durationMinutes = 60)
        games.answer.complete(GameError.SERVER)
        viewModel.saveSettings(settings)
        assertFalse(viewModel.state.value.saved)

        games.answer = CompletableDeferred(null as GameError?)
        viewModel.saveSettings(settings)
        assertTrue(viewModel.state.value.saved)
    }

    @Test
    fun `prepares the map of each new zone once`() {
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        viewModel.downloadMap()
        assertTrue(maps.requests.isEmpty())

        val game = joinedGame()
        val zone = Zone.Circle(GeoPoint(48.85, 2.35), 500)
        games.state.value = game.copy(lobby = game.lobby.copy(zone = zone))
        games.state.value = game.copy(lobby = game.lobby.copy(zone = zone, version = 2))
        assertEquals(listOf("prepare"), maps.requests)
        maps.status.value = OfflineMapStatus.WaitingForWifi
        assertEquals(OfflineMapStatus.WaitingForWifi, viewModel.state.value.offlineMap)
        viewModel.downloadMap()
        assertEquals(listOf("prepare", "download"), maps.requests)
    }

    @Test
    fun `the host counts as ready and starts the game`() {
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        assertEquals(1, viewModel.state.value.readyCount)
        assertFalse(viewModel.state.value.started)
        viewModel.start()
        assertEquals(listOf("start 0"), games.requests)
        val game = joinedGame()
        games.state.value = game.copy(lobby = game.lobby.copy(startedAt = 0))
        assertTrue(viewModel.state.value.started)
    }

    @Test
    fun `closes when the game is over`() {
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        assertFalse(viewModel.state.value.closed)
        games.state.value = GameState.None(removed = true)
        assertTrue(viewModel.state.value.closed)
    }

    @Test
    fun `closes if the game cannot be resumed`() {
        games.state.value = GameState.Unknown
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        assertEquals(listOf("resume"), games.requests)
        assertFalse(viewModel.state.value.closed)
        games.answer.complete(GameError.OFFLINE)
        assertTrue(viewModel.state.value.closed)
    }

    @Test
    fun `marks absent players only when presence is known`() {
        val game = joinedGame(hostId = "u2")
        assertTrue(game.teams().fugitives.none { it.offline || it.manageable })

        val connected = game.copy(connected = true, onlineIds = setOf("u1"))
        assertEquals(listOf(false, true), connected.teams().fugitives.map { it.offline })
        assertEquals(listOf(false, true), connected.teams().fugitives.map { it.isHost })
    }

    @Test
    fun `sorts players by side once they have one`() {
        val joined = joinedGame("u1", "u1", "u2", "u3")
        fun names(rows: List<PlayerRow>) = rows.map { it.player.id }
        val players = joined.lobby.players.mapIndexed { index, player ->
            player.copy(role = if (index == 0) Role.HUNTER else Role.FUGITIVE, hasTeam = index != 2)
        }
        val classic = joined.copy(lobby = joined.lobby.copy(players = players))
        assertEquals(listOf("u1"), names(classic.teams().hunters))
        assertEquals(listOf("u2"), names(classic.teams().fugitives))
        assertEquals(listOf("u3"), names(classic.teams().others))
        assertTrue(classic.teams().open)

        // En Infecté, les camps n'existent qu'après le tirage ; en Rôle caché, jamais au salon.
        fun inMode(mode: GameMode, drawnAt: Long?) = classic.copy(
            lobby = classic.lobby.copy(settings = classic.lobby.settings.copy(mode = mode), drawnAt = drawnAt),
        ).teams()
        assertFalse(inMode(GameMode.INFECTED, null).shown)
        assertEquals(3, inMode(GameMode.INFECTED, null).others.size)
        assertEquals(listOf("u2", "u3"), names(inMode(GameMode.INFECTED, 5).fugitives))
        assertFalse(inMode(GameMode.INFECTED, 5).open)
        assertFalse(inMode(GameMode.HIDDEN, 5).shown)
    }

    @Test
    fun `choosing a side then an agent makes the player ready`() {
        games.state.value = joinedGame(hostId = "u2")
        games.answer.complete(null)
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        viewModel.chooseTeam(Role.HUNTER)
        assertTrue(viewModel.state.value.pickAgent)
        viewModel.onAgentOpened()
        assertFalse(viewModel.state.value.pickAgent)
        viewModel.chooseAgent(Agent.SCOUT)
        assertTrue(viewModel.state.value.saved)
        assertEquals(listOf("team HUNTER", "agent SCOUT", "ready true"), games.requests)
    }

    @Test
    fun `an agent alone does not make the player ready`() {
        val joined = joinedGame(hostId = "u2")
        games.state.value = joined.copy(
            lobby = joined.lobby.copy(players = joined.lobby.players.map { it.copy(hasTeam = false) }),
        )
        games.answer.complete(null)
        LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings)).chooseAgent(null)
        assertEquals(listOf("agent null"), games.requests)
    }

    @Test
    fun `shows a live draw once`() {
        val joined = joinedGame()
        fun drawn(at: Long?) = joined.copy(lobby = joined.lobby.copy(drawnAt = at))
        games.state.value = drawn(now - 1_000)
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        // Déjà fait à l'arrivée de ce joueur.
        assertNull(viewModel.state.value.draw)

        games.state.value = drawn(now)
        assertEquals(now, viewModel.state.value.draw)
        now += 2_000
        assertEquals(2_000L, viewModel.sinceDraw(100_000))
        games.state.value = drawn(100_000).copy(connected = true)
        assertEquals(100_000L, viewModel.state.value.draw)
        viewModel.onDrawSeen()
        games.state.value = drawn(100_000)
        assertNull(viewModel.state.value.draw)

        // Un camp changé à la main annule le tirage affiché.
        games.state.value = drawn(now)
        games.state.value = drawn(null)
        assertNull(viewModel.state.value.draw)

        games.state.value = drawn(now - 60_000)
        assertNull(viewModel.state.value.draw)
    }

    @Test
    fun `does not start without enough places for the items`() {
        val joined = joinedGame()
        val zone = Zone.Circle(GeoPoint(48.85, 2.35), 500)
        games.state.value = joined.copy(
            lobby = joined.lobby.copy(zone = zone, settings = joined.lobby.settings.copy(itemCount = 2)),
        )
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        viewModel.start()
        assertEquals(GameError.PLACES_MISSING, viewModel.state.value.error)
        assertTrue(games.requests.isEmpty())

        // Deux objets et les trois zones d'extraction.
        found = List(5) { GeoPoint(48.85 + it * 0.0005, 2.35) }
        viewModel.start()
        assertEquals(listOf("start 5"), games.requests)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `the ad plays in full before the game starts`() = runTest {
        val joined = joinedGame()
        val players = joined.lobby.players.mapIndexed { i, player -> player.copy(role = Role.entries[i]) }
        val zone = Zone.Circle(GeoPoint(48.85, 2.35), 500)
        games.state.value = joined.copy(lobby = joined.lobby.copy(zone = zone, players = players, adAt = now + 1_000))
        games.answer.complete(null)
        found = List(3) { GeoPoint(48.85 + it * 0.0005, 2.35) }
        val viewModel = LobbyViewModel(games, maps, places, clock, settings, AdBreak(games, clock, settings))
        settings.setAdsEnabled(true)
        viewModel.start()
        assertEquals(listOf("ad"), games.requests)
        assertTrue(viewModel.state.value.busy)
        advanceTimeBy(1_000 + AdBreak.DURATION - 1)
        assertEquals(listOf("ad"), games.requests)
        advanceTimeBy(2)
        assertEquals(listOf("ad", "start 3"), games.requests)

        games.requests.clear()
        settings.setProfile(Profile(plus = true))
        viewModel.start()
        assertEquals(listOf("start 3"), games.requests)

        games.requests.clear()
        settings.setProfile(Profile())
        settings.setAdsEnabled(false)
        viewModel.start()
        assertEquals(listOf("start 3"), games.requests)
    }

    @Test
    fun `a special mission must be inside the zone and complete`() {
        val zone = Zone.Circle(GeoPoint(48.85, 2.35), 500)
        games.state.value = joinedGame().run { copy(lobby = lobby.copy(zone = zone)) }
        val viewModel = SpecialMissionViewModel(games)
        viewModel.onMapTapped(GeoPoint(48.9, 2.35))
        assertEquals(SpecialMissionUiState.Problem.OUTSIDE_ZONE, viewModel.state.value.problem)
        viewModel.save("Quelle année ?", "1897")
        assertEquals(SpecialMissionUiState.Problem.INCOMPLETE, viewModel.state.value.problem)
        viewModel.onMapTapped(zone.center)
        games.answer.complete(null)
        viewModel.save("Quelle année ?", "1897")
        assertEquals(listOf("special Quelle année ?"), games.requests)
        assertTrue(viewModel.state.value.closed)
    }
}
