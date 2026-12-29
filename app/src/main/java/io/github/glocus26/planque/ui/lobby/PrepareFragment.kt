package io.github.glocus26.planque.ui.lobby

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.get
import androidx.core.view.isInvisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentPrepareBinding
import io.github.glocus26.planque.databinding.ViewFactBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.Lobby
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.map.describe

/** Avant les camps, l'hôte choisit la zone, les règles et, s'il le veut, une mission à lui. */
@AndroidEntryPoint
class PrepareFragment : Fragment(R.layout.fragment_prepare) {

    private val viewModel: LobbyViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentPrepareBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.prepare_title)
        binding.zoneRow.setOnClickListener {
            val chosen = viewModel.state.value.game?.lobby?.zone != null
            open(if (chosen) R.id.action_prepare_to_zone else R.id.action_prepare_to_zone_editor)
        }
        binding.settingsRow.setOnClickListener { open(R.id.action_prepare_to_settings) }
        binding.specialRow.setOnClickListener { open(R.id.action_prepare_to_special) }
        binding.inviteRow.setOnClickListener { open(R.id.action_prepare_to_invite) }
        binding.next.setOnClickListener { openLobby() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    private fun open(action: Int) = navigateFrom(R.id.prepareFragment, action)

    /** Le salon est déjà derrière si la préparation a été rouverte depuis lui. */
    private fun openLobby() {
        if (!findNavController().popBackStack(R.id.lobbyFragment, false)) open(R.id.action_prepare_to_lobby)
    }

    private fun render(binding: FragmentPrepareBinding, state: LobbyUiState) {
        val game = state.game
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        if (state.started || game?.isHost == false) {
            openLobby()
            return
        }
        binding.content.isInvisible = game == null
        val lobby = game?.lobby ?: return
        val zoned = lobby.zone != null
        binding.zoneSummary.text = describeZone(lobby, state.offlineMap)
        binding.settingsSummary.setText(lobby.settings.mode.nameRes)
        val facts = requireContext().facts(lobby.settings)
        if (binding.settingsFacts.childCount != facts.size) {
            binding.settingsFacts.removeAllViews()
            repeat(facts.size) {
                ViewFactBinding.inflate(layoutInflater, binding.settingsFacts, true).root.textSize = FACT_TEXT_SP
            }
        }
        facts.forEachIndexed { index, fact -> (binding.settingsFacts[index] as TextView).text = fact }
        binding.specialSummary.setText(
            when {
                !zoned -> R.string.special_needs_zone
                lobby.settings.specialMission -> R.string.special_ready
                else -> R.string.special_none
            },
        )
        binding.specialRow.isEnabled = zoned
        binding.specialRow.alpha = if (zoned) 1f else 0.5f
        binding.zoneStep.showStep(1, done = zoned)
        // Les règles ont toujours une valeur : elles ne bloquent rien.
        binding.settingsStep.showStep(2, done = zoned)
        binding.specialStep.showStep(3, done = lobby.settings.specialMission)
        binding.code.text = lobby.code.value
        binding.code.contentDescription = lobby.code.value.toList().joinToString(" ")
        binding.players.text = getString(R.string.prepare_players, lobby.players.size)
        val classic = lobby.settings.mode == GameMode.CLASSIC
        binding.next.setText(if (classic) R.string.prepare_next else R.string.prepare_next_lobby)
        binding.next.isEnabled = zoned
    }

    private fun describeZone(lobby: Lobby, map: OfflineMapStatus): String {
        val zone = lobby.zone ?: return getString(R.string.zone_to_choose)
        return listOfNotNull(requireContext().describe(zone), requireContext().describe(map)).joinToString("\n")
    }

    private fun TextView.showStep(number: Int, done: Boolean) {
        text = if (done) "" else number.toString()
        setTextColor(context.getColor(R.color.on_hunter))
        foreground = if (done) {
            ContextCompat.getDrawable(context, R.drawable.ic_check)?.mutate()?.apply {
                setTint(context.getColor(R.color.on_fugitive))
            }
        } else {
            null
        }
        foregroundGravity = Gravity.CENTER
        background = HexagonDrawable(context, context.getColor(if (done) R.color.fugitive else R.color.hunter))
    }

    private companion object {
        /** Deux pastilles par ligne à côté du numéro d'étape. */
        const val FACT_TEXT_SP = 12f
    }
}
