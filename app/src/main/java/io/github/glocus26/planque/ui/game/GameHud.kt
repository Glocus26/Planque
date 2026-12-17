package io.github.glocus26.planque.ui.game

import android.content.Context
import android.os.SystemClock
import android.text.format.DateUtils
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentGameBinding
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Sensor
import io.github.glocus26.planque.domain.Timeline.Phase
import io.github.glocus26.planque.domain.Timeline.Stage
import io.github.glocus26.planque.ui.agent.iconRes
import io.github.glocus26.planque.ui.agent.powerText
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.setLeadingIcon
import io.github.glocus26.planque.ui.game.PowersState.Status
import io.github.glocus26.planque.ui.map.searchingText
import io.github.glocus26.planque.ui.mission.nameRes

/**
 * Ce qui entoure la carte en partie : le temps en haut, les actions en bas. Les phrases ne restent
 * pas à l'écran : elles passent dans la bulle du haut, une à la fois.
 */
class GameHud(
    private val binding: FragmentGameBinding,
    private val viewModel: GameViewModel,
    private val dialogs: GameDialogs,
) {
    private val context: Context = binding.root.context
    private var shown: Frame? = null

    private var hint: Int? = null
    private var brief: String? = null
    private var briefUntil = 0L

    /** Un état et ce qu'on en déduit pour tous les blocs. */
    private class Frame(val state: GameUiState, val game: GameState.Joined, val phase: Phase) {
        val role = game.self?.role ?: Role.FUGITIVE
        val hunter = role == Role.HUNTER
        val hidden = game.lobby.settings.mode == GameMode.HIDDEN
        val waiting = phase is Phase.HeadStart
        val over = phase == Phase.Over
        val hunting = phase is Phase.Hunt && state.session.running
        val capturing = hunter && hunting && state.encounters.isNotEmpty()
    }

    fun render(state: GameUiState, game: GameState.Joined, phase: Phase) {
        val frame = Frame(state, game, phase)
        shown = frame
        val newHint = hintFor(frame)
        if (newHint != hint) {
            hint = newHint
            setBrief(context.getString(newHint))
        }
        showTime(frame)
        showNote(frame)
        showCard(frame)
        showDock(frame)
        binding.menu.setOnClickListener { dialogs.menu(game, frame.over, context.getString(newHint)) }
        binding.locate.isEnabled = state.session.own != null
        binding.locate.alpha = if (state.session.own != null) 1f else 0.4f
    }

    /** Montre une phrase quelques secondes. */
    fun explain(text: String) {
        setBrief(text)
        shown?.let(::showNote)
    }

    private fun setBrief(text: String) {
        brief = text
        briefUntil = SystemClock.elapsedRealtime() + BRIEF_SHOWN_FOR
    }

    private fun showTime(frame: Frame) {
        val state = frame.state
        val role = context.getString(if (frame.hunter) R.string.role_hunter else R.string.role_fugitive)
        binding.mainLabel.text = when {
            frame.over -> context.getString(R.string.game_over)
            frame.waiting -> context.getString(R.string.game_release, role)
            else -> context.getString(R.string.game_end, role)
        }
        binding.mainLabel.setTextColor(context.getColor(if (frame.hunter) R.color.hunter else R.color.fugitive))
        binding.mainTimer.text = when {
            !frame.over -> DateUtils.formatElapsedTime(state.remainingSeconds)
            frame.game.lobby.result == Role.HUNTER -> context.getString(R.string.game_hunters_win)
            else -> context.getString(R.string.game_fugitives_win)
        }

        binding.revealChip.show(R.drawable.ic_eye, R.string.game_reveal_tip, state.nextRevealSeconds)
        val stage = state.nextStage
        when (stage) {
            Stage.MISSIONS -> R.drawable.ic_flag to R.string.stage_missions
            Stage.ZONES -> R.drawable.ic_exit to R.string.stage_zones
            Stage.ZONES_OPEN -> R.drawable.ic_exit to R.string.extraction_opens
            Stage.LAST_ZONE -> R.drawable.ic_exit to R.string.stage_last_zone
            null -> null
        }.let { look ->
            if (look == null) {
                binding.stageChip.isVisible = false
            } else {
                binding.stageChip.show(look.first, look.second, state.nextStageSeconds)
            }
        }
    }

    /** Une durée sous une icône. La toucher dit de quoi il s'agit. */
    private fun TextView.show(icon: Int, meaning: Int, seconds: Long?) {
        isVisible = seconds != null
        if (seconds == null) return
        text = DateUtils.formatElapsedTime(seconds)
        contentDescription = context.getString(meaning, text)
        setLeadingIcon(icon, CHIP_ICON)
        setOnClickListener { explain(contentDescription.toString()) }
    }

    private fun showNote(frame: Frame) {
        val state = frame.state
        val aim = when (state.aim) {
            Aim.Power -> R.string.power_aim
            is Aim.Place -> state.aim.item.kind.aimRes
            null -> null
        }
        val warning = warning(frame)
        val news = state.items.news?.let { context.describe(it, frame.role, frame.game.lobby) }
        val progress = state.items.extraction.takeUnless { frame.over }
        val (icon, text) = when {
            warning != null -> R.drawable.ic_warning to warning
            aim != null -> R.drawable.ic_target to context.getString(aim)
            news != null -> R.drawable.ic_beacon to news
            progress != null -> R.drawable.ic_exit to context.getString(
                if (progress.contested) R.string.extraction_contested else R.string.extraction_progress,
                progress.percent,
            )
            brief != null && SystemClock.elapsedRealtime() < briefUntil -> R.drawable.ic_info to brief
            frame.game.self?.isOut == true && !frame.over ->
                R.drawable.ic_lock to context.getString(R.string.game_hint_captured)
            state.session.running && state.session.own == null && !frame.over ->
                R.drawable.ic_locate to context.searchingText(state.session.satellites)
            else -> R.drawable.ic_info to null
        }
        binding.noteGlass.isVisible = text != null
        if (text == null) return
        binding.note.setTextColor(context.getColor(if (warning != null) R.color.danger else R.color.text_primary))
        binding.note.setLeadingIcon(icon, NOTE_ICON)
        if (binding.note.text.toString() != text) binding.note.text = text
    }

    private fun showCard(frame: Frame) {
        showPact(frame)
        showCaptureCode(frame)

        binding.results.isVisible = frame.over
        binding.results.setOnClickListener { dialogs.results(frame.game) }

        val mission = frame.state.items.nearby.takeUnless { frame.over }
        binding.mission.isVisible = mission != null
        mission?.let {
            binding.mission.setText(it.kind.nameRes)
            binding.mission.setOnClickListener { _ -> dialogs.openMission(it, frame.hunter) }
        }

        binding.action.isVisible = frame.capturing || (frame.over && frame.game.isHost)
        if (frame.capturing) {
            binding.action.isEnabled = true
            binding.action.text = context.getString(R.string.capture_open, frame.state.encounterSeconds)
            binding.action.setIconResource(R.drawable.ic_target)
            binding.action.setOnClickListener { dialogs.openCapture() }
        } else {
            binding.action.isEnabled = !frame.state.busy
            binding.action.setText(R.string.game_back_to_lobby)
            binding.action.icon = null
            binding.action.setOnClickListener { viewModel.stop() }
        }

        binding.card.isVisible =
            listOf(binding.pact, binding.captureCode, binding.results, binding.mission, binding.action).any { it.isVisible }
    }

    private fun showPact(frame: Frame) {
        val pact = frame.state.pact.takeUnless { frame.over }
        binding.pact.isVisible = pact != null
        if (pact == null) return
        binding.pactTitle.text =
            context.getString(R.string.pact_title, DateUtils.formatElapsedTime(frame.state.pactSeconds))
        val (gain, gainText) = context.getString(pact.gain.textRes).split('|')
        val (cost, costText) = context.getString(pact.cost.textRes).split('|')
        binding.pactGainValue.text = gain
        binding.pactGainText.text = gainText
        binding.pactCostValue.text = cost
        binding.pactCostText.text = costText
        binding.pactAccept.isEnabled = !frame.state.busy
        binding.pactRefuse.isEnabled = !frame.state.busy
        binding.pactAccept.setOnClickListener { viewModel.answerPact(true) }
        binding.pactRefuse.setOnClickListener { viewModel.answerPact(false) }
    }

    private fun showCaptureCode(frame: Frame) {
        val near = frame.state.encounters
        val code = near.firstNotNullOfOrNull { it.code }.takeIf { !frame.hunter && frame.hunting }
        binding.captureCode.isVisible = code != null
        if (code == null) return
        val names = near.mapNotNull { encounter ->
            frame.game.lobby.players.find { it.id == encounter.playerId }?.nickname
        }
        binding.captureQr.content = code.qrContent
        binding.captureTimer.text = context.getString(R.string.seconds_short, frame.state.encounterSeconds)
        binding.captureDigits.text = code.value
        binding.captureDetail.text = context.getString(R.string.capture_caught_by, names.joinToString())
    }

    private fun showDock(frame: Frame) {
        val state = frame.state
        // Le vocal vit avec le service de partie. Celui d'un camp trahirait les rôles cachés.
        binding.dockTalk.isVisible = state.session.running && (!frame.hidden || frame.waiting)

        binding.skip.isVisible = frame.waiting && frame.game.isHost
        binding.skip.isEnabled = !state.busy
        binding.skip.setOnClickListener { dialogs.confirmSkip() }

        showPowers(frame)

        // Pendant une capture, son bouton est juste au-dessus.
        binding.contact.isVisible = (frame.hunter || frame.hidden) && frame.hunting && !frame.capturing
        binding.contact.isActivated = true
        binding.contact.isEnabled = !state.busy
        binding.contact.setText(if (frame.hidden) R.string.radio_short else R.string.capture_short)
        binding.contact.contentDescription =
            context.getString(if (frame.hidden) R.string.radio_search else R.string.capture_search)
        binding.contact.setIconResource(if (frame.hidden) R.drawable.ic_radar else R.drawable.ic_target)
        binding.contact.setOnClickListener { viewModel.contact() }

        val owned = state.items.items?.owned.orEmpty()
        binding.items.isVisible = owned.isNotEmpty() && !frame.over
        if (state.aim is Aim.Place) {
            binding.items.showCancel()
        } else {
            binding.items.isEnabled = !state.busy
            binding.items.setIconResource(owned.singleOrNull()?.kind?.iconRes ?: R.drawable.ic_bag)
            binding.items.text = context.resources.getQuantityString(R.plurals.items_short, owned.size, owned.size)
            binding.items.contentDescription = context.getString(R.string.items_title)
            binding.items.setOnClickListener { dialogs.items(owned) }
        }

        binding.dock.isVisible = binding.dockButtons.children.any { it.isVisible }
    }

    private fun showPowers(frame: Frame) {
        val powers = frame.state.powers
        binding.ability.isVisible = powers != null
        binding.ultimate.isVisible = powers != null
        if (powers == null) return
        showPower(binding.ability, frame, powers.agent, ultimate = false, powers.ability)
        showPower(binding.ultimate, frame, powers.agent, ultimate = true, powers.ultimate)
        if (frame.state.aim == Aim.Power) binding.ability.showCancel()
    }

    private fun showPower(button: MaterialButton, frame: Frame, agent: Agent, ultimate: Boolean, status: Status) {
        val ran = frame.state.items.ran
        val label = when (status) {
            Status.Ready -> context.getString(if (ultimate) R.string.power_ultimate_short else R.string.power_ready_short)
            is Status.Active -> when {
                ran == null -> DateUtils.formatElapsedTime(status.seconds)
                frame.hunter && agent == Agent.RABBIT -> context.getString(R.string.power_ran_meters, ran)
                else -> context.getString(R.string.power_ran_seconds, ran)
            }
            is Status.Recharging -> DateUtils.formatElapsedTime(status.seconds)
            Status.Used -> context.getString(R.string.power_used_short)
        }
        button.text = label
        button.setIconResource(if (ultimate) R.drawable.ic_bolt else agent.iconRes)
        button.contentDescription = context.getString(
            R.string.power_described,
            context.getString(agent.powerText(frame.role, ultimate).name),
            label,
        )
        // En cours d'effet, le bouton reste vif même s'il ne sert pas. L'orange est gardé pour l'action du moment.
        button.isSelected = status is Status.Active
        button.isEnabled = status is Status.Active || (status == Status.Ready && !frame.state.busy)
        button.isClickable = status == Status.Ready
        if (status == Status.Ready) {
            button.setOnClickListener { dialogs.power(agent, frame.role, ultimate) }
        }
    }

    private fun MaterialButton.showCancel() {
        isEnabled = true
        setText(R.string.power_aim_cancel)
        contentDescription = text
        setIconResource(R.drawable.ic_close)
        setOnClickListener { viewModel.stopAiming() }
    }

    private fun hintFor(frame: Frame): Int = when (frame.phase) {
        is Phase.HeadStart -> when {
            frame.hidden -> R.string.game_hint_hidden_wait
            frame.hunter -> R.string.game_hint_wait
            else -> R.string.game_hint_hide
        }
        is Phase.Hunt -> when {
            frame.game.self?.isOut == true -> R.string.game_hint_captured
            frame.hidden -> R.string.game_hint_hidden
            !frame.hunter -> R.string.game_hint_fugitive
            frame.phase.reveal == 0 -> R.string.game_hint_before_reveal
            else -> R.string.game_hint_hunter
        }
        Phase.Over -> if (frame.game.isHost) R.string.game_hint_over_host else R.string.game_hint_over_guest
    }

    private fun warning(frame: Frame): String? {
        val state = frame.state
        val problem = when {
            state.error != null -> state.error.messageRes
            state.itemError != null -> state.itemError.messageRes
            frame.over -> null
            state.session.outsideZone -> R.string.game_outside_zone
            !frame.game.connected -> R.string.game_connecting
            else -> null
        }
        return when {
            problem != null -> context.getString(problem)
            frame.over -> null
            state.escape != null -> context.getString(
                if (state.escape.kind == Sensor.Kind.BLAST) R.string.power_blast_warning else R.string.power_confined,
                DateUtils.formatElapsedTime(state.escape.seconds),
            )
            state.retreating -> context.getString(R.string.power_retreat)
            state.hackedSeconds != null ->
                context.getString(R.string.power_hacked_warning, DateUtils.formatElapsedTime(state.hackedSeconds))
            else -> null
        }
    }

    private companion object {
        const val BRIEF_SHOWN_FOR = 8_000L
        const val CHIP_ICON = 18
        const val NOTE_ICON = 20
    }
}
