package io.github.glocus26.planque.ui.lobby

import android.os.Bundle
import android.view.View
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentSpecialMissionBinding
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.lobby.SpecialMissionUiState.Problem
import io.github.glocus26.planque.ui.map.GameMapView
import io.github.glocus26.planque.ui.map.MapEngine
import io.github.glocus26.planque.ui.map.coveredArea
import javax.inject.Inject

/** L'hôte choisit un lieu, une question et la réponse à y trouver. */
@AndroidEntryPoint
class SpecialMissionFragment : Fragment(R.layout.fragment_special_mission) {

    @Inject lateinit var engine: MapEngine
    private val viewModel: SpecialMissionViewModel by viewModels()
    private var framed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.start()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentSpecialMissionBinding.bind(view)
        framed = false
        binding.overlay.padForSystemBars()
        setUpHeader(binding.header, R.string.mission_special)
        binding.backdrop.attachTo(viewLifecycleOwner)
        binding.backdrop.onTap = viewModel::onMapTapped
        binding.save.setOnClickListener {
            viewModel.save(binding.question.text.toString(), binding.answer.text.toString())
        }
        binding.remove.setOnClickListener { viewModel.remove() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    /** Avant la destruction de la carte, qui suit le cycle de vie de la vue. */
    override fun onStop() {
        viewModel.viewpoint = view?.let { FragmentSpecialMissionBinding.bind(it).backdrop.viewpoint }
        super.onStop()
    }

    private fun render(binding: FragmentSpecialMissionBinding, state: SpecialMissionUiState) {
        if (state.closed) {
            findNavController().popBackStack(R.id.specialMissionFragment, true)
            return
        }
        val zone = state.zone ?: return
        binding.backdrop.show(zone.outline)
        binding.backdrop.showItems(
            listOfNotNull(
                state.point?.let {
                    GameMapView.Spot(it, getString(R.string.mission_special), R.drawable.ic_flag, GameMapView.Look.MISSION)
                },
            ),
        )
        frame(binding, zone)

        val warning = state.error != null || state.problem != null
        binding.hint.setText(
            when {
                state.error != null -> state.error.messageRes
                state.problem == Problem.OUTSIDE_ZONE -> R.string.special_outside
                state.problem == Problem.INCOMPLETE -> R.string.special_incomplete
                state.prepared -> R.string.special_replace
                else -> R.string.special_hint
            },
        )
        binding.hint.setTextColor(requireContext().getColor(if (warning) R.color.danger else R.color.text_secondary))
        binding.save.isEnabled = !state.busy
        binding.remove.isVisible = state.prepared
        binding.remove.isEnabled = !state.busy
    }

    private fun frame(binding: FragmentSpecialMissionBinding, zone: Zone) {
        if (framed) return
        framed = true
        viewModel.viewpoint?.let {
            binding.backdrop.restore(it)
            return
        }
        binding.panel.doOnLayout {
            val covered = coveredArea(binding.backdrop, binding.header.root, binding.panel)
            binding.backdrop.frame(zone.bounds, covered, animate = false)
        }
    }
}
