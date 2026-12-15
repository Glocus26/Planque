package io.github.glocus26.planque.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoneTest {

    private val center = GeoPoint(48.85, 2.35)

    /** Point à tant de mètres à l'est et au nord du centre. */
    private fun at(east: Double, north: Double) = GeoPoint(
        latitude = center.latitude + north / 111_320,
        longitude = center.longitude + east / (111_320 * Math.cos(Math.toRadians(center.latitude))),
    )

    private fun polygon(vararg points: Pair<Number, Number>) =
        Zone.Polygon(points.map { (east, north) -> at(east.toDouble(), north.toDouble()) })

    @Test
    fun `a circle outline stays at its radius`() {
        val circle = Zone.Circle(center, 500)
        circle.outline.forEach { assertEquals(500.0, center.distanceTo(it), 2.0) }
        assertEquals(1000.0, circle.bounds.widthMeters, 2.0)
        assertEquals(1000.0, circle.bounds.heightMeters, 2.0)
    }

    @Test
    fun `measures a square whatever its direction`() {
        val square = polygon(0 to 0, 1000 to 0, 1000 to 1000, 0 to 1000)
        assertEquals(1_000_000.0, square.areaSquareMeters, 500.0)
        assertEquals(1_000_000.0, Zone.Polygon(square.points.reversed()).areaSquareMeters, 500.0)
        assertNull(square.problem())
    }

    @Test
    fun `accepts a hollow shape`() {
        assertNull(polygon(0 to 0, 1000 to 0, 1000 to 1000, 500 to 200, 0 to 1000).problem())
    }

    @Test
    fun `explains why an outline cannot be used`() {
        assertEquals(Zone.Problem.INCOMPLETE, polygon(0 to 0, 500 to 0).problem())
        assertEquals(Zone.Problem.CROSSING, polygon(0 to 0, 1000 to 1000, 1000 to 0, 0 to 1000).problem())
        assertEquals(Zone.Problem.TOO_SMALL, polygon(0 to 0, 50 to 0, 50 to 50, 0 to 50).problem())
        assertEquals(Zone.Problem.TOO_LARGE, polygon(0 to 0, 7000 to 0, 0 to 500).problem())
    }

    @Test
    fun `measures distances`() {
        assertTrue(center.distanceTo(center) == 0.0)
        assertEquals(500.0, center.distanceTo(at(300.0, 400.0)), 0.5)
    }
}
