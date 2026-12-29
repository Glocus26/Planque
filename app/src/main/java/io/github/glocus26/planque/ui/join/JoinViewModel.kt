package io.github.glocus26.planque.ui.join

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.Updates
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JoinUiState(
    val joining: Boolean = false,
    val joined: Boolean = false,
    val problem: Problem? = null,
) {
    sealed interface Problem {
        data object IncompleteCode : Problem
        data object InvalidCharacter : Problem
        data object NoNickname : Problem

        /** La localisation a été coupée depuis l'accueil. */
        data object NoAccess : Problem

        /** [version] est sortie depuis l'accueil. */
        data class Outdated(val version: String) : Problem
        data class Refused(val error: GameError) : Problem
    }
}

@HiltViewModel
class JoinViewModel @Inject constructor(
    private val games: GameRepository,
    private val settings: SettingsRepository,
    private val access: DeviceAccess,
    private val updates: Updates,
) : ViewModel() {

    private val _state = MutableStateFlow(JoinUiState())
    val state: StateFlow<JoinUiState> = _state.asStateFlow()

    fun onCodeEdited() {
        _state.update { it.copy(problem = null) }
    }

    fun join(rawCode: String) {
        if (_state.value.joining || _state.value.joined) return
        when (val parsed = GameCode.parse(rawCode)) {
            GameCode.ParseResult.Incomplete -> fail(JoinUiState.Problem.IncompleteCode)
            GameCode.ParseResult.InvalidCharacter -> fail(JoinUiState.Problem.InvalidCharacter)
            is GameCode.ParseResult.Valid -> requestAccess(parsed.code)
        }
    }

    private fun requestAccess(code: GameCode) {
        if (!access.state.value.canJoin) return fail(JoinUiState.Problem.NoAccess)
        _state.value = JoinUiState(joining = true)
        viewModelScope.launch {
            val player = settings.settings.first().nickname
            if (player == null) {
                fail(JoinUiState.Problem.NoNickname)
                return@launch
            }
            updates.required()?.let {
                fail(JoinUiState.Problem.Outdated(it.version))
                return@launch
            }
            val error = games.join(code, player)
            if (error == null) _state.value = JoinUiState(joined = true) else fail(JoinUiState.Problem.Refused(error))
        }
    }

    private fun fail(problem: JoinUiState.Problem) {
        _state.value = JoinUiState(problem = problem)
    }
}
