package io.github.glocus26.planque.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Zone

/** Zone telle que le serveur l'envoie et l'attend (voir supabase/migrations). */
@Serializable
sealed interface ZoneDto {
    fun toDomain(): Zone

    @Serializable
    @SerialName("circle")
    data class Circle(val center: PointDto, val radius: Int) : ZoneDto {
        override fun toDomain() = Zone.Circle(center.toDomain(), radius)
    }

    @Serializable
    @SerialName("polygon")
    data class Polygon(val points: List<PointDto>) : ZoneDto {
        override fun toDomain() = Zone.Polygon(points.map { it.toDomain() })
    }

    companion object {
        fun of(zone: Zone): ZoneDto = when (zone) {
            is Zone.Circle -> Circle(PointDto.of(zone.center), zone.radiusMeters)
            is Zone.Polygon -> Polygon(zone.points.map(PointDto::of))
        }
    }
}

@Serializable
data class PointDto(
    @SerialName("lat") val latitude: Double,
    @SerialName("lng") val longitude: Double,
) {
    fun toDomain() = GeoPoint(latitude, longitude)

    companion object {
        fun of(point: GeoPoint) = PointDto(point.latitude, point.longitude)
    }
}
