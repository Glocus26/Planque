package io.github.glocus26.planque.ui.lobby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LobbyUiState(
    /** null pendant le chargement. */
    val game: GameState.Joined? = null,
    val busy: Boolean = false,
    val error: GameError? = null,
    /** Les nouveaux réglages sont enregistrés. */
    val settingsSaved: Boolean = false,
    /** Plus de partie à afficher : revenir à l'accueil. */
    val closed: Boolean = false,
)

/** Sert le lobby et ses écrans annexes (invitation, réglages de la partie). */
@HiltViewModel
class LobbyViewModel @Inject constructor(private val games: GameRepository) : ViewModel() {

    private val _state = MutableStateFlow(LobbyUiState())
    val state: StateFlow<LobbyUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            games.state.collect { game ->
                _state.update {
                    when (game) {
                        GameState.Unknown -> it
                        is GameState.None -> it.copy(closed = true)
                        is GameState.Joined -> it.copy(game = game, error = it.error.takeUnless { _ -> reconnected(it.game, game) })
                    }
                }
            }
        }
        // L'app a été relancée directement sur cet écran.
        if (games.state.value == GameState.Unknown) {
            viewModelScope.launch {
                if (games.resume() != null) _state.update { it.copy(closed = true) }
            }
        }
    }

    /** Au retour de la connexion, une erreur réseau affichée n'a plus lieu d'être. */
    private fun reconnected(before: GameState.Joined?, now: GameState.Joined): Boolean =
        before?.connected == false && now.connected

    fun toggleReady() {
        val self = _state.value.game?.self ?: return
        perform { games.setReady(!self.ready) }
    }

    fun setRole(playerId: String, role: Role) = perform { games.setRole(playerId, role) }

    fun shuffleRoles() = perform { games.shuffleRoles() }

    fun kick(playerId: String) = perform { games.kick(playerId) }

    fun leave() = perform { games.leave() }

    fun saveSettings(settings: GameSettings) = perform {
        games.updateSettings(settings).also { error ->
            if (error == null) _state.update { it.copy(settingsSaved = true) }
        }
    }

    private fun perform(action: suspend () -> GameError?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val error = action()
            _state.update { it.copy(busy = false, error = error) }
        }
    }
}
