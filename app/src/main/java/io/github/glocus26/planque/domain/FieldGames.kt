package io.github.glocus26.planque.domain

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

// Les mini-jeux qui se jouent avec le téléphone entier : le pencher, le secouer, tourner sur soi-même ou
// l'écouter vibrer dans sa main. Les durées sont en millisecondes.

/** Ce que ce téléphone sait sentir. Les mini-jeux qu'il ne peut pas jouer sont remplacés. */
interface PhoneSenses {
    val motion: Boolean
    val heading: Boolean
    val vibration: Boolean
}

/**
 * Le serveur juge la réussite, pas l'épreuve : l'app peut donc en varier le mini-jeu. L'identifiant de la mission
 * décide, pour que tous les téléphones trouvent la même épreuve au même endroit. L'alibi, le checkpoint et le
 * coffre ne changent jamais : leur récompense ou leur échec en dépend.
 */
fun Mission.Challenge.variantFor(missionId: String): Mission.Challenge {
    val choices = VARIANTS[this] ?: return this
    return choices[missionId.hashCode().mod(choices.size)]
}

fun Mission.Challenge.playableWith(senses: PhoneSenses): Mission.Challenge = when (this) {
    Mission.Challenge.NITRO, Mission.Challenge.DYNAMO -> if (senses.motion) this else Mission.Challenge.SYNC
    Mission.Challenge.TRACE -> if (senses.heading) this else Mission.Challenge.SIGNAL
    Mission.Challenge.PULSE -> if (senses.vibration) this else Mission.Challenge.SEQUENCE
    else -> this
}

private val VARIANTS = mapOf(
    Mission.Challenge.SYNC to listOf(Mission.Challenge.SYNC, Mission.Challenge.NITRO, Mission.Challenge.DYNAMO),
    Mission.Challenge.SEQUENCE to listOf(Mission.Challenge.SEQUENCE, Mission.Challenge.PULSE),
    Mission.Challenge.SIGNAL to listOf(Mission.Challenge.SIGNAL, Mission.Challenge.TRACE, Mission.Challenge.DYNAMO),
    Mission.Challenge.DEFUSE to listOf(Mission.Challenge.DEFUSE, Mission.Challenge.CIRCUIT),
)

private fun secondsLeft(limit: Long, elapsed: Long): Int = ((limit - elapsed + 999) / 1000).toInt().coerceAtLeast(0)

/** Une fiole à garder au centre en penchant le téléphone, malgré des poussées qui changent de sens. */
class NitroGame(random: Random = Random.Default) : MiniGame {

    /** Position de la fiole, dans un disque de rayon 1. */
    var x = 0f
        private set
    var y = 0f
        private set
    private var speedX = 0f
    private var speedY = 0f

    private val phases = List(4) { random.nextFloat() * 2 * PI.toFloat() }
    private var elapsed = 0L
    private var held = 0L
    var spills = 0
        private set

    /** Pente à laquelle le joueur tient son téléphone, prise comme niveau tant que la fiole est retenue. */
    private var levelX = 0f
    private var levelY = 0f
    private var settling = SETTLING

    val steady: Boolean get() = hypot(x, y) <= SAFE_RADIUS
    val progress: Float get() = (held / NEEDED.toFloat()).coerceAtMost(1f)
    val secondsLeft: Int get() = secondsLeft(LIMIT, elapsed)

    override val outcome: MiniGame.Outcome
        get() = when {
            held >= NEEDED -> MiniGame.Outcome.WON
            spills > SPILLS_ALLOWED || elapsed >= LIMIT -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    /** Pente vers la droite et vers le bas de l'écran, de -1 à 1. Vrai si la fiole vient de toucher le bord. */
    fun advance(millis: Long, right: Float, down: Float): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING) return false
        if (settling > 0) {
            settling -= millis
            levelX += (right - levelX) * LEVELING
            levelY += (down - levelY) * LEVELING
            return false
        }
        elapsed += millis
        val seconds = millis / 1000f
        // Trop redressé, le téléphone ne peut plus pencher que d'un côté : au-delà, au joueur de l'abaisser.
        val leanX = right - levelX.coerceIn(-MAX_LEVEL, MAX_LEVEL)
        val leanY = down - levelY.coerceIn(-MAX_LEVEL, MAX_LEVEL)
        speedX += (leanX * PULL + push(0) - speedX * FRICTION) * seconds
        speedY += (leanY * PULL + push(2) - speedY * FRICTION) * seconds
        x += speedX * seconds
        y += speedY * seconds
        if (hypot(x, y) >= 1) {
            spills++
            x = 0f
            y = 0f
            speedX = 0f
            speedY = 0f
            settling = SETTLING
            return true
        }
        if (steady) held += millis
        return false
    }

    private fun push(axis: Int): Float = 0.75f * wave(9_100, phases[axis]) + 0.25f * wave(4_300, phases[axis + 1])

    private fun wave(period: Int, phase: Float): Float =
        sin(elapsed % period / period.toFloat() * 2 * PI.toFloat() + phase)

    companion object {
        const val SAFE_RADIUS = 0.42f
        const val SPILLS_ALLOWED = 2
        private const val PULL = 7f
        private const val SETTLING = 1_500L
        private const val LEVELING = 0.1f
        private const val MAX_LEVEL = 0.6f
        private const val FRICTION = 1.4f
        private const val NEEDED = 15_000L
        private const val LIMIT = 45_000L
    }
}

/** Secouer le téléphone, ni trop ni trop peu : l'aiguille doit rester dans la bonne plage. */
class DynamoGame : MiniGame {

    /** De 0 à 1. */
    var power = 0f
        private set
    private var elapsed = 0L
    private var held = 0L

    val inRange: Boolean get() = power in RANGE
    val progress: Float get() = (held / NEEDED.toFloat()).coerceIn(0f, 1f)
    val secondsLeft: Int get() = secondsLeft(LIMIT, elapsed)

    override val outcome: MiniGame.Outcome
        get() = when {
            held >= NEEDED -> MiniGame.Outcome.WON
            elapsed >= LIMIT -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    /** [shake] : force de la secousse, en g. */
    fun advance(millis: Long, shake: Float) {
        if (outcome != MiniGame.Outcome.PLAYING) return
        elapsed += millis
        power = (power + (shake * GAIN - power * LEAK) * millis / 1000f).coerceIn(0f, 1f)
        held = if (inRange) held + millis else maxOf(0, held - millis / 2)
    }

    companion object {
        val RANGE = 0.5f..0.8f
        private const val GAIN = 0.75f
        private const val LEAK = 0.95f
        private const val NEEDED = 12_000L
        private const val LIMIT = 45_000L
    }
}

/** Des émetteurs cachés tout autour du joueur, à trouver en tournant sur soi-même. */
class TraceGame(private val random: Random = Random.Default) : MiniGame {

    private var source: Float? = null
    private var elapsed = 0L
    private var locked = 0L
    var found = 0
        private set

    /** De 0, dos à l'émetteur, à 1 en face. */
    var strength = 0f
        private set

    /** Verrouillage en cours, de 0 à 1. */
    val lock: Float get() = (locked / LOCK.toFloat()).coerceAtMost(1f)
    val secondsLeft: Int get() = secondsLeft(LIMIT, elapsed)

    override val outcome: MiniGame.Outcome
        get() = when {
            found == SOURCES -> MiniGame.Outcome.WON
            elapsed >= LIMIT -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    /** [heading] en degrés, null tant que la boussole n'a rien dit. Vrai si un émetteur vient d'être trouvé. */
    fun advance(millis: Long, heading: Float?): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING || heading == null) return false
        elapsed += millis
        // Jamais devant le joueur : il doit toujours tourner.
        val at = source ?: (heading + BLIND + random.nextFloat() * (360 - 2 * BLIND)).mod(360f).also { source = it }
        val gap = turnBetween(heading, at)
        strength = (1 - gap / HEARD_FROM).coerceAtLeast(0f)
        locked = if (gap <= AIM) locked + millis else maxOf(0, locked - 2 * millis)
        if (locked < LOCK) return false
        found++
        locked = 0
        source = null
        return true
    }

    companion object {
        const val SOURCES = 4
        private const val BLIND = 70f
        private const val HEARD_FROM = 110f
        private const val AIM = 14f
        private const val LOCK = 1_200L
        private const val LIMIT = 45_000L
    }
}

/** Un code transmis en vibrations : on compte les coups dans sa main, puis on le tape. */
class PulseGame(random: Random = Random.Default) : MiniGame {

    val code: List<Int> = List(LENGTH) { 1 + random.nextInt(HIGHEST) }
    private val _entered = mutableListOf<Int>()
    val entered: List<Int> get() = _entered
    var mistakes = 0
        private set
    var replaysLeft = REPLAYS
        private set

    override val outcome: MiniGame.Outcome
        get() = when {
            _entered == code -> MiniGame.Outcome.WON
            mistakes > MISTAKES_ALLOWED -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    /** Un code faux s'efface en entier, sans dire où est l'erreur. */
    fun enter(digit: Int) {
        if (outcome != MiniGame.Outcome.PLAYING) return
        _entered += digit
        if (_entered.size == LENGTH && _entered != code) {
            mistakes++
            _entered.clear()
        }
    }

    fun erase() {
        if (outcome == MiniGame.Outcome.PLAYING) _entered.removeLastOrNull()
    }

    /** Vrai s'il restait une écoute. */
    fun replay(): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING || replaysLeft == 0) return false
        replaysLeft--
        _entered.clear()
        return true
    }

    companion object {
        const val LENGTH = 4
        const val HIGHEST = 5
        const val REPLAYS = 2
        const val MISTAKES_ALLOWED = 1
        const val BEAT = 130L
        const val REST = 190L
        const val PAUSE = 900L
    }
}

/** Des morceaux de câble à tourner pour amener le courant de gauche à droite, sur deux tableaux. */
class CircuitGame(private val random: Random = Random.Default) : TimedGame {

    /** Les côtés par où passe le câble. */
    data class Tile(val sides: Set<Side>)

    enum class Side(val row: Int, val column: Int) {
        TOP(-1, 0), RIGHT(0, 1), BOTTOM(1, 0), LEFT(0, -1);

        val next: Side get() = entries[(ordinal + 1) % entries.size]
        val opposite: Side get() = entries[(ordinal + 2) % entries.size]
    }

    /** [entry] et [exit] : lignes par où le courant entre à gauche et sort à droite. */
    data class Board(val size: Int, val entry: Int, val exit: Int, val tiles: List<Tile>) {

        /** Les cases où le courant arrive. */
        val powered: Set<Int> by lazy {
            val reached = mutableSetOf<Int>()
            val waiting = ArrayDeque<Int>()
            fun reach(index: Int, from: Side) {
                if (from in tiles[index].sides && reached.add(index)) waiting.add(index)
            }
            reach(entry * size, Side.LEFT)
            while (waiting.isNotEmpty()) {
                val index = waiting.removeFirst()
                for (side in tiles[index].sides) neighbour(size, index, side)?.let { reach(it, side.opposite) }
            }
            reached
        }

        val isLit: Boolean
            get() = (exit * size + size - 1).let { it in powered && Side.RIGHT in tiles[it].sides }

        fun turned(index: Int): Board = copy(
            tiles = tiles.mapIndexed { at, tile ->
                if (at == index) Tile(tile.sides.map { it.next }.toSet()) else tile
            },
        )
    }

    var solved = 0
        private set
    var board = draw(SIZES[0])
        private set
    private var turns = 0
    private var elapsed = 0L

    override val step: Int get() = turns
    override val secondsLeft: Int get() = secondsLeft(LIMIT, elapsed)

    override val outcome: MiniGame.Outcome
        get() = when {
            solved == SIZES.size -> MiniGame.Outcome.WON
            elapsed >= LIMIT -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    override fun advance(millis: Long) {
        if (outcome == MiniGame.Outcome.PLAYING) elapsed += millis
    }

    /** Tourne la case [index] d'un quart de tour. */
    override fun choose(index: Int) {
        if (outcome != MiniGame.Outcome.PLAYING || index !in board.tiles.indices) return
        turns++
        board = board.turned(index)
        if (!board.isLit) return
        solved++
        if (solved < SIZES.size) board = draw(SIZES[solved])
    }

    /** Un chemin existe toujours ; les autres cases sont là pour tromper. */
    private fun draw(size: Int): Board {
        val entry = random.nextInt(size)
        val exit = random.nextInt(size)
        val path = path(size, entry * size, exit * size + size - 1)
        val tiles = List(size * size) { index ->
            val at = path.indexOf(index)
            if (at < 0) return@List Tile(DECOYS.random(random))
            val before = path.getOrNull(at - 1)?.let { side(size, index, it) } ?: Side.LEFT
            val after = path.getOrNull(at + 1)?.let { side(size, index, it) } ?: Side.RIGHT
            Tile(setOf(before, after))
        }
        return generateSequence {
            tiles.indices.fold(Board(size, entry, exit, tiles)) { board, index ->
                (0 until random.nextInt(4)).fold(board) { turning, _ -> turning.turned(index) }
            }
        }.first { !it.isLit }
    }

    /** Un chemin au hasard, qui ne se recoupe pas. */
    private fun path(size: Int, from: Int, to: Int): List<Int> {
        fun walk(path: List<Int>): List<Int>? {
            if (path.last() == to) return path
            return Side.entries.shuffled(random).firstNotNullOfOrNull { side ->
                neighbour(size, path.last(), side)?.takeIf { it !in path }?.let { walk(path + it) }
            }
        }
        // Un détour de tout le tableau n'aurait rien d'un câble.
        return generateSequence { walk(listOf(from)) }.first { it.size <= size * 2 + 1 }
    }

    companion object {
        val SIZES = listOf(4, 5)
        private const val LIMIT = 75_000L
        private val DECOYS = listOf(
            setOf(Side.TOP, Side.BOTTOM),
            setOf(Side.TOP, Side.RIGHT),
            setOf(Side.TOP, Side.RIGHT),
            setOf(Side.TOP, Side.RIGHT, Side.BOTTOM),
        )

        private fun neighbour(size: Int, index: Int, side: Side): Int? {
            val row = index / size + side.row
            val column = index % size + side.column
            return if (row in 0 until size && column in 0 until size) row * size + column else null
        }

        private fun side(size: Int, from: Int, to: Int): Side = Side.entries.first { neighbour(size, from, it) == to }
    }
}
