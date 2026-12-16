package io.github.glocus26.planque.ui.game

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.doOnLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentGameBinding
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.ExtractionZone
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Sensor
import io.github.glocus26.planque.domain.Timeline.Phase
import io.github.glocus26.planque.domain.Timeline.Stage
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.access.AccessFragment
import io.github.glocus26.planque.ui.agent.PowerText
import io.github.glocus26.planque.ui.agent.powerText
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.game.PowersState.Status
import io.github.glocus26.planque.ui.map.FRANCE
import io.github.glocus26.planque.ui.map.GameMapView
import io.github.glocus26.planque.ui.map.MapEngine
import io.github.glocus26.planque.ui.map.coveredArea
import io.github.glocus26.planque.ui.mission.MissionFragment
import io.github.glocus26.planque.ui.mission.MissionViewModel
import io.github.glocus26.planque.ui.mission.nameRes
import io.github.glocus26.planque.ui.voice.VoicePanel
import io.github.glocus26.planque.ui.voice.VoiceViewModel
import javax.inject.Inject

@AndroidEntryPoint
class GameFragment : Fragment(R.layout.fragment_game) {

    @Inject lateinit var engine: MapEngine
    private val viewModel: GameViewModel by viewModels()
    private val voice: VoiceViewModel by viewModels()
    private val voicePanel = VoicePanel(this) { voice }
    private var framed = false
    private var serviceRequested = false
    private var safetyShown = false

    /** Sans elle la partie marche aussi, mais son suivi n'apparaît pas dans les notifications. */
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.start()
        if (savedInstanceState == null) askNotifications()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentGameBinding.bind(view)
        framed = false
        binding.overlay.padForSystemBars()
        setUpHeader(binding.header, R.string.app_name)
        binding.backdrop.attachTo(viewLifecycleOwner)
        binding.locate.setOnClickListener {
            viewModel.state.value.session.own?.let { own -> binding.backdrop.moveTo(own.point) }
        }
        binding.backdrop.onTap = viewModel::aimAt
        collectWhileStarted(viewModel.state) { render(binding, it) }
        voicePanel.attach(binding.voice)
    }

    override fun onDestroyView() {
        voicePanel.detach()
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        serviceRequested = false
    }

    /** Avant la destruction de la carte, qui suit le cycle de vie de la vue. */
    override fun onStop() {
        viewModel.viewpoint = view?.let { FragmentGameBinding.bind(it).backdrop.viewpoint }
        super.onStop()
    }

    private fun render(binding: FragmentGameBinding, state: GameUiState) {
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        if (state.backToLobby) {
            navigateFrom(R.id.gameFragment, R.id.action_game_to_lobby)
            return
        }
        if (state.locationMissing) {
            navigateFrom(R.id.gameFragment, R.id.action_game_to_access, bundleOf(AccessFragment.PLAYING to true))
            return
        }
        val game = state.game
        val phase = state.phase
        binding.panel.isInvisible = game == null
        if (game == null || phase == null) return
        startService(state, phase)
        showPause(binding, state, game)
        if (state.safetyUnread && !safetyShown && phase != Phase.Over) showSafety()
        showMap(binding, state, game)

        val hunter = game.self?.role == Role.HUNTER
        val hidden = game.lobby.settings.mode == GameMode.HIDDEN
        binding.header.title.setText(if (hunter) R.string.role_hunter else R.string.role_fugitive)
        binding.header.title.setTextColor(requireContext().getColor(if (hunter) R.color.hunter else R.color.fugitive))

        binding.mainLabel.setText(
            when (phase) {
                is Phase.HeadStart -> R.string.game_release
                is Phase.Hunt -> R.string.game_end
                Phase.Over -> R.string.game_over
            },
        )
        binding.mainTimer.text = when {
            phase != Phase.Over -> DateUtils.formatElapsedTime(state.remainingSeconds)
            game.lobby.result == Role.HUNTER -> getString(R.string.game_hunters_win)
            else -> getString(R.string.game_fugitives_win)
        }
        binding.reveal.isVisible = state.nextRevealSeconds != null
        binding.revealTimer.text = DateUtils.formatElapsedTime(state.nextRevealSeconds ?: 0)

        val out = game.self?.isOut == true && phase != Phase.Over
        binding.hint.setText(
            when {
                out -> R.string.game_hint_captured
                state.aim == Aim.Power -> R.string.power_aim
                state.aim is Aim.Place -> state.aim.item.kind.aimRes
                hidden && phase is Phase.HeadStart -> R.string.game_hint_hidden_wait
                hidden && phase is Phase.Hunt -> R.string.game_hint_hidden
                else -> hint(phase, hunter, game.isHost)
            },
        )
        showEncounter(binding, state, game, hunter, phase)
        showExtraction(binding, state, phase)
        showPact(binding, state, phase)
        binding.results.isVisible = phase == Phase.Over
        binding.results.setOnClickListener { showResults(game) }
        val warning = warning(state, game, phase)
        binding.warning.isVisible = warning != null
        binding.warning.text = warning

        val news = state.items.news
        binding.news.isVisible = news != null
        news?.let { binding.news.text = requireContext().describe(it, if (hunter) Role.HUNTER else Role.FUGITIVE, game.lobby) }
        showPowers(binding, state, if (hunter) Role.HUNTER else Role.FUGITIVE)
        val owned = state.items.items?.owned.orEmpty()
        binding.items.isVisible = owned.isNotEmpty() && phase != Phase.Over
        binding.items.isEnabled = !state.busy
        if (state.aim is Aim.Place) {
            binding.items.setText(R.string.power_aim_cancel)
            binding.items.setOnClickListener { viewModel.stopAiming() }
        } else {
            binding.items.text = getString(R.string.items_owned, owned.size)
            binding.items.setOnClickListener { chooseItem(owned) }
        }

        val mission = state.items.nearby
        binding.mission.isVisible = mission != null && phase != Phase.Over
        if (mission != null) {
            binding.mission.text = getString(R.string.mission_nearby, getString(mission.kind.nameRes))
            binding.mission.setOnClickListener {
                navigateFrom(
                    R.id.gameFragment,
                    R.id.action_game_to_mission,
                    bundleOf(MissionViewModel.MISSION_ID to mission.id, MissionFragment.HUNTER to hunter),
                )
            }
        }

        // Le vocal vit avec le service de partie. Celui d'un camp trahirait les rôles cachés.
        val waiting = phase is Phase.HeadStart
        binding.voice.root.isVisible = state.session.running && (!hidden || waiting)

        val over = phase == Phase.Over
        binding.action.isVisible = (over || waiting) && game.isHost
        binding.action.isEnabled = !state.busy
        binding.action.setText(if (waiting) R.string.game_skip else R.string.game_back_to_lobby)
        binding.action.setOnClickListener { if (waiting) confirmSkip() else viewModel.stop() }

        binding.locate.isEnabled = state.session.own != null
        binding.locate.alpha = if (state.session.own != null) 1f else 0.4f

        // À la fin, l'hôte a déjà le bouton de retour au salon.
        binding.leave.isVisible = !(over && game.isHost)
        binding.leave.isEnabled = !state.busy
        binding.pause.isVisible = !over
        binding.pause.isEnabled = !state.busy
        binding.pause.setOnClickListener { confirmPause() }
        binding.leave.setText(if (game.isHost) R.string.game_stop else R.string.lobby_leave)
        binding.leave.setOnClickListener { if (game.isHost) confirmStop() else confirmLeave() }
    }

    private fun showPause(binding: FragmentGameBinding, state: GameUiState, game: GameState.Joined) {
        val pause = state.pause
        binding.pauseScreen.isVisible = pause != null
        // Rien ne doit rester utilisable, ni annoncé, derrière la pause.
        binding.overlay.isVisible = pause == null
        if (pause == null) return
        val by = pause.by?.let { getString(R.string.pause_by, it) }
        val next = getString(if (pause.canResume) R.string.pause_yours else R.string.pause_wait)
        binding.pauseDetail.text = listOfNotNull(by, next).joinToString(" ")
        binding.pauseMessage.isVisible = state.error != null
        state.error?.let { binding.pauseMessage.setText(it.messageRes) }
        binding.pauseResume.isVisible = pause.canResume
        binding.pauseResume.isEnabled = !state.busy
        binding.pauseResume.setOnClickListener { viewModel.endPause() }
        binding.pauseCall.setOnClickListener { callForHelp() }
        binding.pauseLeave.setText(if (game.isHost) R.string.game_stop else R.string.lobby_leave)
        binding.pauseLeave.setOnClickListener { if (game.isHost) confirmStop() else confirmLeave() }
    }

    /** Ouvre le clavier d'appel, numéro prêt : c'est le joueur qui appelle. */
    private fun callForHelp() {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", EMERGENCY, null)))
        } catch (_: ActivityNotFoundException) {
            MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.pause_no_phone)
                .setPositiveButton(R.string.result_close, null).show()
        }
    }

    private fun confirmPause() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.pause_confirm_title)
            .setMessage(R.string.pause_confirm_detail)
            .setNegativeButton(R.string.game_continue, null)
            .setPositiveButton(R.string.pause_action) { _, _ -> viewModel.pause() }
            .show()
    }

    private fun showSafety() {
        safetyShown = true
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.rules_safety_title)
            .setMessage(R.string.rules_safety)
            .setCancelable(false)
            .setPositiveButton(R.string.safety_read) { _, _ -> viewModel.onSafetyRead() }
            .show()
    }

    private fun showEncounter(
        binding: FragmentGameBinding,
        state: GameUiState,
        game: GameState.Joined,
        hunter: Boolean,
        phase: Phase,
    ) {
        val near = state.encounters
        val hunting = phase is Phase.Hunt && state.session.running
        val hidden = game.lobby.settings.mode == GameMode.HIDDEN
        binding.contact.isVisible = (hunter || hidden) && hunting
        val capturing = hunter && near.isNotEmpty()
        binding.contact.isEnabled = capturing || !state.busy
        binding.contact.text = if (!capturing) {
            getString(if (hidden) R.string.radio_search else R.string.capture_search)
        } else {
            getString(R.string.capture_open, state.encounterSeconds)
        }
        binding.contact.setOnClickListener {
            if (!capturing) viewModel.contact() else navigateFrom(R.id.gameFragment, R.id.action_game_to_capture)
        }

        val code = near.firstNotNullOfOrNull { it.code }.takeIf { !hunter && hunting }
        binding.captureCode.isVisible = code != null
        if (code == null) return
        val names = near.mapNotNull { encounter -> game.lobby.players.find { it.id == encounter.playerId }?.nickname }
        binding.captureQr.content = code.qrContent
        binding.captureDigits.text = code.value
        binding.captureDetail.text = getString(R.string.capture_caught_by, names.joinToString(), state.encounterSeconds)
    }

    private fun showPowers(binding: FragmentGameBinding, state: GameUiState, role: Role) {
        val powers = state.powers
        binding.powers.isVisible = powers != null
        if (powers == null) return
        val ran = state.items.ran
        fun show(button: MaterialButton, ultimate: Boolean, status: Status) {
            val text = powers.agent.powerText(role, ultimate)
            val detail = when (status) {
                Status.Ready -> getString(if (ultimate) R.string.power_ultimate_ready else R.string.power_ready)
                is Status.Active -> if (ran != null) {
                    getString(if (role == Role.HUNTER && powers.agent == Agent.RABBIT) R.string.power_ran_meters else R.string.power_ran_seconds, ran)
                } else {
                    getString(R.string.power_active, DateUtils.formatElapsedTime(status.seconds))
                }
                is Status.Recharging -> getString(R.string.power_recharging, DateUtils.formatElapsedTime(status.seconds))
                Status.Used -> getString(R.string.power_used)
            }
            button.text = getString(R.string.power_button, getString(text.name), detail)
            button.isEnabled = status == Status.Ready && !state.busy
            button.setOnClickListener { confirmPower(text, ultimate) }
        }
        show(binding.ability, ultimate = false, powers.ability)
        show(binding.ultimate, ultimate = true, powers.ultimate)
        if (state.aim == Aim.Power) {
            binding.ability.setText(R.string.power_aim_cancel)
            binding.ability.isEnabled = true
            binding.ability.setOnClickListener { viewModel.stopAiming() }
        }
    }

    private fun showPact(binding: FragmentGameBinding, state: GameUiState, phase: Phase) {
        val pact = state.pact.takeIf { phase != Phase.Over }
        binding.pact.isVisible = pact != null
        if (pact == null) return
        binding.pactTitle.text = getString(R.string.pact_title, DateUtils.formatElapsedTime(state.pactSeconds))
        binding.pactGain.text = getString(R.string.pact_gain, getString(pact.gain.textRes))
        binding.pactCost.text = getString(R.string.pact_cost, getString(pact.cost.textRes))
        binding.pactAccept.isEnabled = !state.busy
        binding.pactRefuse.isEnabled = !state.busy
        binding.pactAccept.setOnClickListener { viewModel.answerPact(true) }
        binding.pactRefuse.setOnClickListener { viewModel.answerPact(false) }
    }

    private fun confirmPower(text: PowerText, ultimate: Boolean) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(text.name)
            .setMessage(text.effect)
            .setNegativeButton(R.string.item_keep, null)
            .setPositiveButton(R.string.item_use) { _, _ -> viewModel.usePower(ultimate) }
            .show()
    }

    private fun showExtraction(binding: FragmentGameBinding, state: GameUiState, phase: Phase) {
        val progress = state.items.extraction
        val now = when {
            !state.zonesOpen -> null
            progress == null ->
                getString(if (state.nextStage == null) R.string.extraction_last else R.string.extraction_open)
            progress.contested -> getString(R.string.extraction_contested, progress.percent)
            else -> getString(R.string.extraction_progress, progress.percent)
        }
        val next = state.nextStage?.let { stage ->
            val label = when (stage) {
                Stage.MISSIONS -> R.string.stage_missions
                Stage.ZONES -> R.string.stage_zones
                Stage.ZONES_OPEN -> R.string.extraction_opens
                Stage.LAST_ZONE -> R.string.stage_last_zone
            }
            getString(label, DateUtils.formatElapsedTime(state.nextStageSeconds))
        }
        val lines = listOfNotNull(now, next)
        binding.extraction.isVisible = lines.isNotEmpty() && phase != Phase.Over
        binding.extraction.text = lines.joinToString("\n")
    }

    private fun showResults(game: GameState.Joined) {
        val lobby = game.lobby
        val release = lobby.timeline?.releaseAt ?: return
        // Les meilleurs chasseurs, puis les fugitifs restés libres le plus longtemps.
        val lines = lobby.players
            .sortedWith(compareByDescending<Player> { it.catches }.thenByDescending { it.capturedAt ?: Long.MAX_VALUE })
            .map { player ->
                val captured = player.capturedAt?.let {
                    getString(R.string.result_captured, DateUtils.formatElapsedTime(((it - release) / 1000).coerceAtLeast(0)))
                }
                val free = getString(R.string.result_free).takeIf { player.role == Role.FUGITIVE && captured == null }
                val catches = if (player.catches > 0 || (captured == null && free == null)) {
                    resources.getQuantityString(R.plurals.result_catches, player.catches, player.catches)
                } else {
                    null
                }
                getString(R.string.result_line, player.nickname, listOfNotNull(captured, free, catches).joinToString())
            }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.result_title)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(R.string.result_close, null)
            .setNeutralButton(R.string.replay_open) { _, _ -> navigateFrom(R.id.gameFragment, R.id.action_game_to_replay) }
            .show()
    }

    private fun startService(state: GameUiState, phase: Phase) {
        if (state.game?.self?.role == null || state.game.self?.isOut != false || phase == Phase.Over || state.session.running || serviceRequested) return
        serviceRequested = true
        GameService.start(requireContext())
    }

    private fun showMap(binding: FragmentGameBinding, state: GameUiState, game: GameState.Joined) {
        val lobby = game.lobby
        binding.backdrop.show(lobby.zone?.outline.orEmpty())
        val names = lobby.players.associate { it.id to it.nickname }
        val role = game.self?.role ?: Role.FUGITIVE
        val hidden = lobby.settings.mode == GameMode.HIDDEN
        val opponent = if (role == Role.HUNTER) Role.FUGITIVE else Role.HUNTER
        val traps = state.items.items?.traps.orEmpty()
        binding.backdrop.showTrails(traps.map { GameMapView.Trail(it.path, if (it.ours) role else opponent) })
        binding.hack.isVisible = state.hackedSeconds != null
        binding.backdrop.showSignatures(
            lobby.signatures.mapNotNull { signature ->
                names[signature.playerId]?.let { name ->
                    GameMapView.Area(Zone.Circle(signature.center, signature.radiusMeters), name, Role.FUGITIVE.takeUnless { hidden })
                }
            } + state.items.contacts.map { contact ->
                val name = contact.playerId?.let(names::get) ?: getString(R.string.radar_contact)
                val label = when {
                    contact.role == Role.HUNTER -> getString(R.string.flare_hunter, name)
                    contact.role == Role.FUGITIVE -> getString(R.string.flare_fugitive, name)
                    contact.minutesAgo != null -> getString(R.string.trail_contact, name, contact.minutesAgo)
                    else -> name
                }
                GameMapView.Area(contact.area, label, contact.role ?: opponent)
            } + state.sensors.map { sensor ->
                val ringing = sensor.id in state.items.ringing
                val label = when {
                    sensor.kind == Sensor.Kind.CONFINEMENT -> R.string.power_confine
                    sensor.kind == Sensor.Kind.BLAST -> R.string.trap_blast
                    sensor.kind == Sensor.Kind.RETREAT -> R.string.trap_retreat
                    sensor.kind == Sensor.Kind.RALLY -> R.string.item_rally
                    ringing -> R.string.sensor_ringing
                    role == Role.HUNTER == sensor.ours -> R.string.power_camera
                    else -> R.string.power_alarm
                }
                // Une alarme qui sonne prend la couleur de l'intrus.
                GameMapView.Area(sensor.area, getString(label), if (sensor.ours == ringing) opponent else role)
            } + traps.filter { it.path.size == 1 }.map { trap ->
                val area = Zone.Circle(trap.path.single(), CHARGE_RADIUS)
                GameMapView.Area(area, getString(R.string.trap_charge), if (trap.ours) role else opponent)
            } + listOfNotNull(state.items.observed?.let { GameMapView.Area(it, "", role) }) +
                state.items.items?.zones.orEmpty().filterNot { it.ruledOut }.map {
                    val circle = Zone.Circle(it.point, ExtractionZone.RADIUS_METERS)
                    val label = if (state.zonesOpen) R.string.extraction_zone else R.string.extraction_zone_closed
                    GameMapView.Area(circle, getString(label), role = null)
                },
        )
        binding.backdrop.showItems(
            state.items.items?.onMap.orEmpty().map { GameMapView.Spot(it.point, getString(it.kind.nameRes)) } +
                state.items.items?.missions.orEmpty()
                    .map { GameMapView.Spot(it.point, getString(it.kind.nameRes), ring = true) },
        )
        val teammates = state.session.teammates.mapNotNull { (id, teammate) ->
            names[id]?.let { GameMapView.Marker(teammate.point, it, role, own = false) }
        }
        val own = state.session.own?.let { GameMapView.Marker(it.point, "", role, own = true) }
        binding.backdrop.showMarkers(teammates + listOfNotNull(own))

        if (framed) return
        framed = true
        viewModel.viewpoint?.let {
            binding.backdrop.restore(it)
            return
        }
        binding.panel.doOnLayout {
            binding.backdrop.frame(
                lobby.zone?.bounds ?: FRANCE,
                coveredArea(binding.backdrop, binding.header.root, binding.panel),
                animate = false,
            )
        }
    }

    private fun hint(phase: Phase, hunter: Boolean, isHost: Boolean): Int = when (phase) {
        is Phase.HeadStart -> if (hunter) R.string.game_hint_wait else R.string.game_hint_hide
        is Phase.Hunt -> when {
            !hunter -> R.string.game_hint_fugitive
            phase.reveal == 0 -> R.string.game_hint_before_reveal
            else -> R.string.game_hint_hunter
        }
        Phase.Over -> if (isHost) R.string.game_hint_over_host else R.string.game_hint_over_guest
    }

    private fun warning(state: GameUiState, game: GameState.Joined, phase: Phase): String? {
        val problem = problem(state, game, phase)
        return when {
            problem != null -> getString(problem)
            phase == Phase.Over -> null
            state.escape != null -> getString(
                if (state.escape.kind == Sensor.Kind.BLAST) R.string.power_blast_warning else R.string.power_confined,
                DateUtils.formatElapsedTime(state.escape.seconds),
            )
            state.retreating -> getString(R.string.power_retreat)
            state.hackedSeconds != null ->
                getString(R.string.power_hacked_warning, DateUtils.formatElapsedTime(state.hackedSeconds))
            else -> null
        }
    }

    private fun problem(state: GameUiState, game: GameState.Joined, phase: Phase): Int? = when {
        state.error != null -> state.error.messageRes
        state.itemError != null -> state.itemError.messageRes
        phase == Phase.Over -> null
        state.session.outsideZone -> R.string.game_outside_zone
        !game.connected -> R.string.game_connecting
        else -> null
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotifications.launch(permission)
    }

    private fun chooseItem(owned: List<Item>) {
        if (owned.size == 1) return confirmUse(owned.single())
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.items_title)
            .setItems(owned.map { getString(it.kind.nameRes) }.toTypedArray()) { _, index -> confirmUse(owned[index]) }
            .show()
    }

    private fun confirmUse(item: Item) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(item.kind.nameRes)
            .setMessage(item.kind.effectRes)
            .setNegativeButton(R.string.item_keep, null)
            .setPositiveButton(R.string.item_use) { _, _ -> viewModel.use(item) }
            .show()
    }

    private fun confirmSkip() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.game_skip_title)
            .setMessage(R.string.game_skip_detail)
            .setNegativeButton(R.string.game_skip_wait, null)
            .setPositiveButton(R.string.game_skip) { _, _ -> viewModel.skipHeadStart() }
            .show()
    }

    private fun confirmStop() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.game_stop_title)
            .setMessage(R.string.game_stop_detail)
            .setNegativeButton(R.string.game_continue, null)
            .setPositiveButton(R.string.game_stop) { _, _ -> viewModel.stop() }
            .show()
    }

    private fun confirmLeave() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.lobby_leave_title)
            .setMessage(R.string.game_leave_detail)
            .setNegativeButton(R.string.lobby_stay, null)
            .setPositiveButton(R.string.lobby_leave) { _, _ -> viewModel.leave() }
            .show()
    }

    private companion object {
        /** Numéro d'urgence européen. */
        const val EMERGENCY = "112"
        const val CHARGE_RADIUS = 20
    }
}
