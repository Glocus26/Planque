package io.github.glocus26.planque.ui.mission

import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.getSystemService
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentMissionBinding
import io.github.glocus26.planque.databinding.ViewCardLineBinding
import io.github.glocus26.planque.databinding.ViewChoiceBinding
import io.github.glocus26.planque.databinding.ViewPulseDigitBinding
import io.github.glocus26.planque.databinding.ViewPulseKeyBinding
import io.github.glocus26.planque.databinding.ViewWireBinding
import io.github.glocus26.planque.domain.AlibiGame
import io.github.glocus26.planque.domain.CheckpointGame
import io.github.glocus26.planque.domain.CircuitGame
import io.github.glocus26.planque.domain.DefuseGame
import io.github.glocus26.planque.domain.DynamoGame
import io.github.glocus26.planque.domain.MiniGame
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.NitroGame
import io.github.glocus26.planque.domain.PulseGame
import io.github.glocus26.planque.domain.QuestionGame
import io.github.glocus26.planque.domain.SafeGame
import io.github.glocus26.planque.domain.SequenceGame
import io.github.glocus26.planque.domain.SignalGame
import io.github.glocus26.planque.domain.SyncGame
import io.github.glocus26.planque.domain.TimedGame
import io.github.glocus26.planque.domain.TraceGame
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setLeadingIcon
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.mission.MissionUiState.Stage

@AndroidEntryPoint
class MissionFragment : Fragment(R.layout.fragment_mission) {

    private val viewModel: MissionViewModel by viewModels()
    private var motion: MotionReader? = null
    private var felt: Int? = null
    private var shownStage: Any? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentMissionBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.mission_title)
        shownStage = null
        binding.purpose.setLeadingIcon(R.drawable.ic_trophy, 22)
        pads(binding).forEachIndexed { index, pad ->
            pad.contentDescription = getString(R.string.mission_pad, index + 1)
            pad.setOnClickListener { viewModel.press(index) }
        }
        binding.sync.onChanged = {
            binding.sync.game?.let { showScore(binding, it) }
            viewModel.check()
        }
        binding.safe.onTurned = { binding.safe.game?.let { showSafe(binding, it) } }
        binding.safeTry.setOnClickListener {
            binding.safe.tryNumber()
            binding.safe.game?.let { showSafe(binding, it) }
            viewModel.check()
        }
        binding.answerSend.setOnClickListener { viewModel.answer(binding.answer.text.toString()) }
        binding.answer.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) viewModel.answer(binding.answer.text.toString()) }
        }
        binding.circuit.onTurn = viewModel::choose
        setUpPulse(binding)
        setUpMotion(binding)
        // Pendant le dessin, l'écran ne doit pas changer : la suite attend la fin de l'image.
        for (frame in listOf(binding.signal, binding.nitro, binding.dynamo, binding.trace)) {
            frame.onAdvanced = { frame.post { follow(binding) } }
        }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    override fun onDestroyView() {
        motion = null
        requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        super.onDestroyView()
    }

    private fun setUpMotion(binding: FragmentMissionBinding) {
        val reader = MotionReader(requireContext())
        viewLifecycleOwner.lifecycle.addObserver(reader)
        binding.nitro.motion = reader
        binding.dynamo.motion = reader
        binding.trace.motion = reader
        motion = reader
    }

    private fun setUpPulse(binding: FragmentMissionBinding) {
        repeat(PulseGame.LENGTH) { ViewPulseDigitBinding.inflate(layoutInflater, binding.pulseCode, true) }
        for (digit in 1..PulseGame.HIGHEST) {
            ViewPulseKeyBinding.inflate(layoutInflater, binding.pulseKeys, true).root.apply {
                text = digit.toString()
                setOnClickListener { viewModel.enterDigit(digit) }
            }
        }
        binding.pulseErase.setOnClickListener { viewModel.eraseDigit() }
        binding.pulseReplay.setOnClickListener { viewModel.hearAgain() }
    }

    private fun pads(binding: FragmentMissionBinding) = listOf(binding.pad1, binding.pad2, binding.pad3, binding.pad4)

    private fun render(binding: FragmentMissionBinding, state: MissionUiState) {
        val mission = state.mission
        if (mission == null) {
            leave()
            return
        }
        val stage = state.stage
        binding.header.title.setText(if (state.training) R.string.training_title else mission.kind.nameRes)
        binding.purpose.setText(mission.kind.purposeRes(hunter = arguments?.getBoolean(HUNTER) == true))
        binding.purpose.isVisible = stage is Stage.Briefing && !state.training
        val question = state.question.takeIf { mission.kind == Mission.Kind.SPECIAL }
        showHero(binding, mission, stage, question)
        val game = (stage as? Stage.Playing)?.game
        // La question se lit avant de partir la chercher, puis en répondant.
        binding.hero.isVisible = game == null || game == QuestionGame
        showGame(binding, state, game)
        showAction(binding, state)
        if (shownStage != stage::class) {
            if (shownStage != null) pop(binding.heroIcon)
            shownStage = stage::class
        }
    }

    private fun showHero(binding: FragmentMissionBinding, mission: Mission, stage: Stage, question: String?) {
        val name = getString(mission.challenge.nameRes)
        when (stage) {
            Stage.Briefing, is Stage.Playing ->
                hero(binding, mission.challenge.iconRes, R.color.item, name, question ?: getString(mission.challenge.rulesRes))
            Stage.Lost ->
                hero(binding, R.drawable.ic_close, R.color.danger, getString(R.string.mission_missed), getString(mission.challenge.lostRes))
            Stage.Sending ->
                hero(binding, mission.challenge.iconRes, R.color.item, getString(R.string.mission_won), getString(R.string.mission_sending))
            is Stage.Refused ->
                hero(binding, R.drawable.ic_warning, R.color.warning, getString(R.string.mission_not_saved), getString(stage.error.missionRes))
            is Stage.Won -> {
                val reward = getString(stage.reward.messageRes)
                val text = if (stage.clue) getString(R.string.reward_with_clue, reward) else reward
                hero(binding, R.drawable.ic_trophy, R.color.ready, getString(R.string.mission_won), text)
            }
            is Stage.Practiced ->
                hero(binding, R.drawable.ic_trophy, R.color.ready, getString(R.string.mission_won), getString(R.string.training_won, stage.seconds))
            Stage.Taken ->
                hero(binding, R.drawable.ic_flag, R.color.text_secondary, getString(R.string.mission_too_late), getString(R.string.mission_taken))
        }
    }

    private fun hero(
        binding: FragmentMissionBinding, @DrawableRes icon: Int, @ColorRes tint: Int, title: String, text: String,
    ) {
        val color = requireContext().getColor(tint)
        binding.heroIcon.setImageResource(icon)
        binding.heroIcon.imageTintList = ColorStateList.valueOf(color)
        binding.heroIcon.background =
            HexagonDrawable(requireContext(), ColorUtils.setAlphaComponent(color, 0x2E), color, borderDp = 2f)
        binding.challenge.text = title
        binding.message.text = text
    }

    private fun pop(view: View) {
        view.scaleX = 0.7f
        view.scaleY = 0.7f
        view.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(2.5f)).start()
    }

    private fun showGame(binding: FragmentMissionBinding, state: MissionUiState, game: MiniGame?) {
        binding.content.keepScreenOn = game != null
        followMotion(game)
        binding.sync.isVisible = game is SyncGame
        binding.sync.game = game as? SyncGame
        binding.signal.isVisible = game is SignalGame
        binding.signal.game = game as? SignalGame
        binding.nitro.isVisible = game is NitroGame
        binding.nitro.game = game as? NitroGame
        binding.dynamo.isVisible = game is DynamoGame
        binding.dynamo.game = game as? DynamoGame
        binding.trace.isVisible = game is TraceGame
        binding.trace.game = game as? TraceGame
        binding.circuit.isVisible = game is CircuitGame
        binding.circuit.board = (game as? CircuitGame)?.board
        binding.sequence.isVisible = game is SequenceGame
        binding.pulse.isVisible = game is PulseGame
        binding.safe.isVisible = game is SafeGame
        binding.safe.game = game as? SafeGame
        binding.safeTry.isVisible = game is SafeGame
        binding.defuse.isVisible = game is DefuseGame
        binding.quiz.isVisible = game is AlibiGame || game is CheckpointGame
        binding.questionForm.isVisible = game == QuestionGame
        showScore(binding, game)
        hint(binding, null)
        when (game) {
            is SequenceGame -> {
                hint(binding, getString(if (state.showing) R.string.mission_sequence_watch else R.string.mission_sequence_repeat))
                pads(binding).forEachIndexed { index, pad ->
                    pad.isEnabled = !state.showing
                    pad.alpha = if (!state.showing || state.litPad == index) 1f else UNLIT
                }
            }
            is PulseGame -> showPulse(binding, state, game)
            is SafeGame -> showSafe(binding, game)
            is DefuseGame -> showBomb(binding, game)
            is AlibiGame -> showAlibi(binding, game)
            is CheckpointGame -> showCheckpoint(binding, game)
            is TraceGame -> follow(binding)
            is SyncGame, is SignalGame, is NitroGame, is DynamoGame, is CircuitGame, QuestionGame, null -> Unit
        }
    }

    /** Un téléphone qu'on penche ou qu'on secoue ferait tourner l'écran. */
    private fun followMotion(game: MiniGame?) {
        val need = when (game) {
            is NitroGame, is DynamoGame -> MotionReader.Need.MOTION
            is TraceGame -> MotionReader.Need.HEADING
            else -> null
        }
        motion?.need = need
        requireActivity().requestedOrientation =
            if (need == null) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }

    private fun showScore(binding: FragmentMissionBinding, game: MiniGame?) {
        val score = game?.score()
        binding.status.isVisible = score != null
        if (score == null) return
        binding.pips.show(score.done, score.steps)
        chip(binding.lives, score.lives?.toString(), R.drawable.ic_heart, urgent = score.lives == 1)
        chip(binding.clock, score.seconds?.toString(), R.drawable.ic_clock, urgent = score.seconds != null && score.seconds <= URGENT)
        binding.status.contentDescription = listOfNotNull(
            getString(R.string.mission_status_steps, score.done, score.steps).takeIf { score.steps > 0 },
            score.lives?.let { resources.getQuantityString(R.plurals.mission_status_lives, it, it) },
            score.seconds?.let { getString(R.string.mission_status_seconds, it) },
        ).joinToString()
    }

    private fun chip(view: TextView, text: String?, @DrawableRes icon: Int, urgent: Boolean) {
        view.isVisible = text != null
        // Appelé à chaque image : ne rien refaire si rien ne change.
        if (text == null || (view.text.toString() == text && view.isActivated == urgent)) return
        view.text = text
        view.isActivated = urgent
        view.setTextColor(requireContext().getColor(if (urgent) R.color.danger else R.color.text_primary))
        view.setLeadingIcon(icon, 15)
    }

    private fun hint(binding: FragmentMissionBinding, text: String?) {
        binding.hint.isVisible = text != null
        if (text != null && binding.hint.text.toString() != text) binding.hint.text = text
    }

    private fun showPulse(binding: FragmentMissionBinding, state: MissionUiState, game: PulseGame) {
        hint(binding, getString(if (state.showing) R.string.mission_pulse_listen else R.string.mission_pulse_enter))
        binding.pulseCode.children.forEachIndexed { index, view ->
            (view as TextView).text = game.entered.getOrNull(index)?.toString().orEmpty()
            view.isSelected = state.showing && state.litPad == index
        }
        binding.pulseKeys.children.forEach { it.isEnabled = !state.showing }
        binding.pulseErase.isEnabled = !state.showing && game.entered.isNotEmpty()
        binding.pulseReplay.isEnabled = !state.showing && game.replaysLeft > 0
        binding.pulseReplay.text = getString(R.string.mission_pulse_replay, game.replaysLeft)
        val digit = state.litPad.takeIf { state.showing }
        if (digit != null && digit != felt) buzz(game.code[digit])
        felt = digit
    }

    private fun buzz(beats: Int) {
        val rhythm = longArrayOf(0) + LongArray(beats * 2 - 1) { if (it % 2 == 0) PulseGame.BEAT else PulseGame.REST }
        requireContext().getSystemService<Vibrator>()?.vibrate(VibrationEffect.createWaveform(rhythm, -1))
    }

    private fun showSafe(binding: FragmentMissionBinding, game: SafeGame) {
        showScore(binding, game)
        binding.safeTry.text = getString(R.string.mission_safe_try, game.number)
    }

    private fun showBomb(binding: FragmentMissionBinding, game: DefuseGame) {
        // Redessiner les fils à chaque seconde ferait perdre un appui en cours.
        if (binding.wires.tag === game.bomb) return
        binding.wires.tag = game.bomb
        binding.notice.text = requireContext().describe(game.bomb.rules)
        binding.wires.removeAllViews()
        game.bomb.wires.forEachIndexed { index, wire ->
            ViewWireBinding.inflate(layoutInflater, binding.wires, true).apply {
                number.text = (index + 1).toString()
                name.setText(wire.nameRes)
                line.color = requireContext().getColor(wire.colorRes)
                root.contentDescription = getString(R.string.wire_line, index + 1, getString(wire.nameRes))
                root.setOnClickListener { viewModel.choose(index) }
            }
        }
    }

    private fun showAlibi(binding: FragmentMissionBinding, game: AlibiGame) {
        val question = game.question
        if (question == null) {
            hint(binding, getString(R.string.mission_reading))
            if (!isNewStep(binding, game)) return
            binding.statement.isVisible = false
            game.facts.forEach { (topic, value) ->
                addLine(binding, topic.iconRes, variant(topic, value), getString(topic.nameRes))
            }
        } else if (isNewStep(binding, game)) {
            showQuestion(binding, getString(question.topic.questionRes), question.choices.map { variant(question.topic, it) })
        }
    }

    private fun variant(topic: AlibiGame.Topic, value: Int) = resources.getStringArray(topic.variantsRes)[value]

    private fun showCheckpoint(binding: FragmentMissionBinding, game: CheckpointGame) {
        val subject = game.subject
        binding.subject.isVisible = subject != null
        if (subject == null) {
            hint(binding, getString(R.string.mission_reading))
            if (!isNewStep(binding, game)) return
            binding.statement.isVisible = false
            requireContext().describeCheckpoint(game.rules).forEach { addLine(binding, R.drawable.ic_stop, it) }
        } else if (isNewStep(binding, game)) {
            binding.subject.subject = subject
            binding.subject.contentDescription = requireContext().describe(subject)
            // Dans l'ordre de CheckpointGame.PASS et STOP.
            showQuestion(binding, null, listOf(getString(R.string.checkpoint_pass), getString(R.string.checkpoint_stop)))
        }
    }

    /** Vrai seulement à l'étape suivante : redessiner à chaque seconde ferait perdre un appui en cours. */
    private fun isNewStep(binding: FragmentMissionBinding, game: TimedGame): Boolean {
        val shown = game to game.step
        if (binding.choices.tag == shown) return false
        binding.choices.tag = shown
        binding.choices.removeAllViews()
        binding.subject.isVisible = game is CheckpointGame && game.subject != null
        return true
    }

    private fun addLine(binding: FragmentMissionBinding, @DrawableRes icon: Int, text: String, detail: String? = null) {
        ViewCardLineBinding.inflate(layoutInflater, binding.choices, true).apply {
            lineIcon.setImageResource(icon)
            lineIcon.imageTintList = ColorStateList.valueOf(requireContext().getColor(R.color.item))
            lineText.text = text
            lineDetail.isVisible = detail != null
            lineDetail.text = detail
        }
    }

    private fun showQuestion(binding: FragmentMissionBinding, statement: String?, choices: List<String>) {
        binding.statement.isVisible = statement != null
        binding.statement.text = statement
        choices.forEachIndexed { index, choice ->
            ViewChoiceBinding.inflate(layoutInflater, binding.choices, true).root.apply {
                text = choice
                setOnClickListener { viewModel.choose(index) }
            }
        }
    }

    /** Après chaque image d'un jeu qui avance tout seul. */
    private fun follow(binding: FragmentMissionBinding) {
        val game = (viewModel.state.value.stage as? Stage.Playing)?.game ?: return
        if (view == null) return
        showScore(binding, game)
        if (game is TraceGame) {
            hint(binding, getString(if (game.lock > 0) R.string.mission_trace_hold else R.string.mission_trace_turn))
        }
        viewModel.check()
    }

    private fun showAction(binding: FragmentMissionBinding, state: MissionUiState) {
        val stage = state.stage
        val starting = stage is Stage.Briefing || stage is Stage.Lost || stage is Stage.Practiced
        // Sa place reste gardée pendant l'envoi, pour que la fenêtre ne saute pas.
        binding.action.visibility = when (stage) {
            is Stage.Playing -> View.GONE
            Stage.Sending -> View.INVISIBLE
            else -> View.VISIBLE
        }
        binding.action.isEnabled = !starting || (state.nearby && state.retrySeconds == 0)
        binding.action.text = when {
            starting && !state.nearby -> getString(R.string.mission_too_far)
            starting && state.retrySeconds > 0 -> getString(R.string.mission_retry_in, state.retrySeconds)
            stage is Stage.Lost || stage is Stage.Practiced -> getString(R.string.mission_retry)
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
        private const val UNLIT = 0.22f
        private const val URGENT = 10
    }
}
