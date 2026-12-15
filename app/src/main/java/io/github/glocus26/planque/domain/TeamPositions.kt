package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.Flow

data class TeamPosition(val playerId: String, val point: GeoPoint)

/** Positions échangées entre joueurs du même camp, de téléphone à téléphone. */
fun interface TeamPositions {

    /** Envoie [outgoing] et reçoit les positions des autres, tant que le flux est collecté. */
    fun exchange(gameId: String, ownId: String, role: Role, outgoing: Flow<GeoPoint>): Flow<TeamPosition>
}
