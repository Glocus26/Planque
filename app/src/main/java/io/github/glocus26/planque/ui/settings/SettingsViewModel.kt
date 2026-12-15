package io.github.glocus26.planque.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Settings
import io.github.glocus26.planque.domain.SettingsRepository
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
) : ViewModel() {

    private val saveFailed = MutableStateFlow(false)

    val state: StateFlow<SettingsUiState?> =
        combine(repository.settings, saveFailed, ::SettingsUiState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setGlassEnabled(enabled: Boolean) {
        viewModelScope.launch {
            saveFailed.value = false
            try {
                repository.setGlassEnabled(enabled)
            } catch (_: IOException) {
                saveFailed.value = true
            }
        }
    }
}
