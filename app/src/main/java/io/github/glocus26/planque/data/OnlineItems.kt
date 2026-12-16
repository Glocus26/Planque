package io.github.glocus26.planque.data

import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.ItemAnswer
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemKind
import io.github.glocus26.planque.domain.ItemRepository
import io.github.glocus26.planque.domain.TeamItems
import java.io.IOException
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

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

    override suspend fun answerProbe(probeId: String, position: GeoPoint) {
        // Trop tard pour réessayer : la recherche n'attend que quelques secondes.
        request("answer_probe") {
            put("p_id", probeId)
            putPosition(position)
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
    val picked: String? = null,
    val gone: String? = null,
    val error: String? = null,
) {
    fun toDomain(): ItemAnswer = ItemAnswer(
        items = if (items == null || voice == null) {
            null
        } else {
            val (owned, onMap) = items.partition { it.mine }
            TeamItems(voice, onMap.mapNotNull { it.toDomain() }, owned.mapNotNull { it.toDomain() })
        },
        picked = picked?.let(KINDS::get),
        gone = gone?.let(KINDS::get),
        error = when (error) {
            null -> null
            "no_reveal_left" -> ItemError.NO_REVEAL_LEFT
            "already_active" -> ItemError.ALREADY_ACTIVE
            else -> ItemError.UNAVAILABLE
        },
    )
}

@Serializable
private data class ItemDto(val id: String, val kind: String, val mine: Boolean, val center: PointDto) {
    /** null pour un objet que cette version de l'app ne connaît pas. */
    fun toDomain(): Item? = KINDS[kind]?.let { Item(id, it, center.toDomain()) }
}

private val KINDS = mapOf(
    "talkie" to ItemKind.TALKIE,
    "radar" to ItemKind.RADAR,
    "compass" to ItemKind.COMPASS,
    "jammer" to ItemKind.JAMMER,
    "beacon" to ItemKind.BEACON,
)
