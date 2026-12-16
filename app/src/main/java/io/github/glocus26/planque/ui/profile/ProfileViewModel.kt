package io.github.glocus26.planque.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.SettingsRepository
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProfileUiState(val profile: Profile, val saveFailed: Boolean)

@HiltViewModel
class ProfileViewModel @Inject constructor(private val repository: SettingsRepository) : ViewModel() {

    private val saveFailed = MutableStateFlow(false)

    val state: StateFlow<ProfileUiState?> =
        combine(repository.settings, saveFailed) { settings, failed -> ProfileUiState(settings.profile, failed) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Choisir deux fois le même revient aux initiales. Ceux de Planque+ demandent de l'activer. */
    fun choose(avatar: Avatar) = change { profile ->
        when {
            avatar.plus && !profile.plus -> profile
            profile.avatar == avatar -> profile.copy(avatar = null)
            else -> profile.copy(avatar = avatar)
        }
    }

    fun setPlus(enabled: Boolean) = change { profile ->
        profile.copy(plus = enabled, avatar = profile.avatar?.takeIf { enabled || !it.plus })
    }

    private fun change(edit: (Profile) -> Profile) {
        viewModelScope.launch {
            saveFailed.value = false
            try {
                repository.setProfile(edit(repository.settings.first().profile))
            } catch (_: IOException) {
                saveFailed.value = true
            }
        }
    }
}
