package io.github.glocus26.planque.data

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.TeamPosition
import io.github.glocus26.planque.domain.TeamPositions
import kotlin.math.round

class OnlineTeamPositions @Inject constructor(private val server: GameServer) : TeamPositions {

    private val json = Json { ignoreUnknownKeys = true }

    override fun exchange(gameId: String, ownId: String, role: Role, outgoing: Flow<GeoPoint>): Flow<TeamPosition> =
        server.team(gameId, RoleDto.of(role).wire, outgoing.map { encode(ownId, it) }).mapNotNull(::decode)

    private fun encode(ownId: String, point: GeoPoint): JsonObject =
        json.encodeToJsonElement(PositionDto(ownId, shorten(point.latitude), shorten(point.longitude))).jsonObject

    private fun decode(message: JsonObject): TeamPosition? = try {
        val position = json.decodeFromJsonElement<PositionDto>(message)
        if (position.latitude in -90.0..90.0 && position.longitude in -180.0..180.0) {
            TeamPosition(position.playerId, GeoPoint(position.latitude, position.longitude))
        } else {
            null
        }
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Cinq décimales : un mètre près, plus fin que le GPS. */
    private fun shorten(degrees: Double): Double = round(degrees * 100_000) / 100_000
}

@Serializable
private data class PositionDto(
    @SerialName("id") val playerId: String,
    @SerialName("lat") val latitude: Double,
    @SerialName("lng") val longitude: Double,
)
