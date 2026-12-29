package io.github.glocus26.planque.ui.mission

import io.github.glocus26.planque.domain.AlibiGame
import io.github.glocus26.planque.domain.CheckpointGame
import io.github.glocus26.planque.domain.CircuitGame
import io.github.glocus26.planque.domain.DefuseGame
import io.github.glocus26.planque.domain.DynamoGame
import io.github.glocus26.planque.domain.MiniGame
import io.github.glocus26.planque.domain.NitroGame
import io.github.glocus26.planque.domain.PulseGame
import io.github.glocus26.planque.domain.QuestionGame
import io.github.glocus26.planque.domain.SafeGame
import io.github.glocus26.planque.domain.SequenceGame
import io.github.glocus26.planque.domain.SignalGame
import io.github.glocus26.planque.domain.SyncGame
import io.github.glocus26.planque.domain.TraceGame

/** Ce qui s'affiche au-dessus d'un mini-jeu. [steps] vaut 0 si le jeu montre lui-même son avancement. */
data class MissionScore(val done: Int = 0, val steps: Int = 0, val lives: Int? = null, val seconds: Int? = null)

/** null pour une question, qui n'a rien à compter. Une vie de moins à chaque erreur : la dernière est à zéro. */
fun MiniGame.score(): MissionScore? = when (this) {
    is SyncGame -> MissionScore(hits, SyncGame.HITS, lives(SyncGame.MISSES_ALLOWED, misses))
    is SequenceGame -> MissionScore(round - 1, SequenceGame.ROUNDS)
    is SignalGame -> MissionScore(seconds = secondsLeft)
    is DefuseGame -> MissionScore(defused, DefuseGame.BOMBS, seconds = secondsLeft)
    is SafeGame -> MissionScore(found, SafeGame.ROUNDS, lives(SafeGame.MISSES_ALLOWED, misses))
    is AlibiGame -> MissionScore(answered, AlibiGame.QUESTIONS, seconds = secondsLeft.takeIf { question == null })
    is CheckpointGame -> MissionScore(
        checked, CheckpointGame.SUBJECTS, lives(CheckpointGame.MISTAKES_ALLOWED, mistakes),
        secondsLeft.takeIf { subject == null },
    )
    is NitroGame -> MissionScore(lives = lives(NitroGame.SPILLS_ALLOWED, spills), seconds = secondsLeft)
    is DynamoGame -> MissionScore(seconds = secondsLeft)
    is TraceGame -> MissionScore(found, TraceGame.SOURCES, seconds = secondsLeft)
    is PulseGame -> MissionScore(entered.size, PulseGame.LENGTH, lives(PulseGame.MISTAKES_ALLOWED, mistakes))
    is CircuitGame -> MissionScore(solved, CircuitGame.SIZES.size, seconds = secondsLeft)
    QuestionGame -> null
}

private fun lives(allowed: Int, mistakes: Int): Int = (allowed + 1 - mistakes).coerceAtLeast(0)
