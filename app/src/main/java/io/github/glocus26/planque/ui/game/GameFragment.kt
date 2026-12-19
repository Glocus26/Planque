package io.github.glocus26.planque.ui.game

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentGameBinding
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Timeline.Phase
import io.github.glocus26.planque.ui.access.AccessFragment
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.map.FRANCE
import io.github.glocus26.planque.ui.map.MapEngine
import io.github.glocus26.planque.ui.map.coveredArea
import io.github.glocus26.planque.ui.map.declinationAt
import io.github.glocus26.planque.ui.map.facings
import io.github.glocus26.planque.ui.voice.VoiceDock
import io.github.glocus26.planque.ui.voice.VoiceViewModel
import javax.inject.Inject

@AndroidEntryPoint
class GameFragment : Fragment(R.layout.fragment_game) {

    @Inject lateinit var engine: MapEngine
    private val viewModel: GameViewModel by viewModels()
    private val voice: VoiceViewModel by viewModels()
    private val voiceDock = VoiceDock(this, { voice }) { hud?.explain(it) }
    private val dialogs by lazy { GameDialogs(this, viewModel, voiceDock) }
    private var hud: GameHud? = null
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
        binding.backdrop.attachTo(viewLifecycleOwner)
        binding.locate.setOnClickListener {
            viewModel.state.value.session.own?.let { own -> binding.backdrop.moveTo(own.point) }
        }
        binding.north.setOnClickListener { binding.backdrop.faceNorth() }
        binding.backdrop.onBearing = { bearing ->
            binding.northGlass.isVisible = bearing != 0f
            binding.north.rotation = -bearing
        }
        binding.backdrop.onTap = viewModel::aimAt
        val hud = GameHud(binding, viewModel, dialogs)
        this.hud = hud
        collectWhileStarted(viewModel.state) { render(binding, hud, it) }
        collectWhileStarted(requireContext().facings()) { degrees ->
            val own = viewModel.state.value.session.own ?: return@collectWhileStarted
            binding.backdrop.showFacing(degrees + declinationAt(own.point))
        }
        voiceDock.attach(binding.dockTalk)
    }

    override fun onDestroyView() {
        hud = null
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        serviceRequested = false
        viewModel.onScreen(true)
    }

    /** Avant la destruction de la carte, qui suit le cycle de vie de la vue. */
    override fun onStop() {
        viewModel.onScreen(false)
        viewModel.viewpoint = view?.let { FragmentGameBinding.bind(it).backdrop.viewpoint }
        super.onStop()
    }

    private fun render(binding: FragmentGameBinding, hud: GameHud, state: GameUiState) {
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
        binding.top.isInvisible = game == null
        binding.panel.isInvisible = game == null
        if (game == null || phase == null) return
        startService(state, phase)
        showPause(binding, state, game)
        if (state.caged) {
            viewModel.onCageShown()
            // En Infecté, la capture a déjà changé son camp.
            val infected = getString(R.string.prison_infected).takeIf { game.self?.role == Role.HUNTER }
            binding.prison.close(getString(R.string.prison_title), infected)
        }
        if (state.safetyUnread && !safetyShown && phase != Phase.Over) {
            safetyShown = true
            dialogs.safety()
        }
        hud.render(state, game, phase)
        showMap(binding, state, game)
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
        binding.pauseCall.setOnClickListener { dialogs.callForHelp() }
        binding.pauseLeave.setText(if (game.isHost) R.string.game_stop else R.string.lobby_leave)
        binding.pauseLeave.setOnClickListener { dialogs.stopOrLeave(game.isHost) }
    }

    private fun startService(state: GameUiState, phase: Phase) {
        if (state.game?.self?.role == null || state.game.self?.isOut != false || phase == Phase.Over || state.session.running || serviceRequested) return
        serviceRequested = true
        GameService.start(requireContext())
    }

    private fun showMap(binding: FragmentGameBinding, state: GameUiState, game: GameState.Joined) {
        binding.hack.isVisible = state.hackedSeconds != null
        binding.backdrop.showGame(state, game)
        if (framed) return
        framed = true
        viewModel.viewpoint?.let {
            binding.backdrop.restore(it)
            return
        }
        binding.panel.doOnLayout {
            binding.backdrop.frame(
                game.lobby.zone?.bounds ?: FRANCE,
                coveredArea(binding.backdrop, binding.top, binding.panel),
                animate = false,
            )
        }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotifications.launch(permission)
    }
}
