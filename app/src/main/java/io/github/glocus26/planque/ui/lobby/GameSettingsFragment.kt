package io.github.glocus26.planque.ui.lobby

import android.os.Bundle
import android.view.View
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentGameSettingsBinding
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

@AndroidEntryPoint
class GameSettingsFragment : Fragment(R.layout.fragment_game_settings) {

    private val viewModel: LobbyViewModel by viewModels()
    private var filled = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentGameSettingsBinding.bind(view)
        filled = savedInstanceState != null
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.game_settings_title)
        binding.mode.offer(*IntArray(GameMode.entries.size) { it }) { getString(GameMode.entries[it].nameRes) }
        binding.mode.addOnButtonCheckedListener { group, _, _ ->
            group.selected()?.let { binding.modeDetail.setText(GameMode.entries[it].detailRes) }
        }
        binding.duration.offerMinutes(30, 45, 60, 90)
        binding.headStart.offerMinutes(2, 5, 10)
        binding.reveal.offerMinutes(3, 5, 10)
        binding.items.offer(0, 6, 12, 20) { if (it == 0) getString(R.string.game_settings_no_items) else it.toString() }
        binding.missions.offer(0, 4, 8, 12) { if (it == 0) getString(R.string.game_settings_no_missions) else it.toString() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    private fun render(binding: FragmentGameSettingsBinding, state: LobbyUiState) {
        val game = state.game
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        // Enregistré, partie lancée ou plus hôte : retour au lobby.
        if (state.saved || state.started || game?.isHost == false) {
            findNavController().popBackStack(R.id.gameSettingsFragment, true)
            return
        }
        binding.content.isInvisible = game == null
        if (game == null) return
        val current = game.lobby.settings
        if (!filled) {
            filled = true
            binding.mode.select(current.mode.ordinal)
            binding.duration.select(current.durationMinutes)
            binding.headStart.select(current.headStartMinutes)
            binding.reveal.select(current.revealMinutes)
            binding.items.select(current.itemCount)
            binding.missions.select(current.missionCount)
        }
        binding.message.isVisible = state.error != null
        state.error?.let { binding.message.setText(it.messageRes) }
        binding.save.isEnabled = !state.busy
        binding.save.setOnClickListener {
            viewModel.saveSettings(
                current.copy(
                    mode = binding.mode.selected()?.let(GameMode.entries::get) ?: current.mode,
                    durationMinutes = binding.duration.selected() ?: current.durationMinutes,
                    headStartMinutes = binding.headStart.selected() ?: current.headStartMinutes,
                    revealMinutes = binding.reveal.selected() ?: current.revealMinutes,
                    itemCount = binding.items.selected() ?: current.itemCount,
                    missionCount = binding.missions.selected() ?: current.missionCount,
                ),
            )
        }
    }

    /** Les boutons du groupe, dans l'ordre, proposent ces valeurs. */
    private fun MaterialButtonToggleGroup.offer(vararg values: Int, describe: (Int) -> String) {
        children.zip(values.asSequence()).forEach { (button, value) ->
            button.tag = value
            (button as MaterialButton).text = describe(value)
        }
    }

    private fun MaterialButtonToggleGroup.offerMinutes(vararg minutes: Int) =
        offer(*minutes) { getString(R.string.minutes, it) }

    private fun MaterialButtonToggleGroup.select(value: Int) {
        children.find { it.tag == value }?.let { check(it.id) }
    }

    private fun MaterialButtonToggleGroup.selected(): Int? =
        children.find { it.id == checkedButtonId }?.tag as? Int
}
