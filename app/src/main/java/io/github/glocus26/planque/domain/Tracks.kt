package io.github.glocus26.planque.domain

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

/** Passage d'un joueur à un endroit. [at] : heure du serveur. */
data class TrackStep(val playerId: String, val role: Role, val at: Long, val point: GeoPoint)

/** Garde les trajets de la dernière partie, sur ce téléphone seulement. */
interface TrackStore {
    /** Une autre partie que [game] est oubliée. */
    suspend fun add(game: String, steps: List<TrackStep>)
    suspend fun load(game: String): List<TrackStep>
}

/** Note ce que le téléphone sait déjà : sa position, et celle de son camp. Rien n'est demandé ni envoyé. */
class TrackRecorder @Inject constructor(private val store: TrackStore, private val clock: ServerClock) {

    suspend fun record(game: String, ownId: String, role: Role, session: Flow<SessionState>) {
        val last = mutableMapOf<String, GeoPoint>()
        session.collect { state ->
            val known = state.teammates.mapValues { it.value.point } + listOfNotNull(state.own?.let { ownId to it.point })
            val steps = known.filter { (id, point) -> last[id].let { it == null || it.distanceTo(point) >= MIN_STEP } }
                .map { (id, point) -> TrackStep(id, role, clock.now(), point) }
            if (steps.isEmpty()) return@collect
            steps.forEach { last[it.playerId] = it.point }
            store.add(game, steps)
        }
    }

    private companion object {
        const val MIN_STEP = 10.0
    }
}

/** Les trajets d'une partie, à revoir à n'importe quel moment. */
class Replay(steps: List<TrackStep>) {

    private val byPlayer = steps.groupBy { it.playerId }.mapValues { (_, own) -> own.sortedBy { it.at } }
    val start: Long = steps.minOfOrNull { it.at } ?: 0
    val end: Long = steps.maxOfOrNull { it.at } ?: 0
    val isEmpty: Boolean = steps.isEmpty()

    data class Trail(val playerId: String, val role: Role, val points: List<GeoPoint>)

    /** Ce que chacun avait parcouru à l'heure [at]. */
    fun trails(at: Long): List<Trail> = byPlayer.mapNotNull { (id, steps) ->
        val done = steps.takeWhile { it.at <= at }
        done.lastOrNull()?.let { Trail(id, it.role, done.map(TrackStep::point)) }
    }

    fun meters(playerId: String): Int =
        byPlayer[playerId].orEmpty().zipWithNext { a, b -> a.point.distanceTo(b.point) }.sum().toInt()
}
