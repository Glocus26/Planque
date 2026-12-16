package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.Flow

/** Canal d'un camp : positions échangées entre équipiers, et messages du serveur pour ce camp seul. */
fun interface TeamChannel {

    /** Envoie [outgoing] et reçoit ce qui concerne le camp, tant que le flux est collecté. */
    fun exchange(gameId: String, round: Int, ownId: String, role: Role, outgoing: Flow<GeoPoint>): Flow<TeamEvent>
}

sealed interface TeamEvent {
    /** Connexion établie ou rétablie. */
    data object Joined : TeamEvent

    /** Un objet a été ramassé par le camp. */
    data object ItemsChanged : TeamEvent

    /** Une mission publique vient d'être réussie par ce camp. */
    data class MissionWon(val by: Role) : TeamEvent

    /** Un chasseur est à portée d'un fugitif. */
    data object Touch : TeamEvent

    /** Une zone est tenue. [zoneId] reste inconnu des chasseurs. */
    data class Extraction(val percent: Int, val contested: Boolean, val zoneId: String?) : TeamEvent

    /** Le radar ou la boussole d'un adversaire demande où est ce téléphone. */
    data class Probe(val id: String) : TeamEvent

    /** Un adversaire est quelque part dans [area]. */
    data class RadarContact(
        val area: Zone.Circle,
        /** Connu pour un pouvoir, pas pour un radar de poche. */
        val playerId: String? = null,
        /** Pour un pistage : ancienneté de la position. */
        val minutesAgo: Int? = null,
    ) : TeamEvent

    /** Rôle caché : [playerId] a répondu à la radio de celui qui a lancé [probeId]. */
    data class Identified(val probeId: String, val playerId: String, val ally: Boolean) : TeamEvent

    /** Rôle caché : une fusée éclairante montre ce joueur à tout le monde. */
    data class Lit(val playerId: String, val role: Role, val area: Zone.Circle) : TeamEvent

    /** Un adversaire est dans le cercle d'une alarme du camp. */
    data class Alarm(val sensorId: String) : TeamEvent

    /** Un fugitif est dans le secteur de la caméra [probeId]. */
    data class Watched(val probeId: String) : TeamEvent

    /** Ce joueur repéré n'était qu'un leurre. */
    data class DecoyFound(val playerId: String) : TeamEvent

    data class CompassHeading(val probeId: String, val bearing: Int) : TeamEvent
}

data class TeamPosition(val playerId: String, val point: GeoPoint) : TeamEvent
