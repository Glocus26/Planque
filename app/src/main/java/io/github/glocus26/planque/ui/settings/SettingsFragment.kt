package io.github.glocus26.planque.ui.settings

import android.os.Bundle
import android.os.PowerManager
import android.text.format.Formatter
import android.view.View
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.BuildConfig
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentSettingsBinding
import io.github.glocus26.planque.domain.UpdateState
import io.github.glocus26.planque.glass.GlassSettings
import io.github.glocus26.planque.ui.common.CardButton
import io.github.glocus26.planque.ui.common.CardLine
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.openAppSettings
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.common.showCard

@AndroidEntryPoint
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private val viewModel: SettingsViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentSettingsBinding.bind(view)
        val glassSupported = GlassSettings.isSupported()
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.settings_title)
        binding.profileRow.setOnClickListener {
            navigateFrom(R.id.settingsFragment, R.id.action_settings_to_profile)
        }
        binding.training.isVisible = BuildConfig.DEBUG
        binding.trainingRow.setOnClickListener {
            navigateFrom(R.id.settingsFragment, R.id.action_settings_to_training)
        }
        binding.batteryRow.setOnClickListener { explainBattery() }
        binding.soundsSwitch.setOnClickListener { viewModel.setSoundsEnabled(binding.soundsSwitch.isChecked) }
        binding.adsSwitch.setOnClickListener { viewModel.setAdsEnabled(binding.adsSwitch.isChecked) }
        binding.licensesRow.setOnClickListener {
            navigateFrom(R.id.settingsFragment, R.id.action_settings_to_licenses)
        }
        binding.updateRow.setOnClickListener { viewModel.continueUpdate() }
        collectWhileStarted(viewModel.update) { showUpdate(binding, it) }
        binding.version.text = getString(R.string.settings_version, BuildConfig.VERSION_NAME)
        binding.glassSwitch.isEnabled = glassSupported
        binding.glassDetail.setText(
            if (glassSupported) R.string.settings_glass_detail else R.string.settings_glass_unsupported,
        )
        binding.glassSwitch.setOnClickListener {
            viewModel.setGlassEnabled(binding.glassSwitch.isChecked)
        }
        collectWhileStarted(viewModel.state) { state ->
            if (state != null) {
                binding.nickname.text = state.settings.nickname?.value
                binding.soundsSwitch.isChecked = state.settings.soundsEnabled
                val plus = state.settings.profile.plus
                binding.adsSwitch.isEnabled = !plus
                binding.adsSwitch.isChecked = state.settings.playsAds
                binding.adsDetail.setText(if (plus) R.string.settings_ads_plus else R.string.settings_ads_detail)
                binding.glassSwitch.isChecked = glassSupported && state.settings.glassEnabled
                binding.message.isVisible = state.saveFailed
            }
        }
    }

    /** Samsung, Xiaomi ou Oppo peuvent endormir une app écran éteint, malgré son service. */
    private fun explainBattery() {
        val context = requireContext()
        val allowed = context.getSystemService<PowerManager>()?.isIgnoringBatteryOptimizations(context.packageName) == true
        val steps = listOf(
            CardLine(R.drawable.ic_battery, getString(R.string.battery_step_open)),
            CardLine(R.drawable.ic_check, getString(R.string.battery_step_choose)),
            CardLine(
                R.drawable.ic_warning,
                getString(R.string.battery_step_samsung),
                getString(R.string.battery_step_samsung_detail),
            ),
        )
        context.showCard(
            icon = if (allowed) R.drawable.ic_check else R.drawable.ic_battery,
            title = getString(R.string.settings_battery),
            text = getString(if (allowed) R.string.battery_allowed else R.string.battery_why),
            lines = if (allowed) emptyList() else steps,
            cancel = CardButton(R.string.result_close),
            confirm = CardButton(R.string.battery_open) { openAppSettings() },
        )
    }

    private fun showUpdate(binding: FragmentSettingsBinding, state: UpdateState) {
        binding.updateRow.isEnabled = state !is UpdateState.Unavailable && state !is UpdateState.Checking &&
            state !is UpdateState.Downloading
        binding.updateDetail.text = when (state) {
            UpdateState.Unavailable -> getString(R.string.update_development)
            UpdateState.Unknown -> getString(R.string.update_check)
            UpdateState.Checking -> getString(R.string.update_checking)
            UpdateState.UpToDate -> getString(R.string.update_none)
            is UpdateState.Available -> getString(
                R.string.update_available,
                state.release.version,
                Formatter.formatShortFileSize(requireContext(), state.release.sizeBytes),
            )
            is UpdateState.Downloading -> getString(R.string.update_downloading, state.percent)
            is UpdateState.Confirming -> getString(R.string.update_confirming)
            is UpdateState.Failed ->
                getString(if (state.release == null) R.string.update_check_failed else R.string.update_failed)
        }
    }
}
