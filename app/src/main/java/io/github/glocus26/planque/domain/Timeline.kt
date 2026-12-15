package io.github.glocus26.planque.domain

/**
 * Déroulé d'une partie lancée. Tout se déduit de l'heure de départ : les téléphones restent d'accord
 * sans échanger de message. Les heures sont celles du serveur, en millisecondes (voir [ServerClock]).
 */
data class Timeline(val startedAt: Long, val settings: GameSettings) {

    /** Les chasseurs sont lâchés. */
    val releaseAt: Long get() = startedAt + settings.headStartMinutes * MINUTE
    val endAt: Long get() = releaseAt + settings.durationMinutes * MINUTE

    /** La dernière révélation précède toujours la fin. */
    val revealCount: Int get() = (settings.durationMinutes - 1) / settings.revealMinutes

    /** La première révélation porte le numéro 1. */
    fun revealAt(index: Int): Long = releaseAt + index * settings.revealMinutes * MINUTE

    fun phaseAt(now: Long): Phase {
        if (now < releaseAt) return Phase.HeadStart(releaseAt)
        if (now >= endAt) return Phase.Over
        val reveal = ((now - releaseAt) / (settings.revealMinutes * MINUTE)).toInt().coerceAtMost(revealCount)
        return Phase.Hunt(
            endAt = endAt,
            reveal = reveal,
            nextRevealAt = if (reveal < revealCount) revealAt(reveal + 1) else null,
        )
    }

    sealed interface Phase {
        data class HeadStart(val releaseAt: Long) : Phase

        /** [reveal] : numéro de la dernière révélation, 0 avant la première. */
        data class Hunt(val endAt: Long, val reveal: Int, val nextRevealAt: Long?) : Phase
        data object Over : Phase
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
