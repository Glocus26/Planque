package io.github.glocus26.planque.domain

/**
 * Déroulé d'une partie lancée. Tout se déduit de l'heure de départ : les téléphones restent d'accord
 * sans échanger de message. Les heures sont celles du serveur, en millisecondes (voir [ServerClock]).
 */
data class Timeline(
    val startedAt: Long,
    val settings: GameSettings,
    /** Victoire avant la fin du temps. */
    val endedAt: Long? = null,
    /** Le temps est arrêté depuis. */
    val pausedAt: Long? = null,
    val launchedAt: Long = startedAt,
) {

    /** Les chasseurs sont lâchés. */
    val releaseAt: Long get() = startedAt + settings.headStartMinutes * MINUTE
    val endAt: Long get() = releaseAt + settings.durationMinutes * MINUTE

    /** Les zones d'extraction ouvrent à la moitié de la chasse. */
    val zonesOpenAt: Long get() = releaseAt + settings.durationMinutes * MINUTE / 2

    /** Ce qui s'ajoute à la carte pendant la chasse, dans l'ordre. Le serveur tait le reste jusque-là. */
    fun stages(role: Role): List<Moment> = buildList {
        val hunt = settings.durationMinutes * MINUTE
        if (settings.missionCount > 0 || settings.specialMission) add(Moment(Stage.MISSIONS, releaseAt + hunt / 6))
        if (settings.mode.hasExtraction) {
            add(Moment(Stage.ZONES, releaseAt + hunt / 3 + if (role == Role.HUNTER) HUNTERS_DELAY else 0))
            add(Moment(Stage.ZONES_OPEN, zonesOpenAt))
            add(Moment(Stage.LAST_ZONE, releaseAt + hunt * 3 / 4))
        }
    }.sortedBy { it.at }

    enum class Stage {
        MISSIONS,

        /** Trois zones d'extraction, encore fermées. Les chasseurs les découvrent plus tard. */
        ZONES,
        ZONES_OPEN,

        /** Les fausses zones disparaissent. */
        LAST_ZONE,
    }

    data class Moment(val stage: Stage, val at: Long)

    /** La dernière révélation précède toujours la fin. */
    val revealCount: Int get() = (settings.durationMinutes - 1) / settings.revealMinutes

    /** La première révélation porte le numéro 1. */
    fun revealAt(index: Int): Long = releaseAt + index * settings.revealMinutes * MINUTE

    /** L'heure du jeu, arrêtée pendant une pause. */
    fun gameTime(now: Long): Long = pausedAt?.let { minOf(it, now) } ?: now

    fun phaseAt(time: Long): Phase {
        val now = gameTime(time)
        if (endedAt != null) return Phase.Over
        if (now < releaseAt) return Phase.HeadStart(releaseAt)
        if (now >= endAt) return Phase.Over
        val reveal = ((now - releaseAt) / (settings.revealMinutes * MINUTE)).toInt().coerceAtMost(revealCount)
        return Phase.Hunt(
            endAt = endAt,
            reveal = reveal,
            nextRevealAt = if (reveal < revealCount) revealAt(reveal + 1) else null,
        )
    }

    /** Une même partie peut être relancée plusieurs fois depuis le salon. */
    fun trackKey(gameId: String): String = "$gameId-$launchedAt"

    sealed interface Phase {
        data class HeadStart(val releaseAt: Long) : Phase

        /** [reveal] : numéro de la dernière révélation, 0 avant la première. */
        data class Hunt(val endAt: Long, val reveal: Int, val nextRevealAt: Long?) : Phase
        data object Over : Phase
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HUNTERS_DELAY = 2 * MINUTE
    }
}
