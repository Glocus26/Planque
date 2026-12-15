package io.github.glocus26.planque.ui.settings

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.BuildConfig
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentSettingsBinding
import io.github.glocus26.planque.glass.GlassSettings
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

@AndroidEntryPoint
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private val viewModel: SettingsViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentSettingsBinding.bind(view)
        val glassSupported = GlassSettings.isSupported()
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.settings_title)
        binding.nicknameRow.setOnClickListener {
            navigateFrom(R.id.settingsFragment, R.id.action_settings_to_nickname)
        }
        binding.licensesRow.setOnClickListener {
            navigateFrom(R.id.settingsFragment, R.id.action_settings_to_licenses)
        }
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
                binding.glassSwitch.isChecked = glassSupported && state.settings.glassEnabled
                binding.message.isVisible = state.saveFailed
            }
        }
    }
}
