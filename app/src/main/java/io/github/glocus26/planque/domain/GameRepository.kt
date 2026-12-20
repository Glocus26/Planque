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

    /** En mode Classique, avant le lancement. */
    suspend fun chooseTeam(role: Role): GameError?

    /** null pour s'en remettre au hasard. */
    suspend fun chooseAgent(agent: Agent?): GameError?
    suspend fun setProfile(profile: Profile): GameError?

    /** Arrête le temps pour tout le monde. Ouvert à tous les joueurs. */
    suspend fun pause(): GameError?

    /** Réservé à l'hôte et à celui qui a demandé la pause. */
    suspend fun endPause(): GameError?

    /** Réservé à l'hôte, comme les actions suivantes. */
    suspend fun setRole(playerId: String, role: Role): GameError?

    /** Tire les camps au sort, ou le seul premier infecté en mode Infecté. */
    suspend fun shuffleRoles(): GameError?
    suspend fun kick(playerId: String): GameError?
    suspend fun updateSettings(settings: GameSettings): GameError?
    suspend fun updateZone(zone: Zone): GameError?

    /** null pour la retirer. */
    suspend fun setSpecialMission(mission: SpecialMission?): GameError?

    /** Fait commencer la pub sur tous les téléphones. Voir [AdBreak]. */
    suspend fun playAd(): GameError?

    /** [places] : endroits où le serveur peut poser les objets, au moins autant que les réglages en demandent. */
    suspend fun start(places: List<GeoPoint>): GameError?

    /** Lâche les chasseurs sans attendre la fin de l'avance. */
    suspend fun skipHeadStart(): GameError?

    /** En cas de triche, en Classique : capture ce fugitif sans contact ni code. */
    suspend fun forceCapture(playerId: String): GameError?

    /** Ramène tout le monde au salon. */
    suspend fun stop(): GameError?

    /** Pour un fugitif, ou pour tous en Rôle caché, à l'heure de la révélation [index]. Le serveur brouille [position] avant de la montrer. */
    suspend fun sendSignature(index: Int, position: GeoPoint): GameError?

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

        /** Ceux que l'hôte peut déclarer capturés, en Classique seulement. */
        val suspects: List<Player>
            get() = lobby.players.filter {
                lobby.settings.mode == GameMode.CLASSIC &&
                    it.id != ownId && it.role == Role.FUGITIVE && it.capturedAt == null
            }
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
    ALREADY_STARTED,
    ZONE_MISSING,

    /** En mode Classique, un joueur n'a pas encore de camp. */
    TEAM_MISSING,

    /** Il faut au moins un chasseur et un fugitif. */
    ROLES_MISSING,

    /** Le mode Rôle caché en demande au moins trois. */
    TOO_FEW_PLAYERS,

    /** Ce joueur est un chasseur, ou déjà capturé. */
    NOT_FUGITIVE,

    /** Pas assez d'endroits où poser les objets : carte absente, ou zone sans rues. */
    PLACES_MISSING,
}
