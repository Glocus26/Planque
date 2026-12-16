package io.github.glocus26.planque.data.map

import io.github.glocus26.planque.domain.GeoBounds
import io.github.glocus26.planque.domain.GeoPoint
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.sinh
import kotlin.math.tan

/** Case du découpage standard des cartes web : le monde tient en 2^zoom × 2^zoom cases. */
data class TileId(val zoom: Int, val x: Int, val y: Int) {

    /** Point de la tuile, de 0 à 1 depuis son coin nord-ouest. */
    fun locate(right: Double, down: Double): GeoPoint {
        val count = 1 shl zoom
        return GeoPoint(
            latitude = Math.toDegrees(atan(sinh(PI * (1 - 2 * (y + down) / count)))),
            longitude = (x + right) / count * 360 - 180,
        )
    }

    companion object {
        /** En dessous, la carte montre toute une région : inutile en jeu. */
        private const val MIN_ZOOM = 10

        /** Le plus grand niveau du serveur ; au-delà, la carte agrandit ces tuiles. */
        private const val MAX_ZOOM = 14

        /** Les abords de la zone restent visibles. */
        private const val MARGIN = 0.15

        private val TILE_PATH = Regex("""/planet/[^/]+/(\d{1,2})/(\d{1,8})/(\d{1,8})\.pbf""")

        fun covering(bounds: GeoBounds): List<TileId> {
            val latitudeMargin = (bounds.north - bounds.south) * MARGIN
            val longitudeMargin = (bounds.east - bounds.west) * MARGIN
            return (MIN_ZOOM..MAX_ZOOM).flatMap { zoom ->
                val columns = column(bounds.west - longitudeMargin, zoom)..column(bounds.east + longitudeMargin, zoom)
                val rows = row(bounds.north + latitudeMargin, zoom)..row(bounds.south - latitudeMargin, zoom)
                columns.flatMap { x -> rows.map { y -> TileId(zoom, x, y) } }
            }
        }

        /** null si l'adresse n'est pas celle d'une tuile. La version des données est ignorée. */
        fun fromPath(path: String): TileId? {
            val (zoom, x, y) = TILE_PATH.matchEntire(path)?.destructured ?: return null
            return TileId(zoom.toInt(), x.toInt(), y.toInt())
        }

        private fun column(longitude: Double, zoom: Int): Int =
            floor((longitude + 180) / 360 * (1 shl zoom)).toInt().coerceIn(0, (1 shl zoom) - 1)

        private fun row(latitude: Double, zoom: Int): Int {
            val mercator = asinh(tan(Math.toRadians(latitude)))
            return floor((1 - mercator / PI) / 2 * (1 shl zoom)).toInt().coerceIn(0, (1 shl zoom) - 1)
        }
    }
}
