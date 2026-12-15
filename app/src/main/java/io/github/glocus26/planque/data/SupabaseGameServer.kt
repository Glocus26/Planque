package io.github.glocus26.planque.data

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class SupabaseGameServer(url: String, publishableKey: String) : GameServer {

    private val client = createSupabaseClient(url, publishableKey) {
        defaultLogLevel = LogLevel.WARNING
        install(Auth)
        install(Postgrest)
        install(Realtime)
    }

    override suspend fun knownUserId(): String? {
        client.auth.awaitInitialization()
        return client.auth.currentSessionOrNull()?.user?.id
    }

    override suspend fun signIn(): String {
        knownUserId()?.let { return it }
        refusalsAsServerErrors { client.auth.signInAnonymously() }
        return checkNotNull(knownUserId()) { "Session absente après la connexion" }
    }

    override suspend fun call(function: String, parameters: JsonObject): JsonObject = refusalsAsServerErrors {
        Json.parseToJsonElement(client.postgrest.rpc(function, parameters).data).jsonObject
    }

    private inline fun <T> refusalsAsServerErrors(request: () -> T): T = try {
        request()
    } catch (e: RestException) {
        throw GameServerException(e)
    } catch (e: SerializationException) {
        throw GameServerException(e)
    }

    override fun events(gameId: String, userId: String): Flow<GameServerEvent> = channelFlow {
        val channel = client.channel("game:$gameId") {
            isPrivate = true
            presence { key = userId }
        }
        // Un joueur peut avoir deux connexions un instant, par exemple après une coupure réseau.
        val presences = mutableMapOf<String, Set<String>>()

        launch {
            channel.broadcastFlow<JsonObject>(LOBBY_EVENT).collect { send(GameServerEvent.LobbyChanged(it)) }
        }
        launch {
            channel.presenceChangeFlow().collect { change ->
                change.leaves.forEach { (id, presence) ->
                    presences[id] = presences[id].orEmpty() - presence.presenceRef
                }
                change.joins.forEach { (id, presence) ->
                    presences[id] = presences[id].orEmpty() + presence.presenceRef
                }
                send(GameServerEvent.Online(presences.filterValues { it.isNotEmpty() }.keys.toSet()))
            }
        }
        launch {
            channel.status.collect { status ->
                val connected = status == RealtimeChannel.Status.SUBSCRIBED
                if (connected) channel.track(JsonObject(emptyMap())) else presences.clear()
                send(GameServerEvent.Connection(connected))
            }
        }
        try {
            channel.subscribe()
            awaitCancellation()
        } finally {
            withContext(NonCancellable) { client.realtime.removeChannel(channel) }
        }
    }

    private companion object {
        const val LOBBY_EVENT = "lobby"
    }
}
