package io.github.glocus26.planque.ui.lobby

import android.os.Bundle
import android.view.View
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentLobbyBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.agent.nameRes
import io.github.glocus26.planque.ui.agent.styleRes
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.CardLine
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.common.showCard
import io.github.glocus26.planque.ui.map.describe
import io.github.glocus26.planque.ui.voice.VoicePanel
import io.github.glocus26.planque.ui.voice.VoiceViewModel

@AndroidEntryPoint
class LobbyFragment : Fragment(R.layout.fragment_lobby) {

    private val viewModel: LobbyViewModel by viewModels()
    private val voice: VoiceViewModel by viewModels()
    private val voicePanel = VoicePanel(this) { voice }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentLobbyBinding.bind(view)
        val players = PlayerAdapter(::managePlayer)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.lobby_title)
        binding.players.adapter = players
        binding.players.itemAnimator = null
        binding.invite.setOnClickListener { navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_invite) }
        binding.agentRow.setOnClickListener { navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_agent) }
        binding.settingsRow.setOnClickListener { navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_settings) }
        binding.zoneRow.setOnClickListener {
            val chosen = viewModel.state.value.game?.lobby?.zone != null
            navigateFrom(
                R.id.lobbyFragment,
                if (chosen) R.id.action_lobby_to_zone else R.id.action_lobby_to_zone_editor,
            )
        }
        binding.specialRow.setOnClickListener { navigateFrom(R.id.lobbyFragment, R.id.action_lobby_to_special) }
        binding.shuffle.setOnClickListener { viewModel.shuffleRoles() }
        binding.actions.leave.setOnClickListener { confirmLeave() }
        collectWhileStarted(viewModel.state) { render(binding, players, it) }
        voicePanel.attach(binding.voice)
    }

    override fun onDestroyView() {
        voicePanel.detach()
        super.onDestroyView()
    }

    private fun render(binding: FragmentLobbyBinding, players: PlayerAdapter, state: LobbyUiState) {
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
        val lobby = game.lobby

        binding.code.text = lobby.code.value
        binding.code.contentDescription = lobby.code.value.toList().joinToString(" ")
        binding.connection.isVisible = !game.connected
        binding.message.isVisible = state.error != null
        state.error?.let { binding.message.setText(it.messageRes) }

        val agent = game.self?.agent
        binding.agentSummary.text = if (agent == null) {
            getString(R.string.agent_random)
        } else {
            getString(R.string.agent_summary, getString(agent.nameRes), getString(agent.styleRes))
        }

        binding.settingsSummary.text = summary(lobby.settings)
        binding.settingsRow.isEnabled = game.isHost
        binding.settingsRow.isClickable = game.isHost
        binding.settingsChevron.isVisible = game.isHost

        val zoneOpens = lobby.zone != null || game.isHost
        binding.zoneSummary.text = zoneSummary(lobby.zone, state.offlineMap, game.isHost)
        binding.zoneRow.isEnabled = zoneOpens
        binding.zoneRow.isClickable = zoneOpens
        binding.zoneChevron.isVisible = zoneOpens

        binding.specialRow.isVisible = game.isHost
        binding.specialRow.isEnabled = lobby.zone != null
        binding.specialSummary.setText(
            when {
                lobby.zone == null -> R.string.special_needs_zone
                lobby.settings.specialMission -> R.string.special_ready
                else -> R.string.special_none
            },
        )

        binding.playersTitle.text = getString(
            R.string.lobby_players,
            lobby.players.size,
            state.readyCount,
        )
        binding.shuffle.isVisible = game.isHost && lobby.players.size > 1 && lobby.settings.mode == GameMode.CLASSIC
        binding.shuffle.isEnabled = !state.busy
        binding.playersHint.isVisible = game.isHost || lobby.settings.mode != GameMode.CLASSIC
        binding.playersHint.setText(
            when (lobby.settings.mode) {
                GameMode.CLASSIC -> R.string.lobby_players_hint
                GameMode.INFECTED -> R.string.lobby_infected_hint
                GameMode.HIDDEN -> R.string.lobby_hidden_hint
            },
        )
        players.submitList(game.playerRows())

        val ready = game.self?.ready == true
        binding.actions.ready.setText(
            when {
                game.isHost -> R.string.lobby_start
                ready -> R.string.lobby_not_ready
                else -> R.string.lobby_ready
            },
        )
        binding.actions.ready.setOnClickListener {
            when {
                !game.isHost -> viewModel.toggleReady()
                state.readyCount == lobby.players.size -> viewModel.start()
                else -> confirmStart()
            }
        }
        binding.actions.ready.isEnabled = !state.busy
        binding.actions.leave.isEnabled = !state.busy
    }

    private fun summary(settings: GameSettings): String = getString(
        R.string.lobby_settings_summary,
        getString(settings.mode.nameRes),
        settings.durationMinutes,
        settings.headStartMinutes,
        settings.revealMinutes,
        settings.itemCount,
        settings.missionCount,
    )

    private fun zoneSummary(zone: Zone?, map: OfflineMapStatus, isHost: Boolean): String {
        if (zone == null) return getString(if (isHost) R.string.zone_to_choose else R.string.zone_not_chosen)
        return listOfNotNull(requireContext().describe(zone), requireContext().describe(map)).joinToString("\n")
    }

    private fun managePlayer(row: PlayerRow) {
        val player = row.player
        val actions = buildList {
            when (row.role) {
                Role.HUNTER -> add(R.string.lobby_make_fugitive to { viewModel.setRole(player.id, Role.FUGITIVE) })
                Role.FUGITIVE -> add(R.string.lobby_make_hunter to { viewModel.setRole(player.id, Role.HUNTER) })
                null -> Unit
            }
            if (!row.isSelf) add(R.string.lobby_kick to { viewModel.kick(player.id) })
        }
        requireContext().showCard(
            icon = R.drawable.ic_person,
            title = player.nickname,
            lines = actions.map { (label, action) ->
                val kick = label == R.string.lobby_kick
                CardLine(
                    icon = if (kick) R.drawable.ic_close else R.drawable.ic_flag,
                    text = getString(label),
                    color = if (kick) R.color.danger else R.color.text_primary,
                    onClick = action,
                )
            },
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
}
