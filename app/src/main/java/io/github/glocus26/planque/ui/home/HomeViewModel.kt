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
import kotlinx.coroutines.flow.combine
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
    /** Version plus récente, obligatoire pour créer ou rejoindre une partie. */
    val update: String? = null,
    /** Demander maintenant la mise à jour. */
    val askUpdate: Boolean = false,
    /** La partie vient d'être créée : ouvrir le lobby. */
    val openLobby: Boolean = false,
    val plus: Boolean = false,
    /** Montrer Planque+ maintenant : une seule fois, et jamais à quelqu'un qui joue. */
    val offerPlus: Boolean = false,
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
    private val updates: Updates,
) : ViewModel() {

    /** Tant qu'une partie peut encore être reprise, Planque+ attend. */
    private val resumed = MutableStateFlow(games.state.value != GameState.Unknown)
    private var plusOffered = false

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings.collect { current ->
                val nickname = current.nickname
                val player = if (nickname == null) HomeUiState.Player.Unnamed else HomeUiState.Player.Named(nickname, current.profile.avatar)
                _state.update { it.copy(player = player, plus = current.profile.plus) }
            }
        }
        viewModelScope.launch {
            combine(settings.settings, games.state, resumed) { current, game, resumed ->
                resumed && game !is GameState.Joined && current.nickname != null && !current.plusSeen && !current.profile.plus
            }.collect { offer -> _state.update { it.copy(offerPlus = offer && !plusOffered) } }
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
                _state.update { it.copy(update = current.pending?.version) }
            }
        }
        // Une recherche par lancement de l'app suffit.
        if (updates.state.value == UpdateState.Unknown) viewModelScope.launch { updates.check() }
        // Sans réseau, l'accueil reste utilisable : l'échec n'a pas à être signalé ici.
        if (games.state.value == GameState.Unknown) viewModelScope.launch {
            games.resume()
            resumed.value = true
        }
    }

    fun onPlusOffered() {
        plusOffered = true
        _state.update { it.copy(offerPlus = false) }
    }

    fun createGame() {
        val current = _state.value
        val host = (current.player as? HomeUiState.Player.Named)?.nickname ?: return
        if (current.creating || !access.state.value.canJoin) return
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            if (updates.required() != null) {
                _state.update { it.copy(creating = false, askUpdate = true) }
                return@launch
            }
            val error = games.create(host)
            _state.update { it.copy(creating = false, error = error, openLobby = error == null) }
        }
    }

    fun onUpdateAsked() {
        _state.update { it.copy(askUpdate = false) }
    }

    fun installUpdate() {
        val release = updates.state.value.pending ?: return
        viewModelScope.launch { updates.install(release) }
    }

    fun onLobbyOpened() {
        _state.update { it.copy(openLobby = false) }
    }

    fun clearError() {
        games.acknowledgeRemoval()
        _state.update { it.copy(error = null) }
    }
}
