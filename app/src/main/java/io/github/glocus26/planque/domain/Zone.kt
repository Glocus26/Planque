package io.github.glocus26.planque.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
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

        val areaSquareMeters: Double get() = area(flatten(points))

        /** null si le tracé peut servir de zone. */
        fun problem(): Problem? = when {
            points.size < MIN_POINTS -> Problem.INCOMPLETE
            max(bounds.widthMeters, bounds.heightMeters) > MAX_SPAN_METERS -> Problem.TOO_LARGE
            crossing(flatten(points)) != null -> Problem.CROSSING
            areaSquareMeters < MIN_AREA_SQUARE_METERS -> Problem.TOO_SMALL
            else -> null
        }

        companion object {
            /** Contour d'un tracé fait au doigt, fermé et sans boucle parasite. null pour un simple toucher. */
            fun traced(trace: List<GeoPoint>): Polygon? {
                if (trace.size < MIN_POINTS) return null
                val flat = flatten(trace)
                var tolerance = TRACE_TOLERANCE_METERS
                var outline = simplify(flat, tolerance)
                while (outline.size > MAX_POINTS) {
                    tolerance *= 1.3
                    outline = simplify(flat, tolerance)
                }
                // Le doigt dépasse presque toujours son point de départ : seule la plus grande boucle compte.
                while (true) {
                    val (i, j) = crossing(outline) ?: break
                    val meeting = listOf(meeting(outline[i], outline[i + 1], outline[j], outline[(j + 1) % outline.size]))
                    val inner = meeting + outline.subList(i + 1, j + 1)
                    val outer = outline.subList(0, i + 1) + meeting + outline.subList(j + 1, outline.size)
                    outline = if (area(inner) > area(outer)) inner else outer
                }
                if (outline.size < MIN_POINTS) return null
                return Polygon(outline.map { trace.first().moved(it.y, it.x).rounded() })
            }
        }
    }

    enum class Problem { INCOMPLETE, CROSSING, TOO_SMALL, TOO_LARGE }

    companion object {
        const val MIN_RADIUS_METERS = 100
        const val MAX_RADIUS_METERS = 3000
        const val MIN_POINTS = 3
        const val MAX_POINTS = 40
        const val MAX_SPAN_METERS = 6000.0
        const val MIN_AREA_SQUARE_METERS = 10_000.0
        private const val CIRCLE_SIDES = 72
        private const val TRACE_TOLERANCE_METERS = 2.0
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

private fun area(outline: List<FlatPoint>): Double =
    abs(outline.indices.sumOf { i -> cross(outline[i], outline[(i + 1) % outline.size]) }) / 2

/** Les deux premiers côtés qui se coupent, désignés par leur premier sommet. */
private fun crossing(outline: List<FlatPoint>): Pair<Int, Int>? {
    val count = outline.size
    for (i in 0 until count) {
        for (j in i + 1 until count) {
            // Deux côtés voisins se touchent toujours, par leur sommet commun.
            if (j == i + 1 || (j + 1) % count == i) continue
            if (intersect(outline[i], outline[i + 1], outline[j], outline[(j + 1) % count])) return i to j
        }
    }
    return null
}

/** Où se coupent a → b et c → d. */
private fun meeting(a: FlatPoint, b: FlatPoint, c: FlatPoint, d: FlatPoint): FlatPoint {
    val along = FlatPoint(b.x - a.x, b.y - a.y)
    val other = FlatPoint(d.x - c.x, d.y - c.y)
    val scale = cross(along, other)
    if (scale == 0.0) return c
    val part = cross(FlatPoint(c.x - a.x, c.y - a.y), other) / scale
    return FlatPoint(a.x + part * along.x, a.y + part * along.y)
}

/** Douglas-Peucker : retire les points qui s'écartent de moins de [tolerance] mètres du trait restant. */
private fun simplify(line: List<FlatPoint>, tolerance: Double): List<FlatPoint> {
    if (line.size < 3) return line
    val start = line.first()
    val end = line.last()
    val farthest = (1 until line.lastIndex).maxBy { distance(line[it], start, end) }
    if (distance(line[farthest], start, end) <= tolerance) return listOf(start, end)
    return simplify(line.subList(0, farthest + 1), tolerance) +
        simplify(line.subList(farthest, line.size), tolerance).drop(1)
}

/** Du point au segment a → b, qui peut être réduit à un point. */
private fun distance(point: FlatPoint, a: FlatPoint, b: FlatPoint): Double {
    val x = b.x - a.x
    val y = b.y - a.y
    val length = x * x + y * y
    val part = if (length == 0.0) 0.0 else (((point.x - a.x) * x + (point.y - a.y) * y) / length).coerceIn(0.0, 1.0)
    return hypot(point.x - a.x - part * x, point.y - a.y - part * y)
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

/** À dix centimètres près : une zone est renvoyée à tous à chaque changement du salon. */
private fun GeoPoint.rounded() = GeoPoint(round(latitude * 1e6) / 1e6, round(longitude * 1e6) / 1e6)

/** Direction de [other], en degrés depuis le nord, dans le sens des aiguilles d'une montre. */
fun GeoPoint.bearingTo(other: GeoPoint): Int {
    val east = (other.longitude - longitude) * cos(Math.toRadians(latitude))
    return Math.floorMod(Math.toDegrees(atan2(east, other.latitude - latitude)).roundToInt(), 360)
}

fun GeoPoint.moved(metersNorth: Double, metersEast: Double): GeoPoint = GeoPoint(
    latitude = latitude + metersNorth / METERS_PER_DEGREE,
    longitude = longitude + metersEast / (METERS_PER_DEGREE * cos(Math.toRadians(latitude))),
)
