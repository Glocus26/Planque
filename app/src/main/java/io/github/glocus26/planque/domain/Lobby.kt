package io.github.glocus26.planque.domain

enum class Role { HUNTER, FUGITIVE }

enum class GameMode { CLASSIC, INFECTED }

data class GameSettings(
    val mode: GameMode,
    val durationMinutes: Int,
    val headStartMinutes: Int,
    val revealMinutes: Int,
)

data class Player(
    val id: String,
    val nickname: String,
    val role: Role,
    val ready: Boolean,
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
)
