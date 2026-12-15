package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.StateFlow

/** La partie du joueur. Chaque action renvoie null si elle a réussi, sinon la raison de l'échec. */
interface GameRepository {
    val state: StateFlow<GameState>

    /** Retrouve la partie en cours après un redémarrage de l'app. */
    suspend fun resume(): GameError?
    suspend fun create(host: Nickname): GameError?
    suspend fun join(code: GameCode, player: Nickname): GameError?
    suspend fun leave(): GameError?
    suspend fun setReady(ready: Boolean): GameError?

    /** Réservé à l'hôte, comme les actions suivantes. */
    suspend fun setRole(playerId: String, role: Role): GameError?
    suspend fun shuffleRoles(): GameError?
    suspend fun kick(playerId: String): GameError?
    suspend fun updateSettings(settings: GameSettings): GameError?
    suspend fun updateZone(zone: Zone): GameError?

    /** Suit la partie en temps réel jusqu'à l'annulation. À lancer tant que l'app est visible. */
    suspend fun keepInSync()

    fun acknowledgeRemoval()
}

sealed interface GameState {
    /** Pas encore vérifié auprès du serveur. */
    data object Unknown : GameState

    /** [removed] : la partie a pris fin ou l'hôte a exclu le joueur. */
    data class None(val removed: Boolean = false) : GameState

    data class Joined(
        val lobby: Lobby,
        val ownId: String,
        val onlineIds: Set<String> = emptySet(),
        val connected: Boolean = false,
    ) : GameState {
        val isHost: Boolean get() = lobby.hostId == ownId
        val self: Player? get() = lobby.players.find { it.id == ownId }
    }
}

enum class GameError {
    OFFLINE,

    /** Le serveur ne répond pas ou a renvoyé une réponse inattendue. */
    SERVER,

    /** Cette version de l'app n'est reliée à aucun serveur de jeu. */
    NO_SERVER,
    GAME_NOT_FOUND,
    TOO_MANY_ATTEMPTS,
    GAME_FULL,
    NOT_IN_GAME,
    NOT_HOST,
}
