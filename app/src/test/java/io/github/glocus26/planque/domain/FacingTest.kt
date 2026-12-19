package io.github.glocus26.planque.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FacingTest {

    /** Matrice dont les colonnes disent où pointent la droite, le haut et l'écran du téléphone : est, nord, haut. */
    private fun held(right: List<Int>, top: List<Int>, screen: List<Int>) =
        FloatArray(9) { listOf(right, top, screen)[it % 3][it / 3].toFloat() }

    private val north = listOf(0, 1, 0)
    private val south = listOf(0, -1, 0)
    private val east = listOf(1, 0, 0)
    private val west = listOf(-1, 0, 0)
    private val up = listOf(0, 0, 1)
    private val down = listOf(0, 0, -1)

    @Test
    fun `a phone lying flat looks where its top points`() {
        assertEquals(0f, facing(held(right = east, top = north, screen = up), 0)!!, 0.1f)
        assertEquals(90f, facing(held(right = south, top = east, screen = up), 0)!!, 0.1f)
        assertEquals(270f, facing(held(right = north, top = west, screen = up), 0)!!, 0.1f)
    }

    @Test
    fun `a phone held upright looks where its back points`() {
        assertEquals(0f, facing(held(right = east, top = up, screen = south), 0)!!, 0.1f)
        assertEquals(90f, facing(held(right = south, top = up, screen = west), 0)!!, 0.1f)
    }

    @Test
    fun `turning the screen does not change the direction`() {
        // Couché sur le côté gauche, puis sur le droit, puis à l'envers, toujours face au nord.
        assertEquals(0f, facing(held(right = north, top = west, screen = up), 1)!!, 0.1f)
        assertEquals(0f, facing(held(right = south, top = east, screen = up), 3)!!, 0.1f)
        assertEquals(0f, facing(held(right = west, top = south, screen = up), 2)!!, 0.1f)
        assertEquals(0f, facing(held(right = up, top = west, screen = south), 1)!!, 0.1f)
    }

    @Test
    fun `says nothing when the direction is lost`() {
        // Écran vers le sol, au-dessus de la tête : le haut et le dos se contredisent.
        assertNull(facing(floatArrayOf(1f, 0f, 0f, 0f, 0.7f, 0.7f, 0f, 0.7f, -0.7f), 0))
        assertEquals(180f, facing(held(right = west, top = south, screen = down).also { it[0] = 1f }, 0)!!, 0.1f)
    }

    @Test
    fun `measures the shortest turn`() {
        assertEquals(20f, turnBetween(350f, 10f), 0.01f)
        assertEquals(20f, turnBetween(10f, 350f), 0.01f)
        assertEquals(180f, turnBetween(0f, 180f), 0.01f)
    }
}
