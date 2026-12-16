package io.github.glocus26.planque.ui.lobby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.ItemPlaces
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.OfflineMaps
import io.github.glocus26.planque.domain.Role
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LobbyUiState(
    /** null pendant le chargement. */
    val game: GameState.Joined? = null,
    val offlineMap: OfflineMapStatus = OfflineMapStatus.Unknown,
    val busy: Boolean = false,
    val error: GameError? = null,
    /** Les nouveaux réglages sont enregistrés. */
    val settingsSaved: Boolean = false,
    /** Plus de partie à afficher : revenir à l'accueil. */
    val closed: Boolean = false,
) {
    val started: Boolean get() = game?.lobby?.startedAt != null

    /** L'hôte est prêt quand il lance la partie. */
    val readyCount: Int get() = game?.lobby?.run { players.count { it.ready || it.id == hostId } } ?: 0
}

/** Sert le lobby et ses écrans annexes (invitation, zone, réglages de la partie). */
@HiltViewModel
class LobbyViewModel @Inject constructor(
    private val games: GameRepository,
    private val maps: OfflineMaps,
    private val places: ItemPlaces,
) : ViewModel() {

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
        viewModelScope.launch {
            games.state.map { (it as? GameState.Joined)?.lobby?.zone }.distinctUntilChanged().collect { zone ->
                if (zone != null) maps.prepare(zone)
            }
        }
        viewModelScope.launch {
            maps.status.collect { status -> _state.update { it.copy(offlineMap = status) } }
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

    /** null pour s'en remettre au hasard. */
    fun chooseAgent(agent: Agent?) = perform { games.chooseAgent(agent) }

    fun setRole(playerId: String, role: Role) = perform { games.setRole(playerId, role) }

    fun shuffleRoles() = perform { games.shuffleRoles() }

    fun kick(playerId: String) = perform { games.kick(playerId) }

    fun start() = perform {
        val lobby = _state.value.game?.lobby
        val zone = lobby?.zone
        val count = lobby?.placesNeeded ?: 0
        val found = if (zone == null || count == 0) emptyList() else places.find(zone, count)
        // Sans zone, c'est le serveur qui explique le refus.
        if (zone != null && found.size < count) GameError.PLACES_MISSING else games.start(found)
    }

    fun leave() = perform { games.leave() }

    fun saveSettings(settings: GameSettings) = perform {
        games.updateSettings(settings).also { error ->
            if (error == null) _state.update { it.copy(settingsSaved = true) }
        }
    }

    /** Même en données mobiles : c'est le joueur qui le demande. */
    fun downloadMap() {
        _state.value.game?.lobby?.zone?.let(maps::download)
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
