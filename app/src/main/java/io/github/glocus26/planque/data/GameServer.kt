package io.github.glocus26.planque.data

import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject

/** Accès brut au serveur. Les méthodes suspendues lèvent une [IOException] si le réseau échoue. */
interface GameServer {

    /** Identifiant du joueur, s'il s'est déjà connecté sur ce téléphone. */
    suspend fun knownUserId(): String?

    /** Identifiant du joueur ; crée un compte anonyme au besoin. */
    suspend fun signIn(): String

    /** @throws GameServerException si le serveur refuse ou ne comprend pas l'appel. */
    suspend fun call(function: String, parameters: JsonObject): JsonObject

    /** Se connecte au canal de la partie tant que le flux est collecté. */
    fun events(gameId: String, userId: String): Flow<GameServerEvent>

    /** Suit le canal d'un camp tant que le flux est collecté. Les positions [outgoing] attendent la connexion. */
    fun team(gameId: String, round: Int, role: String, outgoing: Flow<JsonObject>): Flow<TeamMessage>

    /**
     * Accès au salon vocal du moment : celui de la partie, puis celui du camp une fois lancée.
     * @throws GameServerException si le joueur n'y a pas droit ou si le vocal n'est pas installé.
     */
    suspend fun voiceAccess(): VoiceAccess
}

sealed interface GameServerEvent {
    data class Connection(val connected: Boolean) : GameServerEvent
    data class LobbyChanged(val lobby: JsonObject) : GameServerEvent
    data class SignatureRevealed(val signature: JsonObject) : GameServerEvent
    data class Online(val userIds: Set<String>) : GameServerEvent
}

sealed interface TeamMessage {
    /** Connexion établie ou rétablie. */
    data object Joined : TeamMessage
    data object ItemsChanged : TeamMessage
    data class Position(val content: JsonObject) : TeamMessage
    data class MissionWon(val content: JsonObject) : TeamMessage
    data object Touch : TeamMessage
    data class Extraction(val content: JsonObject) : TeamMessage
    data class Probe(val content: JsonObject) : TeamMessage
    data class Contact(val content: JsonObject) : TeamMessage
    data class Heading(val content: JsonObject) : TeamMessage
    data class Alarm(val content: JsonObject) : TeamMessage
    data class Watched(val content: JsonObject) : TeamMessage
    data class Decoy(val content: JsonObject) : TeamMessage
    data class Radio(val content: JsonObject) : TeamMessage
    data class Flare(val content: JsonObject) : TeamMessage
}

class GameServerException(cause: Throwable) : Exception(cause)

class NoGameServerException : Exception("Aucun serveur configuré")

/** Remplace le serveur quand l'app est compilée sans ses coordonnées. */
object NoGameServer : GameServer {
    override suspend fun knownUserId(): String? = null
    override suspend fun signIn(): String = throw NoGameServerException()
    override suspend fun call(function: String, parameters: JsonObject): JsonObject = throw NoGameServerException()
    override fun events(gameId: String, userId: String): Flow<GameServerEvent> = emptyFlow()
    override fun team(gameId: String, round: Int, role: String, outgoing: Flow<JsonObject>): Flow<TeamMessage> = emptyFlow()
    override suspend fun voiceAccess(): VoiceAccess = throw NoGameServerException()
}
