package io.github.glocus26.planque.domain

enum class Role { HUNTER, FUGITIVE }

enum class GameMode {
    CLASSIC,
    INFECTED,

    /** Comme [CLASSIC], mais personne ne connaît le camp des autres. */
    HIDDEN,
    ;

    /** Les fugitifs peuvent gagner en tenant une zone. */
    val hasExtraction: Boolean get() = this != INFECTED
}

data class GameSettings(
    val mode: GameMode,
    val durationMinutes: Int,
    val headStartMinutes: Int,
    val revealMinutes: Int,
    /** Objets posés dans la zone ; 0 pour jouer sans. */
    val itemCount: Int = 0,
    val missionCount: Int = 0,
    /** L'hôte a préparé une mission à lui. Elle se règle à part : voir [SpecialMission]. */
    val specialMission: Boolean = false,
)

data class Player(
    val id: String,
    val nickname: String,
    /** null tant que ce camp est un secret. */
    val role: Role?,
    val ready: Boolean,
    /** Heure du serveur. En Infecté, le joueur capturé est devenu chasseur. */
    val capturedAt: Long? = null,
    /** Captures réussies. */
    val catches: Int = 0,
    /** null tant qu'il n'a pas choisi : il sera tiré au sort au lancement. */
    val agent: Agent? = null,
    val profile: Profile = Profile(),
) {
    /** Capturé et hors jeu. */
    val isOut: Boolean get() = capturedAt != null && role == Role.FUGITIVE
}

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
    /** Victoire avant la fin du temps. */
    val endedAt: Long? = null,
    val winner: Role? = null,
    /** Change avec la composition des camps. Chaque tour a son canal d'équipe. */
    val teamRound: Int = 0,
    /** Pause d'urgence en cours, demandée par [pausedBy]. */
    val pausedAt: Long? = null,
    val pausedBy: String? = null,
    /** Le vrai départ : [startedAt] recule à chaque pause. */
    val launchedAt: Long? = null,
) {
    val timeline: Timeline? get() = startedAt?.let { Timeline(it, settings, endedAt, pausedAt, launchedAt ?: it) }

    /** Le camp gagnant, une fois la partie finie. Au bout du temps, il dépend du mode. */
    val result: Role
        get() = winner ?: when (settings.mode) {
            GameMode.CLASSIC, GameMode.HIDDEN -> Role.HUNTER
            GameMode.INFECTED -> Role.FUGITIVE
        }

    /** Pour une partie à rôles cachés en cours : l'heure à laquelle le serveur les dévoilera. */
    val rolesShownAt: Long?
        get() = timeline?.endAt?.takeIf { pausedAt == null && endedAt == null && players.any { it.role == null } }

    /** Endroits à trouver dans la carte avant de lancer. */
    val placesNeeded: Int
        get() = settings.itemCount + settings.missionCount +
            if (settings.mode.hasExtraction) EXTRACTION_ZONES else 0

    private companion object {
        const val EXTRACTION_ZONES = 3
    }
}
