package io.github.glocus26.planque.domain

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Vers où regarde celui qui tient le téléphone, en degrés depuis le nord, dans le sens des aiguilles d'une
 * montre. null si rien ne permet de le dire.
 *
 * [rotation] : matrice 3 × 3 d'Android, du téléphone vers (est, nord, haut). [quarterTurns] : quarts de tour
 * de l'écran (Surface.ROTATION_…).
 */
fun facing(rotation: FloatArray, quarterTurns: Int): Float? {
    val axis = if (quarterTurns % 2 == 0) 1 else 0
    val sign = if (quarterTurns < 2) 1 else -1
    // À plat, c'est le haut de l'écran qui montre la direction ; debout, c'est le dos. Leur somme vaut pour les deux.
    val east = sign * rotation[axis] - rotation[2]
    val north = sign * rotation[3 + axis] - rotation[5]
    if (hypot(east, north) < MIN_LENGTH) return null
    return (Math.toDegrees(atan2(east, north).toDouble()).toFloat() + 360) % 360
}

/** Écart entre deux directions, de 0 à 180°. */
fun turnBetween(a: Float, b: Float): Float = ((a - b) % 360 + 360).rem(360).let { minOf(it, 360 - it) }

private const val MIN_LENGTH = 0.2f
