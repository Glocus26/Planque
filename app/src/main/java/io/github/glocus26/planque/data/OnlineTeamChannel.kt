package io.github.glocus26.planque.data

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.TeamChannel
import io.github.glocus26.planque.domain.TeamEvent
import io.github.glocus26.planque.domain.TeamPosition
import io.github.glocus26.planque.domain.Zone
import javax.inject.Inject
import kotlin.math.round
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

class OnlineTeamChannel @Inject constructor(private val server: GameServer) : TeamChannel {

    private val json = Json { ignoreUnknownKeys = true }

    override fun exchange(
        gameId: String,
        round: Int,
        ownId: String,
        role: Role,
        outgoing: Flow<GeoPoint>,
    ): Flow<TeamEvent> =
        server.team(gameId, round, RoleDto.of(role).wire, outgoing.map { encode(ownId, it) }).mapNotNull(::decode)

    private fun encode(ownId: String, point: GeoPoint): JsonObject =
        json.encodeToJsonElement(PositionDto(ownId, shorten(point.latitude), shorten(point.longitude))).jsonObject

    private fun decode(message: TeamMessage): TeamEvent? = try {
        when (message) {
            TeamMessage.Joined -> TeamEvent.Joined
            TeamMessage.ItemsChanged -> TeamEvent.ItemsChanged
            is TeamMessage.Position -> json.decodeFromJsonElement<PositionDto>(message.content).toDomain()
            is TeamMessage.MissionWon ->
                TeamEvent.MissionWon(json.decodeFromJsonElement<MissionWonDto>(message.content).by.toDomain())
            TeamMessage.Touch -> TeamEvent.Touch
            is TeamMessage.Extraction ->
                json.decodeFromJsonElement<ExtractionDto>(message.content).let {
                    TeamEvent.Extraction(it.percent.coerceIn(0, 100), it.contested, it.zoneId)
                }
            is TeamMessage.Probe -> TeamEvent.Probe(json.decodeFromJsonElement<ProbeDto>(message.content).id)
            is TeamMessage.Contact -> json.decodeFromJsonElement<ContactDto>(message.content).toDomain()
            is TeamMessage.Heading ->
                json.decodeFromJsonElement<HeadingDto>(message.content).let { TeamEvent.CompassHeading(it.probe, it.bearing) }
            is TeamMessage.Watched -> TeamEvent.Watched(json.decodeFromJsonElement<WatchedDto>(message.content).probe)
            is TeamMessage.Decoy -> TeamEvent.DecoyFound(json.decodeFromJsonElement<DecoyDto>(message.content).playerId)
            is TeamMessage.Radio -> json.decodeFromJsonElement<RadioDto>(message.content)
                .let { TeamEvent.Identified(it.probe, it.playerId, it.ally) }
            is TeamMessage.Flare -> json.decodeFromJsonElement<FlareDto>(message.content)
                .let { TeamEvent.Lit(it.playerId, it.role.toDomain(), Zone.Circle(it.center.toDomain(), it.radius)) }
            is TeamMessage.Alarm -> TeamEvent.Alarm(json.decodeFromJsonElement<AlarmDto>(message.content).sensor)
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
) {
    /** Vient du téléphone d'un joueur, pas du serveur : à vérifier. */
    fun toDomain(): TeamPosition? =
        if (latitude in -90.0..90.0 && longitude in -180.0..180.0) {
            TeamPosition(playerId, GeoPoint(latitude, longitude))
        } else {
            null
        }
}

@Serializable
private data class MissionWonDto(@SerialName("won_by") val by: RoleDto)

@Serializable
private data class ExtractionDto(
    val percent: Int,
    val contested: Boolean,
    @SerialName("zone_id") val zoneId: String? = null,
)

@Serializable
private data class ProbeDto(val id: String)

@Serializable
private data class ContactDto(
    val center: PointDto,
    val radius: Int,
    @SerialName("player_id") val playerId: String? = null,
    @SerialName("minutes_ago") val minutesAgo: Int? = null,
) {
    fun toDomain(): TeamEvent.RadarContact? =
        if (center.latitude in -90.0..90.0 && center.longitude in -180.0..180.0 && radius in 1..1000) {
            TeamEvent.RadarContact(Zone.Circle(center.toDomain(), radius), playerId, minutesAgo)
        } else {
            null
        }
}

@Serializable
private data class HeadingDto(val probe: String, val bearing: Int)

@Serializable
private data class WatchedDto(val probe: String)

@Serializable
private data class DecoyDto(@SerialName("player_id") val playerId: String)

@Serializable
private data class RadioDto(val probe: String, @SerialName("player_id") val playerId: String, val ally: Boolean)

@Serializable
private data class FlareDto(
    @SerialName("player_id") val playerId: String,
    val role: RoleDto,
    val center: PointDto,
    val radius: Int,
)

@Serializable
private data class AlarmDto(val sensor: String)
