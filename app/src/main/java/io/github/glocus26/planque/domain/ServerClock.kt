package io.github.glocus26.planque.domain

/**
 * Heure du serveur. Celle du téléphone peut être fausse ou changer en pleine partie : on se cale sur
 * [elapsed], le temps écoulé depuis l'allumage, qui ne recule jamais.
 */
class ServerClock(private val elapsed: () -> Long, private val fallback: () -> Long) {

    @Volatile
    private var offset: Long? = null

    /** À appeler dès la réception. Le trajet retarde l'heure reçue : la moins en retard est la plus juste. */
    @Synchronized
    fun observe(serverTime: Long) {
        val measured = serverTime - elapsed()
        offset = maxOf(offset ?: measured, measured)
    }

    fun now(): Long = offset?.let { elapsed() + it } ?: fallback()
}
