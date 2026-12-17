package io.github.glocus26.planque.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.UpdateState
import io.github.glocus26.planque.domain.Updates
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val player: Player = Player.Loading,
    /** Partie en cours, à reprendre. */
    val currentGame: GameCode? = null,
    /** La partie en cours est lancée. */
    val started: Boolean = false,
    /** Le joueur est l'hôte et n'a pas encore choisi la zone : la préparation passe avant le salon. */
    val toPrepare: Boolean = false,
    val creating: Boolean = false,
    /** Les autorisations obligatoires sont accordées et la localisation allumée. */
    val canJoin: Boolean = false,
    val error: GameError? = null,
    /** Version plus récente à installer. */
    val update: String? = null,
    /** La partie vient d'être créée : ouvrir le lobby. */
    val openLobby: Boolean = false,
) {
    sealed interface Player {
        data object Loading : Player
        data object Unnamed : Player
        data class Named(val nickname: Nickname, val avatar: Avatar? = null) : Player
    }
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val games: GameRepository,
    settings: SettingsRepository,
    private val access: DeviceAccess,
    updates: Updates,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings.collect { current ->
                val nickname = current.nickname
                val player = if (nickname == null) HomeUiState.Player.Unnamed else HomeUiState.Player.Named(nickname, current.profile.avatar)
                _state.update { it.copy(player = player) }
            }
        }
        viewModelScope.launch {
            games.state.collect { game ->
                _state.update {
                    it.copy(
                        currentGame = (game as? GameState.Joined)?.lobby?.code,
                        started = (game as? GameState.Joined)?.lobby?.startedAt != null,
                        toPrepare = game is GameState.Joined && game.isHost && game.lobby.zone == null,
                        error = if (game == GameState.None(removed = true)) GameError.NOT_IN_GAME else it.error,
                    )
                }
            }
        }
        viewModelScope.launch {
            access.state.collect { current -> _state.update { it.copy(canJoin = current.canJoin) } }
        }
        viewModelScope.launch {
            updates.state.collect { current ->
                _state.update { it.copy(update = (current as? UpdateState.Available)?.release?.version) }
            }
        }
        // Une recherche par lancement de l'app suffit.
        if (updates.state.value == UpdateState.Unknown) viewModelScope.launch { updates.check() }
        // Sans réseau, l'accueil reste utilisable : l'échec n'a pas à être signalé ici.
        if (games.state.value == GameState.Unknown) viewModelScope.launch { games.resume() }
    }

    fun createGame() {
        val current = _state.value
        val host = (current.player as? HomeUiState.Player.Named)?.nickname ?: return
        if (current.creating || !access.state.value.canJoin) return
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            val error = games.create(host)
            _state.update { it.copy(creating = false, error = error, openLobby = error == null) }
        }
    }

    fun onLobbyOpened() {
        _state.update { it.copy(openLobby = false) }
    }

    fun clearError() {
        games.acknowledgeRemoval()
        _state.update { it.copy(error = null) }
    }
}
