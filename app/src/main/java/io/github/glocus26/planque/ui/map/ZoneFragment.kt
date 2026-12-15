package io.github.glocus26.planque.ui.map

import android.os.Bundle
import android.view.View
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentZoneBinding
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.lobby.LobbyUiState
import io.github.glocus26.planque.ui.lobby.LobbyViewModel
import javax.inject.Inject

/** La zone choisie par l'hôte, et l'état de la carte hors ligne. */
@AndroidEntryPoint
class ZoneFragment : Fragment(R.layout.fragment_zone) {

    @Inject lateinit var engine: MapEngine
    private val viewModel: LobbyViewModel by viewModels()
    private var framedZone: Zone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.start()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentZoneBinding.bind(view)
        framedZone = null
        binding.overlay.padForSystemBars()
        setUpHeader(binding.header, R.string.zone_title)
        binding.backdrop.attachTo(viewLifecycleOwner)
        binding.edit.setOnClickListener { navigateFrom(R.id.zoneFragment, R.id.action_zone_to_editor) }
        binding.download.setOnClickListener { viewModel.downloadMap() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    private fun render(binding: FragmentZoneBinding, state: LobbyUiState) {
        if (state.closed) {
            findNavController().popBackStack(R.id.homeFragment, false)
            return
        }
        if (state.started) {
            findNavController().popBackStack(R.id.lobbyFragment, false)
            return
        }
        val game = state.game ?: return
        val zone = game.lobby.zone
        binding.summary.text = zone?.let { requireContext().describe(it) } ?: getString(R.string.zone_not_chosen)
        val status = requireContext().describe(state.offlineMap)
        binding.status.isVisible = zone != null && status != null
        binding.status.text = status
        binding.download.isVisible = zone != null &&
            (state.offlineMap == OfflineMapStatus.WaitingForWifi || state.offlineMap is OfflineMapStatus.Failed)
        binding.edit.isVisible = game.isHost
        if (zone == null || zone == framedZone) return

        val first = framedZone == null
        framedZone = zone
        binding.backdrop.show(zone.outline)
        binding.panel.doOnLayout {
            binding.backdrop.frame(zone.bounds, coveredArea(binding.backdrop, binding.header.root, binding.panel), animate = !first)
        }
    }
}
