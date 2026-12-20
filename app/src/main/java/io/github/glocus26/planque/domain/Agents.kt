package io.github.glocus26.planque.domain

import kotlin.math.cos
import kotlin.math.sin

/**
 * Personnage choisi au salon. Chacun a une capacité qui se recharge et un ultime par partie, différents
 * pour un fugitif et pour un chasseur. Le serveur décide de leurs effets.
 */
enum class Agent(
    /** Réservé à Planque+. Le hasard du serveur ne le donne pas aux autres (private.prepare_agents). */
    val plus: Boolean = false,
) {
    PHANTOM, WATCHER, SCOUT, RABBIT(plus = true), BOMBER(plus = true), PRANK(plus = true);

    /** Le joueur doit d'abord montrer une direction. */
    fun needsDirection(ultimate: Boolean): Boolean = this == SCOUT && !ultimate

    /** Sa réponse est la direction d'un adversaire, pour celui qui l'utilise seulement. */
    fun givesHeading(role: Role?, ultimate: Boolean): Boolean = this == PHANTOM && role == Role.HUNTER && !ultimate
}

/** Le pouvoir du joueur. Heures du serveur. */
data class Power(
    val agent: Agent,
    val readyAt: Long,
    val ultimateUsed: Boolean,
    /** null si la capacité n'agit pas en ce moment. */
    val abilityUntil: Long? = null,
    val ultimateUntil: Long? = null,
)

/** Cercle posé par un pouvoir. */
data class Sensor(
    val id: String,
    val area: Zone.Circle,
    val ours: Boolean,
    val until: Long,
    /** Pour un confinement ou une explosion : l'heure à laquelle il faut en être sorti. */
    val closesAt: Long? = null,
    val kind: Kind = Kind.ALARM,
) {
    enum class Kind {
        /** Alarme d'un fugitif ou caméra d'un chasseur. */
        ALARM,
        CONFINEMENT,
        BLAST,

        /** Le joueur, soufflé par une explosion, doit s'en éloigner avant de chercher un contact. */
        RETREAT,

        /** Point de ralliement. */
        RALLY,
    }
}

/** Fil tendu par un Artificier, ou la charge qu'il laisse une fois franchi ([path] n'a alors qu'un point). */
data class Trap(val id: String, val path: List<GeoPoint>, val ours: Boolean)

/** Le serveur attend la position du joueur, parce qu'un pouvoir le concerne. */
data class Tracking(
    val until: Long,
    val everyMillis: Long,
    /** Il demande aussi où le joueur était il y a une, deux et trois minutes. */
    val trail: Boolean = false,
)

data class PastPosition(val minutesAgo: Int, val point: GeoPoint)

data class PositionAnswer(
    /** null quand plus aucun pouvoir n'attend de position. */
    val tracking: Tracking?,
    /** L'autre camp vient de voir le joueur. */
    val spotted: Boolean,
    /** Ce que le joueur a couru pour son propre pouvoir : des mètres pour un chasseur, sinon des secondes. */
    val ran: Int? = null,
)

/** Où le joueur est passé ces dernières minutes. Ne quitte le téléphone que si un pouvoir le demande. */
class RecentPositions {
    private val passed = ArrayDeque<Pair<Long, GeoPoint>>()

    fun add(time: Long, point: GeoPoint) {
        passed.addLast(time to point)
        // La dernière d'avant la limite dit encore où était un joueur immobile depuis.
        while (passed.size > 1 && passed[1].first <= time - MAX_MINUTES * MINUTE) passed.removeFirst()
    }

    fun clear() = passed.clear()

    fun at(now: Long): List<PastPosition> = (1..MAX_MINUTES).mapNotNull { minutes ->
        passed.lastOrNull { it.first <= now - minutes * MINUTE }?.let { PastPosition(minutes, it.second) }
    }

    private companion object {
        const val MAX_MINUTES = 3
        const val MINUTE = 60_000L
    }
}

/** Ce que couvre la Longue-vue ou le Drone, pour le dessin : le serveur, lui, regarde sans limite. */
fun bandFrom(start: GeoPoint, bearing: Int): Zone.Polygon {
    val angle = Math.toRadians(bearing.toDouble())
    fun corner(along: Double, aside: Double) = start.moved(
        metersNorth = along * cos(angle) - aside * sin(angle),
        metersEast = along * sin(angle) + aside * cos(angle),
    )
    return Zone.Polygon(
        listOf(
            corner(0.0, -BAND_HALF_WIDTH),
            corner(BAND_LENGTH, -BAND_HALF_WIDTH),
            corner(BAND_LENGTH, BAND_HALF_WIDTH),
            corner(0.0, BAND_HALF_WIDTH),
        ),
    )
}

private const val BAND_HALF_WIDTH = 50.0
private const val BAND_LENGTH = 3000.0
