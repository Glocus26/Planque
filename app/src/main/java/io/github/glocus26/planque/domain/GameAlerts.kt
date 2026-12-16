package io.github.glocus26.planque.domain

/** Moments que le joueur doit sentir sans regarder son téléphone. */
interface GameAlerts {
    fun huntersReleased()
    fun revealed()
    fun leftZone()
    fun itemPicked()
    fun missionNearby()
    fun gameOver()
}
