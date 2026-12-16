package io.github.glocus26.planque.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class GeoPoint(val latitude: Double, val longitude: Double)

data class GeoBounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    val widthMeters: Double get() = (east - west) * METERS_PER_DEGREE * cos(Math.toRadians((south + north) / 2))
    val heightMeters: Double get() = (north - south) * METERS_PER_DEGREE
}

/** Zone de jeu. Assez petite pour que la courbure de la Terre ne compte pas. */
sealed interface Zone {

    /** Contour, sans répéter le premier point à la fin. */
    val outline: List<GeoPoint>

    val bounds: GeoBounds
        get() = GeoBounds(
            south = outline.minOf { it.latitude },
            west = outline.minOf { it.longitude },
            north = outline.maxOf { it.latitude },
            east = outline.maxOf { it.longitude },
        )

    operator fun contains(point: GeoPoint): Boolean

    data class Circle(val center: GeoPoint, val radiusMeters: Int) : Zone {
        override fun contains(point: GeoPoint): Boolean = center.distanceTo(point) <= radiusMeters

        override val outline: List<GeoPoint>
            get() {
                val latitudeRadius = radiusMeters / METERS_PER_DEGREE
                val longitudeRadius = latitudeRadius / cos(Math.toRadians(center.latitude))
                return List(CIRCLE_SIDES) { i ->
                    val angle = 2 * PI * i / CIRCLE_SIDES
                    GeoPoint(
                        latitude = center.latitude + latitudeRadius * cos(angle),
                        longitude = center.longitude + longitudeRadius * sin(angle),
                    )
                }
            }
    }

    data class Polygon(val points: List<GeoPoint>) : Zone {
        override val outline: List<GeoPoint> get() = points

        /** Une demi-droite partant d'un point intérieur coupe le contour un nombre impair de fois. */
        override fun contains(point: GeoPoint): Boolean {
            val flat = flatten(listOf(point) + points)
            val (x, y) = flat.first().let { it.x to it.y }
            val corners = flat.drop(1)
            return corners.indices.count { i ->
                val a = corners[i]
                val b = corners[(i + 1) % corners.size]
                (a.y > y) != (b.y > y) && x < a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y)
            } % 2 == 1
        }

        val areaSquareMeters: Double
            get() {
                val flat = flatten(points)
                return abs(flat.indices.sumOf { i -> cross(flat[i], flat[(i + 1) % flat.size]) }) / 2
            }

        /** null si le tracé peut servir de zone. */
        fun problem(): Problem? = when {
            points.size < MIN_POINTS -> Problem.INCOMPLETE
            max(bounds.widthMeters, bounds.heightMeters) > MAX_SPAN_METERS -> Problem.TOO_LARGE
            crossesItself() -> Problem.CROSSING
            areaSquareMeters < MIN_AREA_SQUARE_METERS -> Problem.TOO_SMALL
            else -> null
        }

        private fun crossesItself(): Boolean {
            val flat = flatten(points)
            val count = flat.size
            for (i in 0 until count) {
                for (j in i + 1 until count) {
                    // Deux côtés voisins se touchent toujours, par leur sommet commun.
                    if (j == i + 1 || (j + 1) % count == i) continue
                    if (intersect(flat[i], flat[i + 1], flat[j], flat[(j + 1) % count])) return true
                }
            }
            return false
        }
    }

    enum class Problem { INCOMPLETE, CROSSING, TOO_SMALL, TOO_LARGE }

    companion object {
        const val MIN_RADIUS_METERS = 100
        const val MAX_RADIUS_METERS = 3000
        const val MIN_POINTS = 3
        const val MAX_POINTS = 20
        const val MAX_SPAN_METERS = 6000.0
        const val MIN_AREA_SQUARE_METERS = 10_000.0
        private const val CIRCLE_SIDES = 72
    }
}

private const val METERS_PER_DEGREE = 111_320.0

private class FlatPoint(val x: Double, val y: Double)

/** Coordonnées en mètres autour du premier point. */
private fun flatten(points: List<GeoPoint>): List<FlatPoint> {
    val origin = points.first()
    val longitudeScale = METERS_PER_DEGREE * cos(Math.toRadians(origin.latitude))
    return points.map {
        FlatPoint((it.longitude - origin.longitude) * longitudeScale, (it.latitude - origin.latitude) * METERS_PER_DEGREE)
    }
}

private fun cross(a: FlatPoint, b: FlatPoint): Double = a.x * b.y - a.y * b.x

/** Positif si a → b → c tourne à gauche, négatif à droite, nul si les points sont alignés. */
private fun turn(a: FlatPoint, b: FlatPoint, c: FlatPoint): Double =
    (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)

private fun intersect(a: FlatPoint, b: FlatPoint, c: FlatPoint, d: FlatPoint): Boolean {
    val overlapping = max(a.x, b.x) >= min(c.x, d.x) && max(c.x, d.x) >= min(a.x, b.x) &&
        max(a.y, b.y) >= min(c.y, d.y) && max(c.y, d.y) >= min(a.y, b.y)
    return overlapping && turn(a, b, c) * turn(a, b, d) <= 0 && turn(c, d, a) * turn(c, d, b) <= 0
}

fun GeoPoint.distanceTo(other: GeoPoint): Double {
    val flat = flatten(listOf(this, other)).last()
    return hypot(flat.x, flat.y)
}

/** Direction de [other], en degrés depuis le nord, dans le sens des aiguilles d'une montre. */
fun GeoPoint.bearingTo(other: GeoPoint): Int {
    val east = (other.longitude - longitude) * cos(Math.toRadians(latitude))
    return Math.floorMod(Math.toDegrees(atan2(east, other.latitude - latitude)).roundToInt(), 360)
}

fun GeoPoint.moved(metersNorth: Double, metersEast: Double): GeoPoint = GeoPoint(
    latitude = latitude + metersNorth / METERS_PER_DEGREE,
    longitude = longitude + metersEast / (METERS_PER_DEGREE * cos(Math.toRadians(latitude))),
)
