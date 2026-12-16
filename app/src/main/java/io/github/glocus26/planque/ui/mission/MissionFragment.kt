package io.github.glocus26.planque.ui.mission

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentMissionBinding
import io.github.glocus26.planque.databinding.ViewChoiceBinding
import io.github.glocus26.planque.databinding.ViewWireBinding
import io.github.glocus26.planque.domain.AlibiGame
import io.github.glocus26.planque.domain.CheckpointGame
import io.github.glocus26.planque.domain.DefuseGame
import io.github.glocus26.planque.domain.MiniGame
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.QuestionGame
import io.github.glocus26.planque.domain.SafeGame
import io.github.glocus26.planque.domain.SequenceGame
import io.github.glocus26.planque.domain.SignalGame
import io.github.glocus26.planque.domain.SyncGame
import io.github.glocus26.planque.domain.TimedGame
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.mission.MissionUiState.Stage

@AndroidEntryPoint
class MissionFragment : Fragment(R.layout.fragment_mission) {

    private val viewModel: MissionViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentMissionBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.mission_title)
        pads(binding).forEachIndexed { index, pad ->
            pad.contentDescription = getString(R.string.mission_pad, index + 1)
            pad.setOnClickListener { viewModel.press(index) }
        }
        binding.sync.onChanged = {
            binding.sync.game?.let { showScore(binding, it) }
            viewModel.check()
        }
        binding.safe.onTurned = { binding.safe.game?.let { showScore(binding, it) } }
        binding.safeTry.setOnClickListener {
            binding.safe.tryNumber()
            binding.safe.game?.let { showScore(binding, it) }
            viewModel.check()
        }
        binding.answerSend.setOnClickListener { viewModel.answer(binding.answer.text.toString()) }
        binding.answer.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) viewModel.answer(binding.answer.text.toString()) }
        }
        // Pendant le dessin, l'écran ne doit pas changer : la suite attend la fin de l'image.
        binding.signal.onAdvanced = { binding.signal.post { followSignal(binding) } }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    private fun pads(binding: FragmentMissionBinding) = listOf(binding.pad1, binding.pad2, binding.pad3, binding.pad4)

    private fun render(binding: FragmentMissionBinding, state: MissionUiState) {
        val mission = state.mission
        if (mission == null) {
            leave()
            return
        }
        val stage = state.stage
        binding.header.title.setText(mission.kind.nameRes)
        binding.purpose.setText(mission.kind.purposeRes(hunter = arguments?.getBoolean(HUNTER) == true))
        binding.purpose.isVisible = stage is Stage.Briefing
        binding.message.setText(
            when (stage) {
                Stage.Briefing, is Stage.Playing -> mission.challenge.rulesRes
                Stage.Lost -> mission.challenge.lostRes
                Stage.Sending -> R.string.mission_sending
                is Stage.Refused -> stage.error.missionRes
                is Stage.Won -> stage.reward.messageRes
                Stage.Taken -> R.string.mission_taken
            },
        )
        if (stage is Stage.Won && stage.clue) {
            binding.message.text = getString(R.string.reward_with_clue, binding.message.text)
        }
        // La question se lit avant de partir la chercher, puis en répondant.
        val question = state.question.takeIf { mission.kind == Mission.Kind.SPECIAL && (stage is Stage.Briefing || stage is Stage.Playing) }
        if (question != null) binding.message.text = question
        showGame(binding, state, (stage as? Stage.Playing)?.game)
        showAction(binding, state)
    }

    private fun showGame(binding: FragmentMissionBinding, state: MissionUiState, game: MiniGame?) {
        binding.content.keepScreenOn = game != null
        binding.score.isVisible = game != null && game != QuestionGame
        binding.sync.isVisible = game is SyncGame
        binding.sync.game = game as? SyncGame
        binding.signal.isVisible = game is SignalGame
        binding.signal.game = game as? SignalGame
        binding.sequence.isVisible = game is SequenceGame
        binding.safe.isVisible = game is SafeGame
        binding.safe.game = game as? SafeGame
        binding.safeTry.isVisible = game is SafeGame
        binding.defuse.isVisible = game is DefuseGame
        binding.quiz.isVisible = game is AlibiGame || game is CheckpointGame
        binding.questionForm.isVisible = game == QuestionGame
        when (game) {
            is SyncGame -> showScore(binding, game)
            is SequenceGame -> {
                binding.score.text = getString(
                    if (state.showing) R.string.mission_sequence_watch else R.string.mission_sequence_repeat,
                    game.round,
                    SequenceGame.ROUNDS,
                )
                pads(binding).forEachIndexed { index, pad ->
                    pad.isEnabled = !state.showing
                    pad.alpha = if (!state.showing || state.litPad == index) 1f else UNLIT
                }
            }
            is SafeGame -> showScore(binding, game)
            is DefuseGame -> showBomb(binding, game)
            is AlibiGame -> showAlibi(binding, game)
            is CheckpointGame -> showCheckpoint(binding, game)
            is SignalGame, QuestionGame, null -> Unit
        }
    }

    private fun showScore(binding: FragmentMissionBinding, game: SyncGame) {
        val missesLeft = (SyncGame.MISSES_ALLOWED - game.misses).coerceAtLeast(0)
        binding.score.text = getString(R.string.mission_sync_score, game.hits, SyncGame.HITS, missesLeft)
    }

    private fun showScore(binding: FragmentMissionBinding, game: SafeGame) {
        val missesLeft = (SafeGame.MISSES_ALLOWED - game.misses).coerceAtLeast(0)
        binding.score.text = getString(R.string.mission_safe_score, game.found, SafeGame.ROUNDS, missesLeft)
        binding.safeTry.text = getString(R.string.mission_safe_try, game.number)
    }

    private fun showBomb(binding: FragmentMissionBinding, game: DefuseGame) {
        val bomb = (game.defused + 1).coerceAtMost(DefuseGame.BOMBS)
        binding.score.text = getString(R.string.mission_defuse_score, bomb, DefuseGame.BOMBS, game.secondsLeft)
        // Redessiner les fils à chaque seconde ferait perdre un appui en cours.
        if (binding.wires.tag === game.bomb) return
        binding.wires.tag = game.bomb
        binding.notice.text = requireContext().describe(game.bomb.rules)
        binding.wires.removeAllViews()
        game.bomb.wires.forEachIndexed { index, wire ->
            ViewWireBinding.inflate(layoutInflater, binding.wires, true).apply {
                name.text = getString(R.string.wire_line, index + 1, getString(wire.nameRes))
                line.setBackgroundColor(requireContext().getColor(wire.colorRes))
                root.setOnClickListener { viewModel.choose(index) }
            }
        }
    }

    private fun showAlibi(binding: FragmentMissionBinding, game: AlibiGame) {
        val question = game.question
        if (question == null) {
            binding.score.text = getString(R.string.mission_reading, game.secondsLeft)
            val identity = game.facts.entries.joinToString("\n") { (topic, value) ->
                getString(R.string.alibi_fact, getString(topic.nameRes), variant(topic, value))
            }
            showQuiz(binding, game, identity, emptyList())
        } else {
            binding.score.text = getString(R.string.mission_question_score, game.answered + 1, AlibiGame.QUESTIONS)
            showQuiz(binding, game, getString(question.topic.questionRes), question.choices.map { variant(question.topic, it) })
        }
    }

    private fun variant(topic: AlibiGame.Topic, value: Int) = resources.getStringArray(topic.variantsRes)[value]

    private fun showCheckpoint(binding: FragmentMissionBinding, game: CheckpointGame) {
        val subject = game.subject
        if (subject == null) {
            binding.score.text = getString(R.string.mission_reading, game.secondsLeft)
            showQuiz(binding, game, requireContext().describeCheckpoint(game.rules), emptyList())
        } else {
            val missesLeft = (CheckpointGame.MISTAKES_ALLOWED - game.mistakes).coerceAtLeast(0)
            binding.score.text =
                getString(R.string.mission_checkpoint_score, game.checked + 1, CheckpointGame.SUBJECTS, missesLeft)
            // Dans l'ordre de CheckpointGame.PASS et STOP.
            val choices = listOf(getString(R.string.checkpoint_pass), getString(R.string.checkpoint_stop))
            showQuiz(binding, game, requireContext().describe(subject), choices)
        }
    }

    /** Ne redessine qu'à l'étape suivante, pour ne pas perdre un appui en cours. */
    private fun showQuiz(binding: FragmentMissionBinding, game: TimedGame, statement: String, choices: List<String>) {
        val shown = game to game.step
        if (binding.choices.tag == shown) return
        binding.choices.tag = shown
        binding.statement.text = statement
        binding.choices.removeAllViews()
        choices.forEachIndexed { index, choice ->
            ViewChoiceBinding.inflate(layoutInflater, binding.choices, true).root.apply {
                text = choice
                setOnClickListener { viewModel.choose(index) }
            }
        }
    }

    private fun followSignal(binding: FragmentMissionBinding) {
        val game = binding.signal.game ?: return
        val score = getString(R.string.mission_signal_score, (game.progress * 100).toInt(), game.secondsLeft)
        if (binding.score.text.toString() != score) binding.score.text = score
        viewModel.check()
    }

    private fun showAction(binding: FragmentMissionBinding, state: MissionUiState) {
        val stage = state.stage
        val starting = stage is Stage.Briefing || stage is Stage.Lost
        binding.action.isVisible = stage !is Stage.Playing && stage !is Stage.Sending
        binding.action.isEnabled = !starting || (state.nearby && state.retrySeconds == 0)
        binding.action.text = when {
            starting && !state.nearby -> getString(R.string.mission_too_far)
            starting && state.retrySeconds > 0 -> getString(R.string.mission_retry_in, state.retrySeconds)
            stage is Stage.Lost -> getString(R.string.mission_retry)
            starting -> getString(R.string.mission_start)
            stage is Stage.Refused -> getString(R.string.mission_send_again)
            else -> getString(R.string.mission_back)
        }
        binding.action.setOnClickListener {
            when {
                starting -> viewModel.start()
                stage is Stage.Refused -> viewModel.send()
                else -> leave()
            }
        }
    }

    private fun leave() {
        findNavController().popBackStack(R.id.missionFragment, true)
    }

    companion object {
        const val HUNTER = "hunter"
        private const val UNLIT = 0.25f
    }
}
