package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.MiniGame.Outcome
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniGamesTest {

    /** Premier instant à partir de [from] où l'aiguille est à cette distance du début du secteur. */
    private fun SyncGame.next(from: Long, distance: ClosedFloatingPointRange<Float>): Long =
        generateSequence(from) { it + 5 }.first { (needleAt(it) - targetStart + 1) % 1 in distance }

    private fun SyncGame.nextHit(from: Long) = next(from, 0.02f..targetWidth - 0.02f)
    private fun SyncGame.nextMiss(from: Long) = next(from, targetWidth + 0.1f..0.9f)

    @Test
    fun `sync is won by stopping the needle five times, with two mistakes allowed`() {
        val game = SyncGame(Random(1))
        var now = 0L
        repeat(SyncGame.MISSES_ALLOWED) {
            now = game.nextMiss(now)
            assertFalse(game.stop(now))
        }
        repeat(SyncGame.HITS) {
            assertEquals(Outcome.PLAYING, game.outcome)
            now = game.nextHit(now)
            val before = game.needleAt(now)
            assertTrue(game.stop(now))
            assertEquals(before, game.needleAt(now), 0.001f)
        }
        assertEquals(Outcome.WON, game.outcome)
    }

    @Test
    fun `sync is lost at the third mistake`() {
        val game = SyncGame(Random(1))
        repeat(3) { assertFalse(game.stop(game.nextMiss(0))) }
        assertEquals(Outcome.LOST, game.outcome)
    }

    @Test
    fun `sequence grows after each round`() {
        val game = SequenceGame(Random(1))
        repeat(SequenceGame.ROUNDS) { round ->
            val steps = game.steps
            assertEquals(3 + round, steps.size)
            assertEquals(round + 1, game.round)
            steps.forEachIndexed { index, pad -> assertEquals(index == steps.lastIndex, game.press(pad)) }
        }
        assertEquals(Outcome.WON, game.outcome)
    }

    @Test
    fun `sequence is lost at the first mistake`() {
        val game = SequenceGame(Random(1))
        val steps = game.steps
        game.press(steps[0])
        game.press((steps[1] + 1) % SequenceGame.PADS)
        assertEquals(Outcome.LOST, game.outcome)
    }

    @Test
    fun `signal is won by following the target`() {
        val game = SignalGame(Random(1))
        var millis = 0
        while (game.outcome == Outcome.PLAYING) {
            val target = game.target
            assertTrue(target.x in SignalGame.RADIUS..1 - SignalGame.RADIUS)
            assertTrue(target.y in SignalGame.RADIUS..1 - SignalGame.RADIUS)
            assertTrue(game.advance(16, target))
            millis += 16
        }
        assertEquals(Outcome.WON, game.outcome)
        assertTrue(millis in 20_000..20_100)
    }

    @Test
    fun `signal goes back when released and ends in time`() {
        val game = SignalGame(Random(1))
        repeat(100) { game.advance(16, game.target) }
        val progress = game.progress
        game.advance(16, null)
        assertTrue(game.progress < progress)
        repeat(2_500) { game.advance(16, null) }
        assertEquals(0f, game.progress, 0f)
        assertEquals(Outcome.LOST, game.outcome)
    }

    @Test
    fun `the first true line of the notice names the wire to cut`() {
        val bomb = DefuseGame.Bomb(
            listOf(DefuseGame.Wire.RED, DefuseGame.Wire.BLUE, DefuseGame.Wire.RED),
            listOf(
                DefuseGame.Rule(DefuseGame.Condition.Missing(DefuseGame.Wire.BLUE), 0),
                DefuseGame.Rule(DefuseGame.Condition.Several(DefuseGame.Wire.RED), 1),
                DefuseGame.Rule(DefuseGame.Condition.EndsWith(DefuseGame.Wire.RED), 2),
                DefuseGame.Rule(null, 0),
            ),
        )
        assertEquals(1, bomb.answer)
    }

    @Test
    fun `defusing needs three right cuts within a minute`() {
        val won = DefuseGame(Random(1))
        repeat(DefuseGame.BOMBS) { won.cut(won.bomb.answer) }
        assertEquals(Outcome.WON, won.outcome)

        val wrong = DefuseGame(Random(2))
        wrong.cut(wrong.bomb.wires.indices.first { it != wrong.bomb.answer })
        assertEquals(Outcome.LOST, wrong.outcome)

        val late = DefuseGame(Random(3))
        late.advance(59_000)
        assertEquals(1, late.secondsLeft)
        late.advance(1_000)
        assertEquals(Outcome.LOST, late.outcome)
    }

    /** Cherche comme un joueur : il tourne jusqu'à ce que le signal soit au plus fort. */
    private fun SafeGame.search() {
        repeat(SafeGame.NUMBERS) { if (signal < 1f) turn(1f) }
    }

    @Test
    fun `the safe opens by following the signal`() {
        val game = SafeGame(Random(1))
        repeat(SafeGame.ROUNDS) {
            assertEquals(0f, game.signal, 0f)
            game.search()
            assertTrue(game.tryNumber())
        }
        assertEquals(Outcome.WON, game.outcome)
    }

    @Test
    fun `the safe locks after three wrong numbers`() {
        val game = SafeGame(Random(1))
        repeat(3) { assertFalse(game.tryNumber()) }
        assertEquals(Outcome.LOST, game.outcome)
    }
}
