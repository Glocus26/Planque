package io.github.glocus26.planque.domain

/** Moments que le joueur doit sentir sans regarder son téléphone. */
interface GameAlerts {
    fun huntersReleased()
    fun revealed()
    fun leftZone()
    fun itemPicked()
    fun missionNearby()

    /** Un adversaire est à portée : une capture est possible. */
    fun contact()
    fun captured()
    fun gameOver()
}
