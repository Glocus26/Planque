package io.github.glocus26.planque.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Settings
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.UpdateState
import io.github.glocus26.planque.domain.Updates
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(val settings: Settings, val saveFailed: Boolean)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val updates: Updates,
) : ViewModel() {

    private val saveFailed = MutableStateFlow(false)

    val state: StateFlow<SettingsUiState?> =
        combine(repository.settings, saveFailed, ::SettingsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val update: StateFlow<UpdateState> = updates.state

    /** L'étape suivante : chercher, puis installer. */
    fun continueUpdate() {
        viewModelScope.launch {
            when (val current = updates.state.value) {
                is UpdateState.Available -> updates.install(current.release)
                is UpdateState.Confirming -> updates.install(current.release)
                is UpdateState.Failed -> current.release?.let { updates.install(it) } ?: updates.check()
                else -> updates.check()
            }
        }
    }

    fun setGlassEnabled(enabled: Boolean) = save { repository.setGlassEnabled(enabled) }

    fun setSoundsEnabled(enabled: Boolean) = save { repository.setSoundsEnabled(enabled) }

    fun setAdsEnabled(enabled: Boolean) = save { repository.setAdsEnabled(enabled) }

    private fun save(write: suspend () -> Unit) {
        viewModelScope.launch {
            saveFailed.value = false
            try {
                write()
            } catch (_: IOException) {
                saveFailed.value = true
            }
        }
    }
}
