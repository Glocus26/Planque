package io.github.glocus26.planque.data.map

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.ItemPlaces
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.domain.distanceTo
import java.io.IOException
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Choisit les endroits le long des chemins et des petites rues de la carte gardée sur le téléphone.
 * Ni service supplémentaire, ni zone de jeu envoyée à qui que ce soit, et pas d'objet dans un jardin
 * ou une rivière.
 */
class StreetPlaces(
    private val store: TileStore,
    private val dispatcher: CoroutineDispatcher,
    private val random: Random = Random.Default,
) : ItemPlaces {

    override suspend fun find(zone: Zone, count: Int): List<GeoPoint> = withContext(dispatcher) {
        val tiles = TileId.covering(zone.bounds).let { all ->
            val finest = all.maxOf { it.zoom }
            all.filter { it.zoom == finest }
        }
        val candidates = tiles.flatMap(::walkable).filter { it in zone }
        spread(candidates, count, zone)
    }

    private fun walkable(tile: TileId): List<GeoPoint> {
        val lines = try {
            VectorTile(store.read(tile) ?: return emptyList()).lines(STREETS)
        } catch (_: IOException) {
            return emptyList()
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        return lines.filter(::isSafeOnFoot).flatMap { line -> pointsAlong(line.points) }
            // Les tuiles débordent sur leurs voisines.
            .filter { it.x in 0.0..1.0 && it.y in 0.0..1.0 }
            .map { tile.locate(it.x, it.y) }
    }

    private fun isSafeOnFoot(line: VectorTile.Line): Boolean =
        line.tags["class"] in WALKABLE &&
            line.tags["brunnel"] != "tunnel" &&
            line.tags["indoor"] != "1" &&
            line.tags["access"] != "no"

    /** Les sommets et des points intermédiaires : une longue rue droite n'a que deux sommets. */
    private fun pointsAlong(points: List<VectorTile.Position>): List<VectorTile.Position> =
        points.take(1) + points.zipWithNext().flatMap { (a, b) ->
            val steps = (hypot(b.x - a.x, b.y - a.y) / STEP).toInt() + 1
            (1..steps).map { i ->
                val share = i.toDouble() / steps
                VectorTile.Position(a.x + (b.x - a.x) * share, a.y + (b.y - a.y) * share)
            }
        }

    /** Part d'un grand écart entre les points, et le réduit tant qu'il n'y en a pas assez. */
    private fun spread(candidates: List<GeoPoint>, count: Int, zone: Zone): List<GeoPoint> {
        val shuffled = candidates.shuffled(random)
        var spacing = sqrt(zone.bounds.widthMeters * zone.bounds.heightMeters / maxOf(count, 1))
        while (true) {
            spacing = maxOf(spacing, MIN_SPACING_METERS)
            val chosen = buildList<GeoPoint> {
                for (candidate in shuffled) {
                    if (size == count) break
                    if (none { it.distanceTo(candidate) < spacing }) add(candidate)
                }
            }
            if (chosen.size == count || spacing == MIN_SPACING_METERS) return chosen
            spacing *= 0.8
        }
    }

    private companion object {
        const val STREETS = "transportation"

        /** Sans les grands axes, ni les voies de service, souvent privées. */
        val WALKABLE = setOf("path", "pedestrian", "minor", "track")

        /** Environ 10 m sous nos latitudes. */
        const val STEP = 1.0 / 160
        const val MIN_SPACING_METERS = 30.0
    }
}
