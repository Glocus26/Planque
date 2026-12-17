package io.github.glocus26.planque.domain

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Animation du tirage au sort des camps. Tout se déduit du temps écoulé depuis l'heure du tirage, donnée par le
 * serveur : les téléphones posés côte à côte montrent la même image et s'arrêtent ensemble.
 */
object TeamDraw {
    const val DURATION = 4_200L

    /** Au-delà, un tirage reçu en retard ne s'anime plus : le salon montre déjà le résultat. */
    const val FRESH = 10_000L

    private const val SWINGS = 4.5
    private const val REACH = 0.44

    /** Part de l'écran prise par les chasseurs, de 0 à 1. Elle oscille de moins en moins loin et de moins en moins vite. */
    fun split(elapsed: Long): Float {
        val left = 1 - progress(elapsed)
        return (0.5 + REACH * left.pow(0.8) * sin(phase(elapsed))).toFloat()
    }

    /** Compte les passages d'un camp à l'autre, pour faire hésiter les joueurs au même rythme. */
    fun flips(elapsed: Long): Int = (phase(elapsed) / PI).toInt()

    private fun phase(elapsed: Long): Double = 2 * PI * SWINGS * (1 - (1 - progress(elapsed)).pow(1.6))

    private fun progress(elapsed: Long): Double = (elapsed.toDouble() / DURATION).coerceIn(0.0, 1.0)
}
