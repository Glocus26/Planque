package io.github.glocus26.planque.data

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Lobby
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Zone

@Singleton
class OnlineGameRepository @Inject constructor(
    private val server: GameServer,
    private val networkStatus: NetworkStatus,
) : GameRepository {

    private val _state = MutableStateFlow<GameState>(GameState.Unknown)
    override val state: StateFlow<GameState> = _state.asStateFlow()

    /** Une demande à la fois : deux appuis rapides ne créent pas deux comptes ni deux parties. */
    private val requests = Mutex()
    /** La diffusion de notre propre départ peut arriver avant la réponse du serveur. */
    @Volatile
    private var leaving = false
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun resume(): GameError? = attempt {
        val userId = server.knownUserId()
        if (userId == null) {
            _state.compareAndSet(GameState.Unknown, GameState.None())
            null
        } else {
            apply(userId, server.call("get_lobby", NO_PARAMETERS))
        }
    }

    override suspend fun create(host: Nickname): GameError? = request("create_game") {
        put("p_nickname", host.value)
    }

    override suspend fun join(code: GameCode, player: Nickname): GameError? = request("join_game") {
        put("p_code", code.value)
        put("p_nickname", player.value)
    }

    override suspend fun leave(): GameError? = attempt {
        leaving = true
        try {
            server.call("leave_game", NO_PARAMETERS)
            _state.value = GameState.None()
        } finally {
            leaving = false
        }
        null
    }

    override suspend fun setReady(ready: Boolean): GameError? = request("set_ready") {
        put("p_ready", ready)
    }

    override suspend fun setRole(playerId: String, role: Role): GameError? = request("set_player_role") {
        put("p_player_id", playerId)
        put("p_role", RoleDto.of(role).wire)
    }

    override suspend fun shuffleRoles(): GameError? = request("shuffle_roles")

    override suspend fun kick(playerId: String): GameError? = request("kick_player") {
        put("p_player_id", playerId)
    }

    override suspend fun updateSettings(settings: GameSettings): GameError? = request("update_game_settings") {
        put("p_mode", ModeDto.of(settings.mode).wire)
        put("p_duration_minutes", settings.durationMinutes)
        put("p_head_start_minutes", settings.headStartMinutes)
        put("p_reveal_minutes", settings.revealMinutes)
    }

    override suspend fun updateZone(zone: Zone): GameError? = request("update_zone") {
        put("p_zone", json.encodeToJsonElement(ZoneDto.of(zone)))
    }

    override suspend fun keepInSync() {
        _state.map { (it as? GameState.Joined)?.let { joined -> joined.lobby.id to joined.ownId } }
            .distinctUntilChanged()
            .collectLatest { current ->
                if (current != null) follow(gameId = current.first, userId = current.second)
            }
    }

    private suspend fun follow(gameId: String, userId: String) {
        try {
            server.events(gameId, userId).collect { event ->
                when (event) {
                    is GameServerEvent.Connection -> {
                        updateJoined(gameId) {
                            it.copy(
                                connected = event.connected,
                                onlineIds = if (event.connected) it.onlineIds else emptySet(),
                            )
                        }
                        // Rattrape les changements manqués hors connexion.
                        if (event.connected) resume()
                    }
                    is GameServerEvent.Online -> updateJoined(gameId) { it.copy(onlineIds = event.userIds) }
                    is GameServerEvent.LobbyChanged -> parse(event.lobby)?.let { show(userId, it, entering = false) }
                }
            }
        } finally {
            updateJoined(gameId) { it.copy(connected = false, onlineIds = emptySet()) }
        }
    }

    override fun acknowledgeRemoval() {
        _state.compareAndSet(GameState.None(removed = true), GameState.None())
    }

    private suspend fun request(
        function: String,
        parameters: JsonObjectBuilder.() -> Unit = {},
    ): GameError? = attempt {
        apply(server.signIn(), server.call(function, buildJsonObject(parameters)))
    }

    private suspend fun attempt(action: suspend () -> GameError?): GameError? = requests.withLock {
        try {
            action()
        } catch (_: IOException) {
            if (networkStatus.isOnline()) GameError.SERVER else GameError.OFFLINE
        } catch (_: GameServerException) {
            GameError.SERVER
        } catch (_: NoGameServerException) {
            GameError.NO_SERVER
        }
    }

    private fun apply(userId: String, response: JsonObject): GameError? {
        val code = response["error"]?.jsonPrimitive?.contentOrNull
        if (code != null) {
            val error = ERRORS[code] ?: GameError.SERVER
            if (error == GameError.NOT_IN_GAME) {
                _state.update { GameState.None(removed = it is GameState.Joined || it == GameState.None(true)) }
            }
            return error
        }
        val lobby = parse(response) ?: return GameError.SERVER
        show(userId, lobby, entering = true)
        return null
    }

    /** Une diffusion ([entering] faux) ne fait jamais entrer dans une partie que le joueur a quittée. */
    private fun show(userId: String, lobby: Lobby, entering: Boolean) {
        _state.update { current ->
            val known = (current as? GameState.Joined)?.takeIf { it.lobby.id == lobby.id }
            when {
                known == null && !entering -> current
                known != null && known.lobby.version > lobby.version -> current
                lobby.players.none { it.id == userId } -> GameState.None(removed = !leaving)
                known != null -> known.copy(lobby = lobby)
                else -> GameState.Joined(lobby, userId)
            }
        }
    }

    private fun updateJoined(gameId: String, change: (GameState.Joined) -> GameState.Joined) {
        _state.update { if (it is GameState.Joined && it.lobby.id == gameId) change(it) else it }
    }

    /** null si la réponse est illisible, par exemple envoyée par un serveur plus récent. */
    private fun parse(lobby: JsonObject): Lobby? = try {
        json.decodeFromJsonElement<LobbyDto>(lobby).toDomain()
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        val NO_PARAMETERS = JsonObject(emptyMap())
        val ERRORS = mapOf(
            "not_found" to GameError.GAME_NOT_FOUND,
            "too_many_attempts" to GameError.TOO_MANY_ATTEMPTS,
            "game_full" to GameError.GAME_FULL,
            "not_in_game" to GameError.NOT_IN_GAME,
            "not_host" to GameError.NOT_HOST,
        )
    }
}
