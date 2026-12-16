package io.github.glocus26.planque.ui.replay

import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentReplayBinding
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.map.FRANCE
import io.github.glocus26.planque.ui.map.GameMapView
import io.github.glocus26.planque.ui.map.MapEngine
import io.github.glocus26.planque.ui.map.coveredArea
import javax.inject.Inject

/** Les trajets de la partie qui vient de finir : le sien et ceux de son camp. */
@AndroidEntryPoint
class ReplayFragment : Fragment(R.layout.fragment_replay) {

    @Inject lateinit var engine: MapEngine
    private val viewModel: ReplayViewModel by viewModels()
    private var framed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.start()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentReplayBinding.bind(view)
        framed = false
        binding.overlay.padForSystemBars()
        setUpHeader(binding.header, R.string.replay_title)
        binding.backdrop.attachTo(viewLifecycleOwner)
        binding.play.setOnClickListener { viewModel.togglePlay() }
        binding.position.addOnChangeListener { _, value, byPlayer -> if (byPlayer) viewModel.seek(value) }
        binding.position.setLabelFormatter { binding.time.text.toString() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    override fun onStop() {
        viewModel.pause()
        super.onStop()
    }

    private fun render(binding: FragmentReplayBinding, state: ReplayUiState) {
        if (!state.loaded) return
        binding.controls.isVisible = !state.empty
        binding.detail.text = if (state.empty) {
            getString(R.string.replay_empty)
        } else {
            getString(R.string.replay_distance, state.ownMeters / 1000f)
        }
        binding.position.value = state.progress.coerceIn(0f, 1f)
        binding.time.text = DateUtils.formatElapsedTime(state.seconds)
        binding.play.setText(if (state.playing) R.string.replay_pause else R.string.replay_play)
        binding.backdrop.showTrails(state.trails.map { GameMapView.Trail(it.points, it.role) })
        binding.backdrop.showMarkers(
            state.trails.map { trail ->
                val own = trail.playerId == state.ownId
                val name = if (own) getString(R.string.replay_you) else state.nicknames[trail.playerId].orEmpty()
                GameMapView.Marker(trail.points.last(), name, trail.role, own)
            },
        )
        if (framed) return
        framed = true
        state.zone?.let { binding.backdrop.show(it.outline) }
        binding.panel.doOnLayout {
            val area = coveredArea(binding.backdrop, binding.header.root, binding.panel)
            binding.backdrop.frame(state.zone?.bounds ?: FRANCE, area, animate = false)
        }
    }
}
