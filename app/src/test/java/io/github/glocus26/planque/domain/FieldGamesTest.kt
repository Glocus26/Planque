package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.MiniGame.Outcome
import io.github.glocus26.planque.domain.Mission.Challenge
import java.util.UUID
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldGamesTest {

    private class Senses(all: Boolean) : PhoneSenses {
        override val motion = all
        override val heading = all
        override val vibration = all
    }

    @Test
    fun `every phone gives a mission the same challenge, and every challenge comes up`() {
        val ids = List(300) { UUID(it * 7_919L, it * 104_729L).toString() }
        val asked = listOf(Challenge.SYNC, Challenge.SEQUENCE, Challenge.SIGNAL, Challenge.DEFUSE)
        val given = asked.flatMap { challenge -> ids.map(challenge::variantFor) }.toSet()
        assertEquals(Challenge.entries.toSet() - setOf(Challenge.SAFE, Challenge.ALIBI, Challenge.CHECKPOINT, Challenge.QUESTION), given)
        for (fixed in listOf(Challenge.SAFE, Challenge.ALIBI, Challenge.CHECKPOINT, Challenge.QUESTION)) {
            assertTrue(ids.all { fixed.variantFor(it) == fixed })
        }
    }

    @Test
    fun `a phone without sensors only gets challenges it can play`() {
        val left = Challenge.entries.map { it.playableWith(Senses(false)) }.toSet()
        assertTrue(left.none { it in setOf(Challenge.NITRO, Challenge.DYNAMO, Challenge.TRACE, Challenge.PULSE) })
        assertTrue(Challenge.entries.all { it.playableWith(Senses(true)) == it })
    }

    @Test
    fun `nitro is won by leaning against the pushes`() = repeat(30) { seed ->
        val game = NitroGame(Random(seed))
        var lastX = 0f
        var lastY = 0f
        while (game.outcome == Outcome.PLAYING) {
            // Un joueur penche à l'opposé de la fiole, davantage si elle file.
            val right = -(game.x * 0.5f + (game.x - lastX) * 12).coerceIn(-0.4f, 0.4f)
            val down = -(game.y * 0.5f + (game.y - lastY) * 12).coerceIn(-0.4f, 0.4f)
            lastX = game.x
            lastY = game.y
            game.advance(16, right, down)
        }
        assertEquals("graine $seed", Outcome.WON, game.outcome)
    }

    @Test
    fun `nitro starts level however the phone is held`() {
        val game = NitroGame(Random(1))
        // Tenu comme pour lire : sans mise à niveau, la fiole filerait aussitôt vers le bas.
        repeat(180) { game.advance(16, 0f, 0.5f) }
        assertEquals(0, game.spills)
        assertEquals(Outcome.PLAYING, game.outcome)
    }

    @Test
    fun `nitro cannot be won by leaving the phone on a table`() = repeat(30) { seed ->
        val game = NitroGame(Random(seed))
        while (game.outcome == Outcome.PLAYING) game.advance(16, 0f, 0f)
        assertEquals("graine $seed", Outcome.LOST, game.outcome)
    }

    @Test
    fun `dynamo wants a steady shake, neither weak nor strong`() {
        fun play(shake: Float) = DynamoGame().apply { while (outcome == Outcome.PLAYING) advance(16, shake) }.outcome
        assertEquals(Outcome.WON, play(0.85f))
        assertEquals(Outcome.LOST, play(0.2f))
        assertEquals(Outcome.LOST, play(2.5f))
    }

    @Test
    fun `trace is won by turning towards each source`() = repeat(30) { seed ->
        val game = TraceGame(Random(seed))
        var heading = 350f
        var seconds = 0f
        while (game.outcome == Outcome.PLAYING) {
            val before = game.strength
            game.advance(20, heading)
            // Tourne tant que le signal n'est pas presque plein.
            if (game.strength < 0.9f || game.strength < before) heading = (heading + 1.2f) % 360
            seconds += 0.02f
        }
        assertEquals("graine $seed", Outcome.WON, game.outcome)
        assertTrue(seconds > 4)
    }

    @Test
    fun `trace is lost without moving, and waits for the compass`() {
        val game = TraceGame(Random(1))
        repeat(1_000) { game.advance(100, null) }
        assertEquals(Outcome.PLAYING, game.outcome)
        repeat(450) { game.advance(100, 90f) }
        assertEquals(0, game.found)
        assertEquals(Outcome.LOST, game.outcome)
    }

    @Test
    fun `pulse is won with the right code and allows one mistake`() {
        val game = PulseGame(Random(3))
        val wrong = game.code.map { it % PulseGame.HIGHEST + 1 }
        wrong.forEach(game::enter)
        assertEquals(1, game.mistakes)
        assertTrue(game.entered.isEmpty())
        game.enter(5)
        game.erase()
        game.code.forEach(game::enter)
        assertEquals(Outcome.WON, game.outcome)

        val lost = PulseGame(Random(3))
        repeat(2) { wrong.forEach(lost::enter) }
        assertEquals(Outcome.LOST, lost.outcome)
    }

    @Test
    fun `pulse can only be heard again twice`() {
        val game = PulseGame(Random(3))
        repeat(PulseGame.REPLAYS) { assertTrue(game.replay()) }
        assertFalse(game.replay())
    }

    @Test
    fun `circuit always has a solution, and never starts solved`() = repeat(40) { seed ->
        val game = CircuitGame(Random(seed))
        while (game.outcome == Outcome.PLAYING) {
            assertFalse(game.board.isLit)
            val before = game.solved
            solve(game)
            assertEquals("graine $seed", before + 1, game.solved)
        }
        assertEquals(Outcome.WON, game.outcome)
    }

    @Test
    fun `circuit is lost when time runs out`() {
        val game = CircuitGame(Random(1))
        game.advance(75_000)
        assertEquals(Outcome.LOST, game.outcome)
        assertEquals(0, game.secondsLeft)
    }

    /** Suit le courant depuis l'entrée, en essayant toutes les façons de tourner chaque case. */
    private fun solve(game: CircuitGame) {
        val start = game.board
        fun search(index: Int, from: CircuitGame.Side, turns: Map<Int, Int>): Map<Int, Int>? {
            for (count in 0 until 4) {
                val tile = (0 until count).fold(start) { board, _ -> board.turned(index) }.tiles[index]
                if (from !in tile.sides) continue
                val now = turns + (index to count)
                for (side in tile.sides - from) {
                    val row = index / start.size + side.row
                    val column = index % start.size + side.column
                    if (column == start.size && row == start.exit) return now
                    if (row !in 0 until start.size || column !in 0 until start.size) continue
                    val next = row * start.size + column
                    if (next in now) continue
                    search(next, side.opposite, now)?.let { return it }
                }
            }
            return null
        }
        val turns = checkNotNull(search(start.entry * start.size, CircuitGame.Side.LEFT, emptyMap()))
        for ((index, count) in turns) repeat(count) { if (game.board.size == start.size) game.choose(index) }
    }
}
