package io.github.glocus26.planque.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Mini-jeu d'une mission. Les durées sont en millisecondes. */
sealed interface MiniGame {
    enum class Outcome { PLAYING, WON, LOST }

    val outcome: Outcome

    companion object {
        fun of(challenge: Mission.Challenge): MiniGame = when (challenge) {
            Mission.Challenge.SYNC -> SyncGame()
            Mission.Challenge.SEQUENCE -> SequenceGame()
            Mission.Challenge.SIGNAL -> SignalGame()
            Mission.Challenge.DEFUSE -> DefuseGame()
            Mission.Challenge.SAFE -> SafeGame()
            Mission.Challenge.ALIBI -> AlibiGame()
            Mission.Challenge.CHECKPOINT -> CheckpointGame()
            Mission.Challenge.QUESTION -> QuestionGame
            Mission.Challenge.NITRO -> NitroGame()
            Mission.Challenge.DYNAMO -> DynamoGame()
            Mission.Challenge.TRACE -> TraceGame()
            Mission.Challenge.PULSE -> PulseGame()
            Mission.Challenge.CIRCUIT -> CircuitGame()
        }
    }
}

/** Mini-jeu à choix, qui avance avec le temps. */
sealed interface TimedGame : MiniGame {
    /** Change avec ce qu'il y a à montrer. */
    val step: Int

    /** Avant l'échec ou l'étape suivante ; 0 quand rien ne presse. */
    val secondsLeft: Int
    fun advance(millis: Long)
    fun choose(index: Int)
}

/** La réponse se trouve sur place, et seul le serveur la connaît. */
data object QuestionGame : MiniGame {
    override val outcome = MiniGame.Outcome.PLAYING
}

/** Une aiguille fait le tour d'un cadran : il faut l'arrêter dans un secteur, de plus en plus étroit. */
class SyncGame(private val random: Random = Random.Default) : MiniGame {

    var hits = 0
        private set
    var misses = 0
        private set

    /** Début du secteur, en fraction de tour. */
    var targetStart = random.nextFloat()
        private set
    val targetWidth: Float get() = FIRST_WIDTH - hits * WIDTH_STEP

    private var startedAt: Long? = null
    private var startedFrom = 0f

    override val outcome: MiniGame.Outcome
        get() = when {
            hits == HITS -> MiniGame.Outcome.WON
            misses > MISSES_ALLOWED -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    /** Position de l'aiguille, en fraction de tour. */
    fun needleAt(now: Long): Float {
        val start = startedAt ?: now.also { startedAt = it }
        val turn = FIRST_TURN - hits * TURN_STEP
        return (startedFrom + Math.floorMod(now - start, turn) / turn.toFloat()) % 1
    }

    /** Vrai si l'aiguille était dans le secteur. */
    fun stop(now: Long): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING) return false
        val needle = needleAt(now)
        val inside = (needle - targetStart + 1) % 1 <= targetWidth
        if (inside) {
            // L'aiguille accélère sans sauter, et le secteur suivant ne tombe pas sous elle.
            startedAt = now
            startedFrom = needle
            hits++
            targetStart = (needle + 0.25f + random.nextFloat() * 0.5f) % 1
        } else {
            misses++
        }
        return inside
    }

    companion object {
        const val HITS = 5
        const val MISSES_ALLOWED = 2
        private const val FIRST_WIDTH = 0.2f
        private const val WIDTH_STEP = 0.02f
        private const val FIRST_TURN = 2_000L
        private const val TURN_STEP = 150L
    }
}

/** Une suite de touches à répéter, qui s'allonge à chaque réussite. La première erreur fait perdre. */
class SequenceGame(random: Random = Random.Default) : MiniGame {

    private val all = List(LONGEST) { random.nextInt(PADS) }
    private var length = SHORTEST
    private var pressed = 0

    override var outcome = MiniGame.Outcome.PLAYING
        private set

    /** Suite à montrer, puis à répéter. */
    val steps: List<Int> get() = all.take(length)
    val round: Int get() = length - SHORTEST + 1

    /** Vrai si cette touche finit la suite : la suivante est à montrer, ou la mission est réussie. */
    fun press(pad: Int): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING) return false
        if (pad != all[pressed]) {
            outcome = MiniGame.Outcome.LOST
            return false
        }
        pressed++
        if (pressed < length) return false
        pressed = 0
        if (length == LONGEST) outcome = MiniGame.Outcome.WON else length++
        return true
    }

    companion object {
        const val PADS = 4
        const val ROUNDS = 4
        private const val SHORTEST = 3
        private const val LONGEST = SHORTEST + ROUNDS - 1
    }
}

/** Garder le doigt sur une cible mouvante. La lâcher fait reculer la jauge. */
class SignalGame(random: Random = Random.Default) : MiniGame {

    /** Dans un carré de côté 1. */
    data class Spot(val x: Float, val y: Float)

    private val phases = List(4) { random.nextFloat() * 2 * PI.toFloat() }
    private var elapsed = 0L
    private var held = 0L

    val progress: Float get() = (held / NEEDED.toFloat()).coerceAtMost(1f)
    val secondsLeft: Int get() = ((LIMIT - elapsed + 999) / 1000).toInt().coerceAtLeast(0)

    override val outcome: MiniGame.Outcome
        get() = when {
            held >= NEEDED -> MiniGame.Outcome.WON
            elapsed >= LIMIT -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    val target: Spot
        get() = Spot(
            0.5f + 0.24f * wave(7_900, phases[0]) + 0.12f * wave(3_100, phases[1]),
            0.5f + 0.24f * wave(6_700, phases[2]) + 0.12f * wave(3_700, phases[3]),
        )

    private fun wave(period: Int, phase: Float): Float =
        sin(elapsed % period / period.toFloat() * 2 * PI.toFloat() + phase)

    /** Avance de [millis]. [finger] est null quand il ne touche pas l'écran. Vrai s'il est sur la cible. */
    fun advance(millis: Long, finger: Spot?): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING) return false
        elapsed += millis
        val spot = target
        val on = finger != null && hypot(finger.x - spot.x, finger.y - spot.y) <= RADIUS
        held = if (on) held + millis else maxOf(0, held - millis)
        return on
    }

    companion object {
        const val RADIUS = 0.13f
        private const val NEEDED = 20_000L
        private const val LIMIT = 40_000L
    }
}

/** Trois bombes à la suite, en une minute. Chacune a sa notice : la première consigne qui s'applique désigne le fil. */
class DefuseGame(private val random: Random = Random.Default) : TimedGame {

    enum class Wire { RED, BLUE, YELLOW, GREEN, WHITE }

    sealed interface Condition {
        data class Missing(val wire: Wire) : Condition
        data class Several(val wire: Wire) : Condition
        data class StartsWith(val wire: Wire) : Condition
        data class EndsWith(val wire: Wire) : Condition
    }

    /** [condition] est null pour la dernière consigne, qui s'applique toujours. [cut] : rang du fil. */
    data class Rule(val condition: Condition?, val cut: Int)

    data class Bomb(val wires: List<Wire>, val rules: List<Rule>) {
        val answer: Int get() = rules.first { it.condition?.holds(wires) ?: true }.cut
    }

    var bomb = draw()
        private set

    /** Bombes déjà désamorcées. */
    var defused = 0
        private set

    private var elapsed = 0L
    private var exploded = false
    override val step: Int get() = defused
    override val secondsLeft: Int get() = ((LIMIT - elapsed + 999) / 1000).toInt().coerceAtLeast(0)

    override val outcome: MiniGame.Outcome
        get() = when {
            defused == BOMBS -> MiniGame.Outcome.WON
            exploded || elapsed >= LIMIT -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    override fun advance(millis: Long) {
        if (outcome == MiniGame.Outcome.PLAYING) elapsed += millis
    }

    /** Coupe le fil [index]. */
    override fun choose(index: Int) {
        if (outcome != MiniGame.Outcome.PLAYING) return
        if (index != bomb.answer) {
            exploded = true
            return
        }
        defused++
        if (defused < BOMBS) bomb = draw()
    }

    private fun draw(): Bomb {
        val wires = List(WIRES) { Wire.entries.random(random) }
        val conditions = Wire.entries.flatMap {
            listOf(Condition.Missing(it), Condition.Several(it), Condition.StartsWith(it), Condition.EndsWith(it))
        }.shuffled(random).take(RULES - 1)
        // Chaque consigne désigne un autre fil : se tromper de consigne, c'est se tromper de fil.
        val cuts = wires.indices.shuffled(random)
        return Bomb(wires, (conditions + null).mapIndexed { index, condition -> Rule(condition, cuts[index]) })
    }

    companion object {
        const val BOMBS = 3
        private const val WIRES = 5
        private const val RULES = 4
        private const val LIMIT = 60_000L

        private fun Condition.holds(wires: List<Wire>): Boolean = when (this) {
            is Condition.Missing -> wire !in wires
            is Condition.Several -> wires.count { it == wire } > 1
            is Condition.StartsWith -> wires.first() == wire
            is Condition.EndsWith -> wires.last() == wire
        }
    }
}

/** Cadenas à molette : trois nombres à trouver à l'oreille, l'aiguille s'agitant à l'approche du bon. */
class SafeGame(private val random: Random = Random.Default) : MiniGame {

    /** Position de la molette, entre 0 et [NUMBERS]. */
    var dial = 0f
        private set
    var found = 0
        private set
    var misses = 0
        private set
    private var target = draw()

    val number: Int get() = dial.roundToInt() % NUMBERS

    /** De 0, loin du nombre cherché, à 1 dessus. */
    val signal: Float
        get() {
            val gap = abs(dial - target)
            return (1 - minOf(gap, NUMBERS - gap) / HEARD_FROM).coerceAtLeast(0f)
        }

    override val outcome: MiniGame.Outcome
        get() = when {
            found == ROUNDS -> MiniGame.Outcome.WON
            misses > MISSES_ALLOWED -> MiniGame.Outcome.LOST
            else -> MiniGame.Outcome.PLAYING
        }

    /** Tourne de [numbers]. Vrai si la molette a changé de nombre. */
    fun turn(numbers: Float): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING) return false
        val before = number
        dial = (dial + numbers).mod(NUMBERS.toFloat())
        return number != before
    }

    /** Essaie le nombre affiché. Vrai si c'est le bon. */
    fun tryNumber(): Boolean {
        if (outcome != MiniGame.Outcome.PLAYING) return false
        val right = number == target
        if (right) {
            found++
            target = draw()
        } else {
            misses++
        }
        return right
    }

    /** Assez loin de la molette pour qu'il faille chercher. */
    private fun draw(): Int = (number + HEARD_FROM.toInt() + 3 + random.nextInt(NUMBERS - 2 * HEARD_FROM.toInt() - 6)) % NUMBERS

    companion object {
        const val NUMBERS = 40
        const val ROUNDS = 3
        const val MISSES_ALLOWED = 2
        private const val HEARD_FROM = 5f
    }
}

/** Une fausse identité à retenir, puis des questions où il ne faut pas se contredire. */
class AlibiGame(random: Random = Random.Default) : TimedGame {

    enum class Topic { NAME, JOB, HOME, ERRAND, DRINK, PET }

    /** [choices] : variantes proposées, dont la bonne. */
    data class Question(val topic: Topic, val choices: List<Int>)

    /** Pour chaque sujet, la variante de cette identité. */
    val facts: Map<Topic, Int> = Topic.entries.associateWith { random.nextInt(VARIANTS) }
    private val questions = Topic.entries.shuffled(random).take(QUESTIONS).map { topic ->
        val right = facts.getValue(topic)
        val wrong = (0 until VARIANTS).filter { it != right }.shuffled(random).take(CHOICES - 1)
        Question(topic, (wrong + right).shuffled(random))
    }

    private var elapsed = 0L
    private var mistaken = false
    var answered = 0
        private set

    /** null tant que l'identité est affichée. */
    val question: Question? get() = if (elapsed < READING) null else questions.getOrNull(answered)
    override val step: Int get() = if (elapsed < READING) 0 else answered + 1
    override val secondsLeft: Int get() = ((READING - elapsed + 999) / 1000).toInt().coerceAtLeast(0)

    override val outcome: MiniGame.Outcome
        get() = when {
            mistaken -> MiniGame.Outcome.LOST
            answered == QUESTIONS -> MiniGame.Outcome.WON
            else -> MiniGame.Outcome.PLAYING
        }

    override fun advance(millis: Long) {
        elapsed += millis
    }

    override fun choose(index: Int) {
        val asked = question?.takeIf { outcome == MiniGame.Outcome.PLAYING } ?: return
        if (asked.choices.getOrNull(index) == facts[asked.topic]) answered++ else mistaken = true
    }

    companion object {
        const val QUESTIONS = 5

        /** Autant que de textes pour chaque sujet. */
        const val VARIANTS = 4
        private const val CHOICES = 3
        private const val READING = 15_000L
    }
}

/** Des passants à laisser passer ou à arrêter, selon des consignes qui ne restent pas affichées. */
class CheckpointGame(random: Random = Random.Default) : TimedGame {

    enum class Coat { RED, BLUE, BLACK, YELLOW }

    data class Subject(val coat: Coat, val bag: Boolean, val hat: Boolean, val papers: Boolean)

    /** Ce qui vaut d'être arrêté. */
    sealed interface Rule {
        data object Papers : Rule
        data object Bag : Rule
        data object Hat : Rule
        data class Wearing(val coat: Coat) : Rule
    }

    val rules: List<Rule> =
        listOf(Rule.Papers, Rule.Wearing(Coat.entries.random(random)), listOf(Rule.Bag, Rule.Hat).random(random))
            .shuffled(random)

    /** Toujours au moins deux de chaque : répondre au hasard ou toujours pareil ne suffit pas. */
    private val subjects = listOf(true, true, false, false, random.nextBoolean()).shuffled(random).map { wanted ->
        generateSequence {
            Subject(Coat.entries.random(random), random.nextBoolean(), random.nextBoolean(), random.nextBoolean())
        }.first { isWanted(it) == wanted }
    }

    private var elapsed = 0L
    var checked = 0
        private set
    var mistakes = 0
        private set

    /** null tant que les consignes sont affichées. */
    val subject: Subject? get() = if (elapsed < READING) null else subjects.getOrNull(checked)
    override val step: Int get() = if (elapsed < READING) 0 else checked + 1
    override val secondsLeft: Int get() = ((READING - elapsed + 999) / 1000).toInt().coerceAtLeast(0)

    override val outcome: MiniGame.Outcome
        get() = when {
            mistakes > MISTAKES_ALLOWED -> MiniGame.Outcome.LOST
            checked == SUBJECTS -> MiniGame.Outcome.WON
            else -> MiniGame.Outcome.PLAYING
        }

    fun isWanted(subject: Subject): Boolean = rules.any { rule ->
        when (rule) {
            Rule.Papers -> !subject.papers
            Rule.Bag -> subject.bag
            Rule.Hat -> subject.hat
            is Rule.Wearing -> subject.coat == rule.coat
        }
    }

    override fun advance(millis: Long) {
        elapsed += millis
    }

    /** [PASS] ou [STOP]. */
    override fun choose(index: Int) {
        val current = subject?.takeIf { outcome == MiniGame.Outcome.PLAYING } ?: return
        if (isWanted(current) != (index == STOP)) mistakes++
        checked++
    }

    companion object {
        const val PASS = 0
        const val STOP = 1
        const val SUBJECTS = 5
        const val MISTAKES_ALLOWED = 1
        private const val READING = 10_000L
    }
}
