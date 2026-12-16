package io.github.glocus26.planque.domain

enum class Role { HUNTER, FUGITIVE }

enum class GameMode { CLASSIC, INFECTED }

data class GameSettings(
    val mode: GameMode,
    val durationMinutes: Int,
    val headStartMinutes: Int,
    val revealMinutes: Int,
    /** Objets posés dans la zone ; 0 pour jouer sans. */
    val itemCount: Int = 0,
    val missionCount: Int = 0,
)

data class Player(
    val id: String,
    val nickname: String,
    val role: Role,
    val ready: Boolean,
)

/** Cercle qui contient un fugitif au moment de la révélation [index]. Le serveur ne donne rien de plus précis. */
data class Signature(
    val playerId: String,
    val index: Int,
    val center: GeoPoint,
    val radiusMeters: Int,
)

data class Lobby(
    val id: String,
    val code: GameCode,
    val hostId: String,
    /** Augmente à chaque changement côté serveur. */
    val version: Long,
    val settings: GameSettings,
    /** null tant que l'hôte ne l'a pas choisie. */
    val zone: Zone?,
    /** Dans l'ordre d'arrivée. */
    val players: List<Player>,
    /** Heure du serveur, en millisecondes ; null tant que la partie n'est pas lancée. */
    val startedAt: Long? = null,
    /** La dernière révélation de chaque fugitif. */
    val signatures: List<Signature> = emptyList(),
) {
    val timeline: Timeline? get() = startedAt?.let { Timeline(it, settings) }
}
