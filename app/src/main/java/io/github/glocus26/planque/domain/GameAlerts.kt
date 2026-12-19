package io.github.glocus26.planque.domain

/** Moments que le joueur doit sentir sans regarder son téléphone. */
interface GameAlerts {
    fun huntersReleased()
    fun revealed()
    fun leftZone()

    /** La localisation vient d'être coupée : la partie est bloquée. */
    fun locationLost()
    fun itemPicked()
    fun missionNearby()

    /** Du nouveau sur la carte : missions ou zones d'extraction. */
    fun stageReached()

    /** Le QG propose un pacte, pour peu de temps. */
    fun pactOffered()

    /** Un fugitif est à portée : une capture est possible. */
    fun contact()

    /** Un chasseur est à portée : le fugitif n'a plus le droit de courir. */
    fun mustWalk()

    /** Une alarme de son camp sonne, ou un confinement se referme. */
    fun alarm()

    /** Le joueur vient d'être repéré par un pouvoir. */
    fun spotted()
    fun captured()

    /** Pause d'urgence, puis reprise. */
    fun paused()
    fun resumed()
    fun gameOver()
}
