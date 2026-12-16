package io.github.glocus26.planque.data

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.Signature
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.nickname

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineGameRepositoryTest {

    private val server = FakeGameServer()
    private var online = true
    private val clock = ServerClock(elapsed = { 1_000 }, fallback = { 0 })
    private val repository = OnlineGameRepository(server, object : NetworkStatus {
        override fun isOnline() = online
        override fun isMetered() = false
    }, clock)
    private val joined get() = repository.state.value as GameState.Joined

    @Test
    fun `creating signs in then shows the lobby`() = runTest {
        server.reply = lobby(version = 1)
        assertNull(repository.create(nickname("Lenny")))
        assertTrue(joined.isHost)
        assertEquals("K7Q2", joined.lobby.code.value)
        assertEquals(GameSettings(GameMode.CLASSIC, 45, 5, 5), joined.lobby.settings)
        assertEquals(Role.HUNTER, joined.self?.role)
        assertEquals("""create_game {"p_nickname":"Lenny"}""", server.calls.single())
    }

    @Test
    fun `maps server refusals`() = runTest {
        val code = (GameCode.parse("K7Q2") as GameCode.ParseResult.Valid).code
        mapOf(
            "not_found" to GameError.GAME_NOT_FOUND,
            "too_many_attempts" to GameError.TOO_MANY_ATTEMPTS,
            "game_full" to GameError.GAME_FULL,
            "already_started" to GameError.ALREADY_STARTED,
            "nouveau" to GameError.SERVER,
        ).forEach { (wire, error) ->
            server.reply = json("""{"error":"$wire"}""")
            assertEquals(error, repository.join(code, nickname("Lenny")))
        }
        assertEquals(GameState.Unknown, repository.state.value)
    }

    @Test
    fun `tells a missing connection from a silent server`() = runTest {
        server.failure = IOException()
        assertEquals(GameError.SERVER, repository.create(nickname("Lenny")))
        online = false
        assertEquals(GameError.OFFLINE, repository.create(nickname("Lenny")))
        server.failure = GameServerException(IllegalStateException())
        assertEquals(GameError.SERVER, repository.create(nickname("Lenny")))
        server.failure = NoGameServerException()
        assertEquals(GameError.NO_SERVER, repository.create(nickname("Lenny")))
    }

    @Test
    fun `an unreadable lobby is a server error`() = runTest {
        server.reply = json("""{"id":"g1"}""")
        assertEquals(GameError.SERVER, repository.create(nickname("Lenny")))
    }

    @Test
    fun `sends and reads both zone shapes`() = runTest {
        val center = GeoPoint(48.85, 2.35)
        val shapes = mapOf(
            Zone.Circle(center, 500) to """{"type":"circle","center":{"lat":48.85,"lng":2.35},"radius":500}""",
            Zone.Polygon(listOf(center, GeoPoint(48.86, 2.35), GeoPoint(48.86, 2.37))) to
                """{"type":"polygon","points":[{"lat":48.85,"lng":2.35},{"lat":48.86,"lng":2.35},{"lat":48.86,"lng":2.37}]}""",
        )
        shapes.forEach { (zone, wire) ->
            server.reply = JsonObject(lobby(version = 1) + ("zone" to json(wire)))
            assertNull(repository.updateZone(zone))
            assertEquals("update_zone {\"p_zone\":$wire}", server.calls.last())
            assertEquals(zone, joined.lobby.zone)
        }
        server.reply = lobby(version = 2)
        repository.resume()
        assertNull(joined.lobby.zone)
    }

    @Test
    fun `resuming without an account does not call the server`() = runTest {
        server.userId = null
        assertNull(repository.resume())
        assertEquals(GameState.None(), repository.state.value)
        assertTrue(server.calls.isEmpty())
    }

    @Test
    fun `follows changes and ignores older ones`() = runTest(UnconfinedTestDispatcher()) {
        enterGame()
        backgroundScope.launch { repository.keepInSync() }
        server.events.send(GameServerEvent.LobbyChanged(lobby(version = 5, others = listOf("u2"))))
        assertEquals(2, joined.lobby.players.size)
        server.events.send(GameServerEvent.LobbyChanged(lobby(version = 4)))
        assertEquals(2, joined.lobby.players.size)
    }

    @Test
    fun `refreshes after each reconnection and tracks presence`() = runTest(UnconfinedTestDispatcher()) {
        enterGame()
        backgroundScope.launch { repository.keepInSync() }
        server.reply = lobby(version = 7, others = listOf("u2"))
        server.events.send(GameServerEvent.Connection(true))
        server.events.send(GameServerEvent.Online(setOf("u1", "u2")))
        assertEquals(7L, joined.lobby.version)
        assertTrue(joined.connected)
        assertEquals(setOf("u1", "u2"), joined.onlineIds)

        server.events.send(GameServerEvent.Connection(false))
        assertEquals(emptySet<String>(), joined.onlineIds)
    }

    @Test
    fun `being kicked closes the game`() = runTest(UnconfinedTestDispatcher()) {
        enterGame()
        backgroundScope.launch { repository.keepInSync() }
        server.events.send(GameServerEvent.LobbyChanged(lobby(version = 2, self = false, others = listOf("u2"))))
        assertEquals(GameState.None(removed = true), repository.state.value)
        repository.acknowledgeRemoval()
        assertEquals(GameState.None(), repository.state.value)
    }

    @Test
    fun `a late broadcast does not bring back a game that was left`() = runTest(UnconfinedTestDispatcher()) {
        enterGame()
        backgroundScope.launch { repository.keepInSync() }
        server.reply = json("{}")
        assertNull(repository.leave())
        server.events.send(GameServerEvent.LobbyChanged(lobby(version = 9)))
        assertEquals(GameState.None(), repository.state.value)
    }

    @Test
    fun `leaving is not a removal even if the broadcast comes first`() = runTest(UnconfinedTestDispatcher()) {
        enterGame()
        backgroundScope.launch { repository.keepInSync() }
        server.reply = json("{}")
        server.beforeReply = {
            server.events.send(GameServerEvent.LobbyChanged(lobby(version = 2, self = false, others = listOf("u2"))))
            assertEquals(GameState.None(), repository.state.value)
        }
        assertNull(repository.leave())
        assertEquals(GameState.None(), repository.state.value)
    }

    @Test
    fun `reads a running game and sets the clock`() = runTest {
        server.reply = runningLobby
        assertNull(repository.start(emptyList()))
        assertEquals(60_000L, joined.lobby.startedAt)
        assertEquals(90_000L, clock.now())
        assertEquals(listOf(Signature("u2", 1, GeoPoint(48.85, 2.35), 150)), joined.lobby.signatures)
        assertNull(repository.sendSignature(2, GeoPoint(48.8, 2.3)))
        assertEquals("""send_signature {"p_index":2,"p_lat":48.8,"p_lng":2.3}""", server.calls.last())
    }

    @Test
    fun `keeps only the latest signature of each fugitive`() = runTest(UnconfinedTestDispatcher()) {
        server.reply = runningLobby
        repository.start(emptyList())
        backgroundScope.launch { repository.keepInSync() }
        server.events.send(GameServerEvent.SignatureRevealed(signature("u2", 3)))
        server.events.send(GameServerEvent.SignatureRevealed(signature("u2", 2)))
        server.events.send(GameServerEvent.SignatureRevealed(signature("u3", 3)))
        server.events.send(GameServerEvent.SignatureRevealed(json("{}")))
        assertEquals(listOf("u2" to 3, "u3" to 3), joined.lobby.signatures.map { it.playerId to it.index })

        server.events.send(GameServerEvent.LobbyChanged(lobby(version = 2)))
        server.events.send(GameServerEvent.SignatureRevealed(signature("u2", 4)))
        assertTrue(joined.lobby.signatures.isEmpty())
    }

    private fun signature(player: String, index: Int) =
        json("""{"player_id":"$player","index":$index,"center":{"lat":48.85,"lng":2.35},"radius":150}""")

    private val runningLobby
        get() = JsonObject(
            lobby(version = 1) +
                json("""{"started_at":60000,"server_time":90000,"signatures":[${signature("u2", 1)}]}"""),
        )

    @Test
    fun `a failed departure keeps the game`() = runTest {
        enterGame()
        server.failure = IOException()
        assertEquals(GameError.SERVER, repository.leave())
        assertTrue(repository.state.value is GameState.Joined)
    }

    private suspend fun enterGame() {
        server.reply = lobby(version = 1)
        repository.create(nickname("Lenny"))
    }

    private fun lobby(version: Int, self: Boolean = true, others: List<String> = emptyList()): JsonObject {
        val players = (if (self) listOf("u1") else emptyList()) + others
        return json(
            """{"id":"g1","code":"K7Q2","host_id":"u1","version":$version,
            "settings":{"mode":"classic","duration_minutes":45,"head_start_minutes":5,"reveal_minutes":5},
            "players":[${players.joinToString { """{"id":"$it","nickname":"J $it","role":"hunter","ready":false}""" }}]}""",
        )
    }

    private fun hiddenLobby(version: Int, vararg extra: String) = JsonObject(
        json(lobby(version, others = listOf("u2")).toString().replace("\"hunter\"", "null").replace("classic", "hidden")) +
            json("""{"started_at":0,"launched_at":7,"server_time":0${extra.joinToString("") { ",$it" }}}"""),
    )

    @Test
    fun `asks for its own role when others hide it, then keeps it`() = runTest(UnconfinedTestDispatcher()) {
        enterGame()
        val following = backgroundScope.launch { repository.keepInSync() }
        server.reply = hiddenLobby(3, "\"own_role\":\"fugitive\"")
        server.events.send(GameServerEvent.LobbyChanged(hiddenLobby(3)))
        assertEquals("get_lobby {}", server.calls.last())
        assertEquals(listOf(Role.FUGITIVE, null), joined.lobby.players.map { it.role })

        val calls = server.calls.size
        server.events.send(GameServerEvent.LobbyChanged(hiddenLobby(4)))
        assertEquals(4L, joined.lobby.version)
        assertEquals(listOf(Role.FUGITIVE, null), joined.lobby.players.map { it.role })
        assertEquals(calls, server.calls.size)
        following.cancel()
    }

    @Test
    fun `fetches everyone's role at the end`() = runTest(UnconfinedTestDispatcher()) {
        server.reply = hiddenLobby(3, "\"own_role\":\"fugitive\"")
        repository.resume()
        val following = backgroundScope.launch { repository.keepInSync() }
        server.reply = lobby(version = 3, others = listOf("u2"))
        assertNull(joined.lobby.players.last().role)
        advanceTimeBy(51 * 60_000L)
        assertEquals(Role.HUNTER, joined.lobby.players.last().role)
        following.cancel()
    }
}

private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

private class FakeGameServer : GameServer {
    var userId: String? = "u1"
    var reply = JsonObject(emptyMap())
    var failure: Exception? = null
    var beforeReply: suspend () -> Unit = {}
    val calls = mutableListOf<String>()
    val events = Channel<GameServerEvent>(Channel.UNLIMITED)

    override suspend fun knownUserId(): String? = userId
    override suspend fun signIn(): String = userId ?: "u1"
    override suspend fun call(function: String, parameters: JsonObject): JsonObject {
        failure?.let { throw it }
        calls += "$function $parameters"
        beforeReply()
        return reply
    }
    override fun events(gameId: String, userId: String): Flow<GameServerEvent> = events.receiveAsFlow()
    override fun team(gameId: String, round: Int, role: String, outgoing: Flow<JsonObject>): Flow<TeamMessage> = emptyFlow()
    override suspend fun voiceAccess(): VoiceAccess = throw NoGameServerException()
}
