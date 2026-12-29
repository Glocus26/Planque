package io.github.glocus26.planque.data

import io.github.glocus26.planque.domain.CaptureCode
import io.github.glocus26.planque.domain.Encounter
import io.github.glocus26.planque.domain.ExtractionZone
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.ItemAnswer
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemKind
import io.github.glocus26.planque.domain.ItemRepository
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.MissionReward
import io.github.glocus26.planque.domain.Pact
import io.github.glocus26.planque.domain.PastPosition
import io.github.glocus26.planque.domain.PositionAnswer
import io.github.glocus26.planque.domain.Power
import io.github.glocus26.planque.domain.Sensor
import io.github.glocus26.planque.domain.TeamItems
import io.github.glocus26.planque.domain.Tracking
import io.github.glocus26.planque.domain.Trap
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.domain.variantFor
import java.io.IOException
import javax.inject.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class OnlineItems @Inject constructor(private val server: GameServer) : ItemRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): ItemAnswer = ask("get_items")

    override suspend fun pick(itemId: String, position: GeoPoint): ItemAnswer = ask("pick_item") {
        put("p_id", itemId)
        putPosition(position)
    }

    override suspend fun use(itemId: String, probeId: String, position: GeoPoint?): ItemAnswer = ask("use_item") {
        put("p_id", itemId)
        put("p_probe", probeId)
        putPosition(position)
    }

    override suspend fun finishMission(missionId: String, position: GeoPoint): ItemAnswer = ask("finish_mission") {
        put("p_id", missionId)
        putPosition(position)
    }

    override suspend fun answerMission(missionId: String, answer: String, position: GeoPoint): ItemAnswer =
        ask("answer_special_mission") {
            put("p_id", missionId)
            put("p_answer", answer)
            putPosition(position)
        }

    override suspend fun failMission(missionId: String): ItemAnswer = ask("fail_mission") { put("p_id", missionId) }

    override suspend fun openPact(): ItemAnswer = ask("open_pact")

    override suspend fun answerPact(accept: Boolean): ItemAnswer = ask("answer_pact") { put("p_accept", accept) }

    override suspend fun startContact(probeId: String, position: GeoPoint): ItemAnswer = ask("start_contact") {
        put("p_probe", probeId)
        putPosition(position)
    }

    override suspend fun capture(code: CaptureCode): ItemAnswer = ask("capture") { put("p_code", code.value) }

    override suspend fun holdZone(zoneId: String, position: GeoPoint): ItemAnswer = ask("hold_zone") {
        put("p_id", zoneId)
        putPosition(position)
    }

    override suspend fun signalPresence(position: GeoPoint): Boolean =
        request("signal_presence") { putPosition(position) } != null

    override suspend fun answerProbe(probeId: String, position: GeoPoint) {
        // Trop tard pour réessayer : la recherche n'attend que quelques secondes.
        request("answer_probe") {
            put("p_id", probeId)
            putPosition(position)
        }
    }

    override suspend fun usePower(
        ultimate: Boolean,
        probeId: String,
        position: GeoPoint,
        bearing: Int?,
    ): ItemAnswer = ask("use_power") {
        put("p_ultimate", ultimate)
        put("p_id", probeId)
        putPosition(position)
        put("p_bearing", bearing)
    }

    override suspend fun reportPosition(position: GeoPoint, trail: List<PastPosition>): PositionAnswer? {
        val response = request("report_position") {
            putPosition(position)
            if (trail.isNotEmpty()) {
                putJsonArray("p_trail") {
                    for (past in trail) {
                        addJsonObject {
                            put("lat", past.point.latitude)
                            put("lng", past.point.longitude)
                            put("minutes", past.minutesAgo)
                        }
                    }
                }
            }
        } ?: return null
        return try {
            json.decodeFromJsonElement<ReportDto>(response).toDomain()
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun JsonObjectBuilder.putPosition(position: GeoPoint?) {
        put("p_lat", position?.latitude)
        put("p_lng", position?.longitude)
    }

    private suspend fun ask(function: String, parameters: JsonObjectBuilder.() -> Unit = {}): ItemAnswer {
        val response = request(function, parameters) ?: return UNREACHABLE
        return try {
            json.decodeFromJsonElement<ItemsDto>(response).toDomain()
        } catch (_: IllegalArgumentException) {
            UNREACHABLE
        }
    }

    private suspend fun request(function: String, parameters: JsonObjectBuilder.() -> Unit): JsonObject? = try {
        server.call(function, buildJsonObject(parameters))
    } catch (_: IOException) {
        null
    } catch (_: GameServerException) {
        null
    } catch (_: NoGameServerException) {
        null
    }

    private companion object {
        val UNREACHABLE = ItemAnswer(items = null, error = ItemError.NETWORK)
    }
}

@Serializable
private data class ItemsDto(
    val voice: Boolean? = null,
    val items: List<ItemDto>? = null,
    val missions: List<MissionDto> = emptyList(),
    val zones: List<ZonePointDto> = emptyList(),
    val contacts: List<EncounterDto> = emptyList(),
    val power: PowerDto? = null,
    val sensors: List<SensorDto> = emptyList(),
    val track: TrackDto? = null,
    val traps: List<TrapDto> = emptyList(),
    @SerialName("hacked_until") val hackedUntil: Long? = null,
    val question: String? = null,
    @SerialName("pact_at") val pactAt: Long? = null,
    val gain: String? = null,
    val cost: String? = null,
    val until: Long? = null,
    val picked: String? = null,
    val gone: String? = null,
    val reward: String? = null,
    val clue: Boolean = false,
    val error: String? = null,
) {
    fun toDomain(): ItemAnswer = ItemAnswer(
        items = if (items == null || voice == null) {
            null
        } else {
            val (owned, onMap) = items.partition { it.mine }
            TeamItems(
                voiceUnlocked = voice,
                onMap = onMap.mapNotNull { it.toDomain() },
                owned = owned.mapNotNull { it.toDomain() },
                missions = missions.mapNotNull { it.toDomain() },
                zones = zones.map { ExtractionZone(it.id, it.center.toDomain(), it.ruledOut) },
                encounters = contacts.map { Encounter(it.playerId, it.expiresAt, it.code?.let(CaptureCode::parse)) },
                power = power?.toDomain(),
                sensors = sensors.mapNotNull { it.toDomain() },
                tracking = track?.toDomain(),
                traps = traps.map { trap -> Trap(trap.id, trap.path.map { it.toDomain() }, trap.ours) },
                hackedUntil = hackedUntil,
                question = question,
                pactAt = pactAt,
            )
        },
        picked = picked?.let(KINDS::get),
        gone = gone?.let(KINDS::get),
        reward = reward?.let(REWARDS::get),
        clue = clue,
        pact = pact(),
        error = when (error) {
            null -> null
            "no_reveal_left" -> ItemError.NO_REVEAL_LEFT
            "already_active" -> ItemError.ALREADY_ACTIVE
            "no_contact" -> ItemError.NO_CONTACT
            "wrong_code" -> ItemError.WRONG_CODE
            "wrong_answer" -> ItemError.WRONG_ANSWER
            "not_ready" -> ItemError.NOT_READY
            "no_trap" -> ItemError.NO_TRAP
            "retreat" -> ItemError.RETREAT
            else -> ItemError.UNAVAILABLE
        },
    )

    /** null aussi pour un pacte que cette version de l'app ne connaît pas. */
    private fun pact(): Pact? {
        return Pact(
            gain = GAINS[gain] ?: return null,
            cost = COSTS[cost] ?: return null,
            until = until ?: return null,
        )
    }
}

@Serializable
private data class ItemDto(val id: String, val kind: String, val mine: Boolean, val center: PointDto) {
    /** null pour un objet que cette version de l'app ne connaît pas. */
    fun toDomain(): Item? = KINDS[kind]?.let { Item(id, it, center.toDomain()) }
}

@Serializable
private data class MissionDto(val id: String, val kind: String, val challenge: String, val center: PointDto) {
    /** null pour une mission que cette version de l'app ne connaît pas. */
    fun toDomain(): Mission? {
        return Mission(
            id = id,
            kind = MISSION_KINDS[kind] ?: return null,
            challenge = CHALLENGES[challenge]?.variantFor(id) ?: return null,
            point = center.toDomain(),
        )
    }
}

@Serializable
private data class ZonePointDto(
    val id: String,
    val center: PointDto,
    @SerialName("ruled_out") val ruledOut: Boolean,
)

@Serializable
private data class EncounterDto(
    @SerialName("player_id") val playerId: String,
    @SerialName("expires_at") val expiresAt: Long,
    val code: String? = null,
)

@Serializable
private data class PowerDto(
    val agent: String,
    @SerialName("ready_at") val readyAt: Long,
    @SerialName("ultimate_used") val ultimateUsed: Boolean,
    @SerialName("ability_until") val abilityUntil: Long? = null,
    @SerialName("ultimate_until") val ultimateUntil: Long? = null,
) {
    /** null pour un agent que cette version de l'app ne connaît pas. */
    fun toDomain(): Power? = agentOf(agent)?.let { Power(it, readyAt, ultimateUsed, abilityUntil, ultimateUntil) }
}

@Serializable
private data class SensorDto(
    val id: String,
    val kind: String,
    val ours: Boolean,
    val center: PointDto,
    val radius: Int,
    val until: Long,
    @SerialName("closes_at") val closesAt: Long? = null,
) {
    /** null pour un pouvoir que cette version de l'app ne connaît pas. */
    fun toDomain(): Sensor? =
        SENSORS[kind]?.let { Sensor(id, Zone.Circle(center.toDomain(), radius), ours, until, closesAt, it) }
}

@Serializable
private data class TrapDto(val id: String, val ours: Boolean, val path: List<PointDto>)

@Serializable
private data class TrackDto(val until: Long, val every: Long, val trail: Boolean = false) {
    fun toDomain() = Tracking(until, every.coerceAtLeast(1_000), trail)
}

@Serializable
private data class ReportDto(val track: TrackDto? = null, val spotted: Boolean = false, val ran: Int? = null) {
    fun toDomain() = PositionAnswer(track?.toDomain(), spotted, ran)
}

private val MISSION_KINDS = mapOf(
    "quiet" to Mission.Kind.QUIET,
    "public" to Mission.Kind.PUBLIC,
    "relay" to Mission.Kind.RELAY,
    "vault" to Mission.Kind.VAULT,
    "patrol" to Mission.Kind.PATROL,
    "special" to Mission.Kind.SPECIAL,
)

private val CHALLENGES = mapOf(
    "sync" to Mission.Challenge.SYNC,
    "sequence" to Mission.Challenge.SEQUENCE,
    "signal" to Mission.Challenge.SIGNAL,
    "defuse" to Mission.Challenge.DEFUSE,
    "safe" to Mission.Challenge.SAFE,
    "alibi" to Mission.Challenge.ALIBI,
    "checkpoint" to Mission.Challenge.CHECKPOINT,
    "question" to Mission.Challenge.QUESTION,
)

private val REWARDS = mapOf(
    "wide" to MissionReward.WIDE_CIRCLE,
    "team_wide" to MissionReward.TEAM_WIDE_CIRCLE,
    "scan" to MissionReward.SCAN,
    "radar" to MissionReward.RADAR,
    "compass" to MissionReward.COMPASS,
    "exit" to MissionReward.EXIT,
    "spot" to MissionReward.SPOT,
)

private val SENSORS = mapOf(
    "sensor" to Sensor.Kind.ALARM,
    "confine" to Sensor.Kind.CONFINEMENT,
    "blast" to Sensor.Kind.BLAST,
    "retreat" to Sensor.Kind.RETREAT,
    "rally" to Sensor.Kind.RALLY,
)

private val GAINS = mapOf(
    "immune" to Pact.Gain.IMMUNITY,
    "ghost" to Pact.Gain.GHOST,
    "recharge" to Pact.Gain.RECHARGE,
    "truce" to Pact.Gain.TRUCE,
    "spot" to Pact.Gain.SPOT,
    "exit" to Pact.Gain.EXIT,
    "talkie" to Pact.Gain.TALKIE,
    "wide" to Pact.Gain.BLUR,
)

private val COSTS = mapOf(
    "tracer" to Pact.Cost.TRACER,
    "slow" to Pact.Cost.SLOW,
    "cap" to Pact.Cost.CAP,
    "snitch" to Pact.Cost.SNITCH,
    "mute" to Pact.Cost.MUTE,
    "bribe" to Pact.Cost.BRIBE,
    "precise" to Pact.Cost.PRECISE,
    "traitor" to Pact.Cost.TRAITOR,
)

private val KINDS = mapOf(
    "talkie" to ItemKind.TALKIE,
    "radar" to ItemKind.RADAR,
    "compass" to ItemKind.COMPASS,
    "jammer" to ItemKind.JAMMER,
    "beacon" to ItemKind.BEACON,
    "camera" to ItemKind.CAMERA,
    "wanted" to ItemKind.WANTED,
    "flare" to ItemKind.FLARE,
    "rally" to ItemKind.RALLY,
)
