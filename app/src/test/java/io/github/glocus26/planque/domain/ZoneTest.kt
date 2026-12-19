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

    /** Tracé circulaire de [radius] mètres, sur [degrees] degrés. */
    private fun ring(radius: Double, degrees: Int, east: Double = 0.0) = (0..degrees step 2).map {
        val angle = Math.toRadians(it.toDouble())
        at(east + radius * Math.cos(angle), radius * Math.sin(angle))
    }

    @Test
    fun `closes and cleans a hand-drawn trace`() {
        val area = Math.PI * 500 * 500
        // Le doigt s'arrête avant son départ, pile dessus, ou le dépasse.
        for (degrees in listOf(350, 360, 400)) {
            val zone = checkNotNull(Zone.Polygon.traced(ring(500.0, degrees)))
            assertNull(zone.problem())
            assertTrue(zone.points.size <= Zone.MAX_POINTS)
            assertEquals(area, zone.areaSquareMeters, area * 0.03)
        }
    }

    @Test
    fun `keeps the largest loop of a trace`() {
        val zone = checkNotNull(Zone.Polygon.traced(ring(500.0, 360) + ring(80.0, 358, east = 560.0).reversed()))
        assertNull(zone.problem())
        assertEquals(Math.PI * 500 * 500, zone.areaSquareMeters, 30_000.0)
    }

    @Test
    fun `a tap or a straight line is not a zone`() {
        assertNull(Zone.Polygon.traced(listOf(center)))
        assertNull(Zone.Polygon.traced(List(5) { center }))
        assertNull(Zone.Polygon.traced(List(5) { at(it * 100.0, 0.0) }))
    }

    @Test
    fun `measures distances`() {
        assertTrue(center.distanceTo(center) == 0.0)
        assertEquals(500.0, center.distanceTo(at(300.0, 400.0)), 0.5)
    }
}
