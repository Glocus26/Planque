package io.github.glocus26.planque.data

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Fabrique les sons de talkie : un souffle filtré, suivi d'un « bip » à la fin d'une prise de parole. */
object RadioNoise {
    const val SAMPLE_RATE = 22_050

    fun opening(): ShortArray = hiss(millis = 110)

    fun closing(): ShortArray = hiss(millis = 90) + beep(millis = 70)

    private fun hiss(millis: Int): ShortArray {
        // Toujours le même son, d'une partie à l'autre.
        val random = Random(seed = 7)
        var low = 0.0
        var high = 0.0
        return samples(millis) { _ ->
            // La bande étroite d'un haut-parleur de radio : deux filtres du premier ordre.
            low += 0.55 * (random.nextDouble(-1.0, 1.0) - low)
            high += 0.12 * (low - high)
            0.6 * (low - high)
        }
    }

    private fun beep(millis: Int): ShortArray = samples(millis) { time -> 0.22 * sin(2 * PI * 1_150 * time) }

    private inline fun samples(millis: Int, wave: (time: Double) -> Double): ShortArray {
        val count = SAMPLE_RATE * millis / 1000
        return ShortArray(count) { index ->
            // Bords adoucis : une coupure nette claquerait dans le haut-parleur.
            val edge = minOf(index, count - 1 - index) / (SAMPLE_RATE * EDGE_SECONDS)
            val volume = 1 - exp(-3 * edge)
            (wave(index.toDouble() / SAMPLE_RATE) * volume).coerceIn(-1.0, 1.0).let { (it * Short.MAX_VALUE).toInt().toShort() }
        }
    }

    private const val EDGE_SECONDS = 0.006
}
