package io.github.glocus26.planque.ui.nickname

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.SettingsRepository
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NicknameUiState(
    val loaded: Boolean = false,
    /** Pseudo déjà enregistré ; null au premier lancement. */
    val current: Nickname? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val problem: Problem? = null,
    /** Demandé au premier lancement seulement. */
    val access: Access = Access(),
) {
    enum class Problem { TOO_SHORT, TOO_LONG, INVALID_CHARACTER, ACCESS_MISSING, SAVE_FAILED }
}

@HiltViewModel
class NicknameViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val games: GameRepository,
    private val access: DeviceAccess,
) : ViewModel() {

    private val _state = MutableStateFlow(NicknameUiState())
    val state: StateFlow<NicknameUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val nickname = repository.settings.first().nickname
            _state.update { it.copy(current = nickname, loaded = true) }
        }
        viewModelScope.launch {
            access.state.collect { current ->
                _state.update {
                    val solved = it.problem == NicknameUiState.Problem.ACCESS_MISSING && current.canJoin
                    it.copy(access = current, problem = it.problem.takeUnless { solved })
                }
            }
        }
    }

    fun onEdited() {
        _state.update { it.copy(problem = null, saved = false) }
    }

    fun save(raw: String) {
        if (_state.value.saving || _state.value.saved) return
        when (val parsed = Nickname.parse(raw)) {
            Nickname.ParseResult.TooShort -> fail(NicknameUiState.Problem.TOO_SHORT)
            Nickname.ParseResult.TooLong -> fail(NicknameUiState.Problem.TOO_LONG)
            Nickname.ParseResult.InvalidCharacter -> fail(NicknameUiState.Problem.INVALID_CHARACTER)
            is Nickname.ParseResult.Valid -> {
                val firstTime = _state.value.current == null
                if (firstTime && !access.state.value.canJoin) {
                    fail(NicknameUiState.Problem.ACCESS_MISSING)
                } else {
                    store(parsed.nickname)
                }
            }
        }
    }

    private fun store(nickname: Nickname) {
        _state.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch {
            try {
                repository.setNickname(nickname)
                // Rejoindre sa propre partie y change le pseudo. Sans réseau, l'ancien y reste affiché.
                (games.state.value as? GameState.Joined)?.let { games.join(it.lobby.code, nickname) }
                _state.update { it.copy(current = nickname, saving = false, saved = true) }
            } catch (_: IOException) {
                fail(NicknameUiState.Problem.SAVE_FAILED)
            }
        }
    }

    private fun fail(problem: NicknameUiState.Problem) {
        _state.update { it.copy(saving = false, problem = problem) }
    }
}
