package io.github.glocus26.planque.ui

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.databinding.ActivityMainBinding
import io.github.glocus26.planque.glass.GlassSettings
import io.github.glocus26.planque.ui.common.preferPhoneCard
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()

    /** Aussi au retour d'une demande d'autorisation ou des paramètres d'Android. */
    override fun onResume() {
        super.onResume()
        viewModel.refreshAccess()
        preferPhoneCard(true)
    }

    override fun onPause() {
        preferPhoneCard(false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { viewModel.settings.value == null }

        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.settings.filterNotNull().collect { settings ->
                    GlassSettings.setEnabled(settings.glassEnabled, binding.root)
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepGameInSync() }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepLobbyVoice() }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepProfile() }
        }
        val ad = AdOverlay(binding.ad, onBackPressedDispatcher, viewModel::serverTime, viewModel::downloadAdApp)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    viewModel.ad.collect(ad::show)
                } finally {
                    ad.hide()
                }
            }
        }
    }
}
