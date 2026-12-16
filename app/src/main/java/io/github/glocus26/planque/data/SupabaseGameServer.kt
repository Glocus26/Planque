package io.github.glocus26.planque.data

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.broadcast.BroadcastPayload
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.realtime
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

class SupabaseGameServer(url: String, publishableKey: String) : GameServer {

    private val client = createSupabaseClient(url, publishableKey) {
        defaultLogLevel = LogLevel.WARNING
        install(Auth) {
            // Par défaut, la session s'arrête dès que l'app quitte l'écran et toutes les requêtes l'attendent :
            // plus aucune révélation ni aucun objet écran éteint.
            enableLifecycleCallbacks = false
        }
        install(Postgrest)
        install(Functions)
    }
    private val engine = OkHttp.create {
        // Au retour du réseau, un essai parti trop tôt ne doit pas retarder les suivants.
        config { connectTimeout(5.seconds.toJavaDuration()) }
    }
    private val realtime = RealtimeConnection(
        tokens = client.auth.sessionStatus.map { client.auth.currentAccessTokenOrNull() },
        createClient = {
            createSupabaseClient(url, publishableKey) {
                defaultLogLevel = LogLevel.WARNING
                httpEngine = engine
                accessToken = { this@SupabaseGameServer.client.auth.currentAccessTokenOrNull() }
                install(Realtime) {
                    // RealtimeConnection ferme elle-même.
                    disconnectOnNoSubscriptions = false
                    reconnectDelay = 4.seconds
                }
            }
        },
    )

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

    override suspend fun voiceAccess(): VoiceAccess = refusalsAsServerErrors {
        Json.decodeFromString(client.functions.invoke("voice").bodyAsText())
    }

    private inline fun <T> refusalsAsServerErrors(request: () -> T): T = try {
        request()
    } catch (e: RestException) {
        throw GameServerException(e)
    } catch (e: SerializationException) {
        throw GameServerException(e)
    }

    override fun events(gameId: String, userId: String): Flow<GameServerEvent> = channelFlow {
        realtime.use { client ->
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
                channel.broadcastFlow<JsonObject>(SIGNATURE_EVENT).collect { send(GameServerEvent.SignatureRevealed(it)) }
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
    }

    override fun team(
        gameId: String,
        round: Int,
        role: String,
        outgoing: Flow<JsonObject>,
    ): Flow<TeamMessage> = channelFlow {
        realtime.use { client ->
            val channel = client.channel("team:$gameId:$round:$role") { isPrivate = true }
            fun receive(event: String, read: (JsonObject) -> TeamMessage) {
                launch { channel.broadcastFlow<JsonObject>(event).collect { send(read(it)) } }
            }
            receive(POSITION_EVENT, TeamMessage::Position)
            receive(ITEMS_EVENT) { TeamMessage.ItemsChanged }
            receive(MISSION_EVENT, TeamMessage::MissionWon)
            receive(TOUCH_EVENT) { TeamMessage.Touch }
            receive(EXTRACTION_EVENT, TeamMessage::Extraction)
            receive(PROBE_EVENT, TeamMessage::Probe)
            receive(CONTACT_EVENT, TeamMessage::Contact)
            receive(HEADING_EVENT, TeamMessage::Heading)
            receive(ALARM_EVENT, TeamMessage::Alarm)
            receive(WATCHED_EVENT, TeamMessage::Watched)
            receive(DECOY_EVENT, TeamMessage::Decoy)
            receive(RADIO_EVENT, TeamMessage::Radio)
            receive(FLARE_EVENT, TeamMessage::Flare)
            launch {
                channel.status.collect { if (it == RealtimeChannel.Status.SUBSCRIBED) send(TeamMessage.Joined) }
            }
            launch {
                outgoing.collect { message ->
                    channel.status.first { it == RealtimeChannel.Status.SUBSCRIBED }
                    channel.broadcast(POSITION_EVENT, BroadcastPayload.Json(message))
                }
            }
            try {
                channel.subscribe()
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { client.realtime.removeChannel(channel) }
            }
        }
    }

    private companion object {
        const val POSITION_EVENT = "position"
        const val ITEMS_EVENT = "items"
        const val MISSION_EVENT = "mission"
        const val TOUCH_EVENT = "touch"
        const val EXTRACTION_EVENT = "extraction"
        const val PROBE_EVENT = "probe"
        const val CONTACT_EVENT = "contact"
        const val HEADING_EVENT = "heading"
        const val ALARM_EVENT = "alarm"
        const val WATCHED_EVENT = "watched"
        const val DECOY_EVENT = "decoy"
        const val RADIO_EVENT = "radio"
        const val FLARE_EVENT = "flare"
        const val LOBBY_EVENT = "lobby"
        const val SIGNATURE_EVENT = "signature"
    }
}
