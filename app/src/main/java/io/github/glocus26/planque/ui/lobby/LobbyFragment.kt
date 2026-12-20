package io.github.glocus26.planque.ui.lobby

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentLobbyBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.VoiceState
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.CardLine
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setLeadingIcon
import io.github.glocus26.planque.ui.common.showCard
import io.github.glocus26.planque.ui.map.describe
import io.github.glocus26.planque.ui.voice.VoiceDock
import io.github.glocus26.planque.ui.voice.VoiceViewModel

/** Le salon : les deux camps face à face, et chacun choisit le sien. */
@AndroidEntryPoint
class LobbyFragment : Fragment(R.layout.fragment_lobby) {

    private val viewModel: LobbyViewModel by viewModels()
    private val voice: VoiceViewModel by viewModels()
    private val dock = VoiceDock(this, { voice }, ::explain)
    private var overlay: TeamDrawOverlay? = null

    /** Membres de Planque+ dont l'entrée a déjà été montrée. */
    private val welcomed = mutableSetOf<String>()

    /** Phrase du vocal, montrée quelques secondes à la place de ce qui manque. */
    private var explanation: String? = null
    private val forgetExplanation = Runnable {
        explanation = null
        view?.let { showStatus(FragmentLobbyBinding.bind(it), viewModel.state.value) }
    }

    private val closeDraw = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = viewModel.onDrawSeen()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentLobbyBinding.bind(view)
        binding.content.padForSystemBars()
        overlay = TeamDrawOverlay(binding.draw) {
            viewModel.onDrawSeen()
            openAgents()
        }
        binding.leave.setOnClickListener { confirmLeave() }
        binding.invite.setOnClickListener { openInvitation() }
        binding.code.setOnClickListener { openInvitation() }
        binding.shuffle.setOnClickListener { viewModel.shuffleRoles() }
        binding.voiceLeave.setOnClickListener { voice.setJoined(false) }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, closeDraw)
        collectWhileStarted(viewModel.state) { render(binding, it) }
        collectWhileStarted(voice.state) { binding.voiceLeaveGlass.isVisible = it.status != VoiceState.Status.OFF }
        dock.attach(binding.talk)
    }

    override fun onDestroyView() {
        requireView().removeCallbacks(forgetExplanation)
        explanation = null
        overlay?.stop()
        overlay = null
        super.onDestroyView()
    }

    private fun openAgents() = navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_agent)

    private fun openInvitation() = navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_invite)

    private fun openPreparation() = navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_prepare)

    private fun render(binding: FragmentLobbyBinding, state: LobbyUiState) {
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        if (state.started) {
            navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_game)
            return
        }
        val game = state.game
        binding.content.isInvisible = game == null
        if (game == null) return
        if (state.pickAgent) {
            viewModel.onAgentOpened()
            openAgents()
        }

        binding.message.isVisible = state.error != null || !game.connected
        binding.message.setText(state.error?.messageRes ?: R.string.lobby_connecting)
        binding.message.setTextColor(
            requireContext().getColor(if (state.error != null) R.color.danger else R.color.text_secondary),
        )
        showSetup(binding, game)
        showTeams(binding, game, state.busy)
        showStatus(binding, state)
        showStart(binding, state, game)

        overlay?.show(state.draw, state.draw?.let(viewModel::sinceDraw) ?: 0, game)
        closeDraw.isEnabled = overlay?.isVisible == true
    }

    private fun showSetup(binding: FragmentLobbyBinding, game: GameState.Joined) {
        val lobby = game.lobby
        val settings = lobby.settings
        binding.code.text = lobby.code.value
        binding.code.contentDescription =
            getString(R.string.lobby_code_description, lobby.code.value.toList().joinToString(" "))
        binding.setup.text = getString(R.string.setup_chip, getString(settings.mode.nameRes), settings.durationMinutes)
        binding.setup.setLeadingIcon(if (game.isHost) R.drawable.ic_settings else R.drawable.ic_info, ICON_DP)
        binding.setup.setOnClickListener { if (game.isHost) openPreparation() else showRules(game) }

        val zone = lobby.zone
        binding.zone.text = if (zone == null) getString(R.string.lobby_zone_missing) else requireContext().describe(zone)
        binding.zone.setLeadingIcon(R.drawable.ic_locate, ICON_DP)
        binding.zone.isEnabled = zone != null || game.isHost
        binding.zone.setOnClickListener {
            if (zone == null) openPreparation() else navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_zone)
        }
    }

    private fun showTeams(binding: FragmentLobbyBinding, game: GameState.Joined, busy: Boolean) {
        val teams = game.teams()
        val ownRole = game.self?.role.takeIf { game.self?.hasTeam == true }
        fun joining(role: Role): (() -> Unit)? =
            if (teams.open && ownRole != role) ({ viewModel.chooseTeam(role) }) else null

        for (view in listOf(binding.huntersTitle, binding.hunters, binding.fugitivesTitle, binding.fugitives)) {
            view.isVisible = teams.shown
        }
        binding.huntersCount.text = teams.hunters.size.toString()
        binding.fugitivesCount.text = teams.fugitives.size.toString()
        binding.hunters.showMembers(teams.hunters, Role.HUNTER, ::openPlayer, joining(Role.HUNTER))
        binding.fugitives.showMembers(teams.fugitives, Role.FUGITIVE, ::openPlayer, joining(Role.FUGITIVE))
        binding.others.showMembers(teams.others, null, ::openPlayer)
        for ((view, rows) in listOf(
            binding.hunters to teams.hunters,
            binding.fugitives to teams.fugitives,
            binding.others to teams.others,
        )) {
            rows.forEachIndexed { index, row ->
                if (row.player.profile.plus && welcomed.add(row.player.id)) view.welcome(index)
            }
        }
        binding.othersTitle.isVisible = teams.others.isNotEmpty()
        binding.othersTitle.text =
            if (teams.shown) getString(R.string.lobby_others) else getString(R.string.lobby_everyone, teams.others.size)

        val drawn = game.lobby.drawnAt != null
        binding.drawn.isVisible = drawn
        binding.drawn.setLeadingIcon(R.drawable.ic_shuffle, ICON_DP)
        binding.shuffle.isVisible = game.isHost && game.lobby.settings.mode != GameMode.HIDDEN &&
            game.lobby.players.size > 1
        binding.shuffle.isEnabled = !busy
        binding.shuffle.setText(if (drawn) R.string.lobby_redraw else R.string.lobby_shuffle)
    }

    /** Une seule phrase : ce qui manque pour lancer, ou ce que le joueur attend. */
    private fun showStatus(binding: FragmentLobbyBinding, state: LobbyUiState) {
        val game = state.game ?: return
        val lobby = game.lobby
        val self = game.self ?: return
        val classic = lobby.settings.mode == GameMode.CLASSIC
        val obstacle = lobby.obstacle
        val (text, color) = when {
            explanation != null -> explanation to R.color.text_primary
            classic && !self.hasTeam -> getString(R.string.lobby_pick_team) to R.color.warning
            lobby.zone == null && !game.isHost -> getString(R.string.lobby_host_prepares) to R.color.text_secondary
            obstacle != null -> getString(obstacle.messageRes) to R.color.warning
            lobby.settings.mode == GameMode.HIDDEN -> getString(R.string.lobby_hidden_hint) to R.color.text_secondary
            lobby.settings.mode == GameMode.INFECTED && lobby.drawnAt == null ->
                getString(R.string.lobby_infected_hint) to R.color.text_secondary
            state.readyCount < lobby.players.size ->
                getString(R.string.lobby_waiting_ready, state.readyCount, lobby.players.size) to R.color.text_secondary
            game.isHost -> getString(R.string.lobby_all_ready) to R.color.ready
            else -> getString(R.string.lobby_waiting_host) to R.color.ready
        }
        binding.statusLine.text = text
        binding.statusLine.setTextColor(requireContext().getColor(color))
    }

    private fun showStart(binding: FragmentLobbyBinding, state: LobbyUiState, game: GameState.Joined) {
        val lobby = game.lobby
        val ready = game.self?.ready == true
        val toPrepare = game.isHost && lobby.zone == null
        binding.start.setText(
            when {
                toPrepare -> R.string.prepare_open
                game.isHost -> R.string.lobby_start
                ready -> R.string.lobby_not_ready
                else -> R.string.lobby_ready
            },
        )
        binding.start.isEnabled = !state.busy && when {
            toPrepare -> true
            game.isHost -> lobby.obstacle == null
            else -> game.self?.hasTeam == true || lobby.settings.mode != GameMode.CLASSIC
        }
        binding.start.setOnClickListener {
            when {
                toPrepare -> openPreparation()
                !game.isHost -> viewModel.toggleReady()
                state.readyCount == lobby.players.size -> viewModel.start()
                else -> confirmStart()
            }
        }
    }

    private fun explain(text: String) {
        val view = view ?: return
        explanation = text
        showStatus(FragmentLobbyBinding.bind(view), viewModel.state.value)
        view.removeCallbacks(forgetExplanation)
        view.postDelayed(forgetExplanation, EXPLANATION_MILLIS)
    }

    private fun showRules(game: GameState.Joined) = requireContext().showCard(
        icon = R.drawable.ic_info,
        title = getString(game.lobby.settings.mode.nameRes),
        facts = requireContext().facts(game.lobby.settings),
        cancel = CardButton(R.string.result_close),
    )

    private fun openPlayer(row: PlayerRow) = if (row.isSelf) openAgents() else managePlayer(row)

    private fun managePlayer(row: PlayerRow) {
        val player = row.player
        val classic = viewModel.state.value.game?.lobby?.settings?.mode == GameMode.CLASSIC
        val sides = if (classic) Role.entries.filter { it != row.role } else emptyList()
        requireContext().showCard(
            icon = R.drawable.ic_person,
            title = player.nickname,
            lines = sides.map { role ->
                val hunter = role == Role.HUNTER
                CardLine(
                    icon = if (hunter) R.drawable.ic_target else R.drawable.ic_runner,
                    text = getString(if (hunter) R.string.lobby_make_hunter else R.string.lobby_make_fugitive),
                    color = role.colorRes,
                    onClick = { viewModel.setRole(player.id, role) },
                )
            } + CardLine(
                icon = R.drawable.ic_close,
                text = getString(R.string.lobby_kick),
                color = R.color.danger,
                onClick = { viewModel.kick(player.id) },
            ),
        )
    }

    private fun confirmStart() {
        requireContext().showCard(
            icon = R.drawable.ic_release,
            title = getString(R.string.lobby_start_title),
            text = getString(R.string.lobby_start_not_ready),
            cancel = CardButton(R.string.lobby_wait),
            confirm = CardButton(R.string.lobby_start_short) { viewModel.start() },
        )
    }

    private fun confirmLeave() {
        requireContext().showCard(
            icon = R.drawable.ic_exit,
            title = getString(R.string.lobby_leave_title),
            text = getString(R.string.lobby_leave_detail),
            cancel = CardButton(R.string.lobby_stay),
            confirm = CardButton(R.string.game_leave_short) { viewModel.leave() },
        )
    }

    private companion object {
        const val ICON_DP = 18
        const val EXPLANATION_MILLIS = 4_000L
    }
}
