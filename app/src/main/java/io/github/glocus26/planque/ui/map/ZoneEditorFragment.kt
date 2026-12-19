package io.github.glocus26.planque.ui.map

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentZoneEditorBinding
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.map.ZoneEditorUiState.LocationProblem
import io.github.glocus26.planque.ui.map.ZoneEditorUiState.Shape
import javax.inject.Inject

@AndroidEntryPoint
class ZoneEditorFragment : Fragment(R.layout.fragment_zone_editor) {

    @Inject lateinit var engine: MapEngine
    private val viewModel: ZoneEditorViewModel by viewModels()

    private val requestLocation =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            if (answers.values.any { it }) viewModel.locate() else viewModel.onLocationDenied()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine.start()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentZoneEditorBinding.bind(view)
        binding.overlay.padForSystemBars()
        setUpHeader(binding.header, R.string.zone_title)
        binding.backdrop.attachTo(viewLifecycleOwner)
        binding.backdrop.onTap = viewModel::onMapTapped
        binding.backdrop.onHandleMoved = { _, point -> viewModel.onCenterMoved(point) }
        binding.backdrop.show(viewModel.state.value.outline, viewModel.state.value.handles)
        showInitialArea(binding)

        binding.radius.valueFrom = Zone.MIN_RADIUS_METERS.toFloat()
        binding.radius.valueTo = Zone.MAX_RADIUS_METERS.toFloat()
        binding.radius.addOnChangeListener { _, value, fromUser -> if (fromUser) viewModel.setRadius(value.toInt()) }
        binding.shape.check(if (viewModel.state.value.shape == Shape.CIRCLE) R.id.shape_circle else R.id.shape_polygon)
        binding.shape.addOnButtonCheckedListener { _, id, checked ->
            if (checked) viewModel.setShape(if (id == R.id.shape_circle) Shape.CIRCLE else Shape.POLYGON)
        }
        binding.retrace.setOnClickListener { viewModel.clearTrace() }
        binding.locate.setOnClickListener { locate() }
        binding.save.setOnClickListener { viewModel.save() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    private fun showInitialArea(binding: FragmentZoneEditorBinding) {
        // Conservé par une rotation.
        viewModel.viewpoint?.let {
            binding.backdrop.restore(it)
            return
        }
        val state = viewModel.state.value
        if (state.zone == null && hasLocationPermission()) viewModel.locate()
        binding.panel.doOnLayout {
            binding.backdrop.frame(
                state.zone?.bounds ?: FRANCE,
                coveredArea(binding.backdrop, binding.header.root, binding.panel),
                animate = false,
            )
        }
    }

    /** Avant la destruction de la carte, qui suit le cycle de vie de la vue. */
    override fun onStop() {
        viewModel.viewpoint = view?.let { FragmentZoneEditorBinding.bind(it).backdrop.viewpoint }
        super.onStop()
    }

    private fun locate() {
        if (hasLocationPermission()) viewModel.locate() else requestLocation.launch(LOCATION_PERMISSIONS)
    }

    private fun hasLocationPermission(): Boolean = LOCATION_PERMISSIONS.any {
        ContextCompat.checkSelfPermission(requireContext(), it) == PackageManager.PERMISSION_GRANTED
    }

    private fun render(binding: FragmentZoneEditorBinding, state: ZoneEditorUiState) {
        if (state.closed || state.saved) {
            findNavController().popBackStack(R.id.zoneEditorFragment, true)
            return
        }
        binding.backdrop.show(state.outline, state.handles)
        binding.backdrop.onTraced = if (state.tracing) viewModel::onTraced else null
        state.frame?.let { frame ->
            viewModel.onFramed()
            binding.panel.doOnLayout {
                binding.backdrop.frame(
                    frame.zone.bounds,
                    coveredArea(binding.backdrop, binding.header.root, binding.panel),
                    frame.animate,
                )
            }
        }

        val circle = state.shape == Shape.CIRCLE
        val drawn = state.outline.isNotEmpty()
        binding.radiusRow.isVisible = circle && drawn
        binding.radius.value = state.radiusMeters.toFloat()
        binding.radiusValue.text = requireContext().distance(state.radiusMeters)
        binding.retrace.isVisible = !circle && drawn
        // Déjà placée, la zone n'attend plus la position du téléphone.
        val searching = state.locating && !drawn && state.error == null
        binding.hint.text = if (searching) requireContext().searchingText(state.satellites) else getString(hint(state))
        binding.hint.setTextColor(requireContext().getColor(if (isWarning(state)) R.color.danger else R.color.text_secondary))
        binding.locate.isEnabled = !state.locating
        binding.locate.contentDescription =
            getString(if (state.locating) R.string.zone_locating else R.string.zone_locate)
        binding.locate.alpha = if (state.locating) 0.5f else 1f
        binding.save.isEnabled = state.zone != null && !state.saving
    }

    private fun isWarning(state: ZoneEditorUiState): Boolean =
        state.error != null || state.locationProblem != null ||
            (state.problem != null && state.problem != Zone.Problem.INCOMPLETE)

    private fun hint(state: ZoneEditorUiState): Int {
        state.error?.let { return it.messageRes }
        when (state.locationProblem) {
            LocationProblem.DENIED -> return R.string.zone_location_denied
            LocationProblem.DISABLED -> return R.string.zone_location_disabled
            LocationProblem.NOT_FOUND -> return R.string.zone_location_not_found
            null -> Unit
        }
        val circle = state.shape == Shape.CIRCLE
        return when (state.problem) {
            Zone.Problem.INCOMPLETE -> if (circle) R.string.zone_hint_circle else R.string.zone_hint_polygon
            Zone.Problem.CROSSING -> R.string.zone_problem_crossing
            Zone.Problem.TOO_SMALL -> R.string.zone_problem_small
            Zone.Problem.TOO_LARGE -> R.string.zone_problem_large
            null -> if (circle) R.string.zone_hint_move_center else R.string.zone_hint_traced
        }
    }

    private companion object {
        val LOCATION_PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
