package io.github.glocus26.planque.data

import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Lobby
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.Signature
import io.github.glocus26.planque.domain.SpecialMission
import io.github.glocus26.planque.domain.Zone
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

@Singleton
class OnlineGameRepository @Inject constructor(
    private val server: GameServer,
    private val networkStatus: NetworkStatus,
    private val clock: ServerClock,
) : GameRepository {

    private val _state = MutableStateFlow<GameState>(GameState.Unknown)
    override val state: StateFlow<GameState> = _state.asStateFlow()

    /** Une demande à la fois : deux appuis rapides ne créent pas deux comptes ni deux parties. */
    private val requests = Mutex()
    private val following = Mutex()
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

    override suspend fun chooseTeam(role: Role): GameError? = request("choose_team") {
        put("p_role", RoleDto.of(role).wire)
    }

    override suspend fun chooseAgent(agent: Agent?): GameError? = request("set_agent") {
        put("p_agent", agent?.wire)
    }

    override suspend fun setProfile(profile: Profile): GameError? = request("set_profile") {
        put("p_avatar", profile.avatar?.name?.lowercase())
        put("p_plus", profile.plus)
    }

    override suspend fun pause(): GameError? = request("pause_game")

    override suspend fun skipHeadStart(): GameError? = request("skip_head_start")

    override suspend fun forceCapture(playerId: String): GameError? = request("force_capture") {
        put("p_player_id", playerId)
    }

    override suspend fun endPause(): GameError? = request("resume_game")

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
        put("p_items", settings.itemCount)
        put("p_missions", settings.missionCount)
    }

    override suspend fun updateZone(zone: Zone): GameError? = request("update_zone") {
        put("p_zone", json.encodeToJsonElement(ZoneDto.of(zone)))
    }

    override suspend fun setSpecialMission(mission: SpecialMission?): GameError? = request("set_special_mission") {
        put("p_lat", mission?.point?.latitude)
        put("p_lng", mission?.point?.longitude)
        put("p_question", mission?.question)
        put("p_answer", mission?.answer)
    }

    override suspend fun playAd(): GameError? = request("play_ad")

    override suspend fun start(places: List<GeoPoint>): GameError? = request("start_game") {
        put("p_places", json.encodeToJsonElement(places.map(PointDto::of)))
    }

    override suspend fun stop(): GameError? = request("stop_game")

    override suspend fun sendSignature(index: Int, position: GeoPoint): GameError? = request("send_signature") {
        put("p_index", index)
        put("p_lat", position.latitude)
        put("p_lng", position.longitude)
    }

    /** L'écran et le service de partie le demandent tous deux : un seul suit, l'autre prend la relève. */
    override suspend fun keepInSync(): Unit = following.withLock {
        _state.map { (it as? GameState.Joined)?.let { joined -> joined.lobby.id to joined.ownId } }
            .distinctUntilChanged()
            .collectLatest { current ->
                if (current != null) follow(gameId = current.first, userId = current.second)
            }
    }

    private suspend fun follow(gameId: String, userId: String) = coroutineScope {
        val reveal = launch { waitForRoles() }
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
                    is GameServerEvent.SignatureRevealed -> parseSignature(event.signature)?.let { signature ->
                        updateJoined(gameId) { it.copy(lobby = it.lobby.reveal(signature)) }
                    }
                    is GameServerEvent.LobbyChanged -> parse(event.lobby, userId)?.let {
                        if (it.hidesRoleOf(userId)) resumeForSure() else show(userId, it, entering = false)
                    }
                }
            }
        } finally {
            reveal.cancel()
            updateJoined(gameId) { it.copy(connected = false, onlineIds = emptySet()) }
        }
    }

    /** Au bout du temps, le serveur dévoile les rôles cachés sans prévenir personne. */
    private suspend fun waitForRoles() =
        _state.map { (it as? GameState.Joined)?.lobby?.rolesShownAt }.distinctUntilChanged().collectLatest { at ->
            if (at == null) return@collectLatest
            delay(at + SERVER_MARGIN - clock.now())
            resumeForSure()
        }

    private suspend fun resumeForSure() {
        while (true) {
            val error = resume()
            if (error != GameError.OFFLINE && error != GameError.SERVER) return
            delay(RETRY_DELAY)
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

    private suspend fun apply(userId: String, response: JsonObject): GameError? {
        val code = response["error"]?.jsonPrimitive?.contentOrNull
        if (code != null) {
            val error = ERRORS[code] ?: GameError.SERVER
            if (error == GameError.NOT_IN_GAME) {
                _state.update { GameState.None(removed = it is GameState.Joined || it == GameState.None(true)) }
            }
            return error
        }
        val lobby = parse(response, userId) ?: return GameError.SERVER
        if (lobby.hidesRoleOf(userId) && OWN_ROLE !in response) {
            return apply(userId, server.call("get_lobby", NO_PARAMETERS))
        }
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

    /** Un message en retard ne remplace pas une révélation plus récente, ni ne survit à la fin de partie. */
    private fun Lobby.reveal(signature: Signature): Lobby {
        val known = signatures.find { it.playerId == signature.playerId }
        val outdated = startedAt == null || (known != null && known.index >= signature.index)
        return if (outdated) this else copy(signatures = signatures.filter { it != known } + signature)
    }

    private fun updateJoined(gameId: String, change: (GameState.Joined) -> GameState.Joined) {
        _state.update { if (it is GameState.Joined && it.lobby.id == gameId) change(it) else it }
    }

    /** null si la réponse est illisible, par exemple envoyée par un serveur plus récent. */
    private fun parse(lobby: JsonObject, userId: String): Lobby? = try {
        val dto = json.decodeFromJsonElement<LobbyDto>(lobby)
        dto.serverTime?.let(clock::observe)
        dto.toDomain().withRole(userId, dto.ownRole?.toDomain())
    } catch (_: IllegalArgumentException) {
        null
    }

    /** En Rôle caché, les messages partagés taisent aussi le rôle de celui qui les lit. */
    private fun Lobby.withRole(userId: String, told: Role?): Lobby {
        if (!hidesRoleOf(userId)) return this
        val known = (_state.value as? GameState.Joined)
            ?.takeIf { it.lobby.id == id && it.lobby.launchedAt == launchedAt }?.self?.role
        return copy(players = players.map { if (it.id == userId) it.copy(role = told ?: known) else it })
    }

    private fun Lobby.hidesRoleOf(userId: String): Boolean = players.any { it.id == userId && it.role == null }

    private fun parseSignature(signature: JsonObject): Signature? = try {
        json.decodeFromJsonElement<SignatureDto>(signature).toDomain()
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        val NO_PARAMETERS = JsonObject(emptyMap())
        const val OWN_ROLE = "own_role"
        const val RETRY_DELAY = 10_000L

        /** Les deux horloges ne sont pas accordées à la milliseconde. */
        const val SERVER_MARGIN = 1_000L
        val ERRORS = mapOf(
            "not_found" to GameError.GAME_NOT_FOUND,
            "too_many_attempts" to GameError.TOO_MANY_ATTEMPTS,
            "game_full" to GameError.GAME_FULL,
            "not_in_game" to GameError.NOT_IN_GAME,
            "not_host" to GameError.NOT_HOST,
            "already_started" to GameError.ALREADY_STARTED,
            "zone_missing" to GameError.ZONE_MISSING,
            "roles_missing" to GameError.ROLES_MISSING,
            "too_few_players" to GameError.TOO_FEW_PLAYERS,
            "not_fugitive" to GameError.NOT_FUGITIVE,
            "places_missing" to GameError.PLACES_MISSING,
        )
    }
}
