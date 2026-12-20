package io.github.glocus26.planque.ui.lobby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.AdBreak
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.ItemPlaces
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.OfflineMaps
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.TeamDraw
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LobbyUiState(
    /** null pendant le chargement. */
    val game: GameState.Joined? = null,
    val offlineMap: OfflineMapStatus = OfflineMapStatus.Unknown,
    val busy: Boolean = false,
    val error: GameError? = null,
    /** Les réglages ou l'agent choisis sur cet écran sont enregistrés. */
    val saved: Boolean = false,
    /** Heure du tirage au sort à montrer en plein écran, jusqu'à ce que le joueur l'ait vu. */
    val draw: Long? = null,
    /** Le joueur vient de choisir son camp et n'a pas encore d'agent. */
    val pickAgent: Boolean = false,
    /** Plus de partie à afficher : revenir à l'accueil. */
    val closed: Boolean = false,
    /** Le joueur a Planque+, même si le salon ne le sait pas encore. */
    val plus: Boolean = false,
) {
    val started: Boolean get() = game?.lobby?.startedAt != null

    /** L'hôte est prêt quand il lance la partie. */
    val readyCount: Int get() = game?.lobby?.run { players.count { it.ready || it.id == hostId } } ?: 0
}

/** Sert la préparation de la partie, le salon et leurs écrans annexes (invitation, zone, réglages, agent). */
@HiltViewModel
class LobbyViewModel @Inject constructor(
    private val games: GameRepository,
    private val maps: OfflineMaps,
    private val places: ItemPlaces,
    private val clock: ServerClock,
    private val settings: SettingsRepository,
    private val ads: AdBreak,
) : ViewModel() {

    private val _state = MutableStateFlow(LobbyUiState())
    val state: StateFlow<LobbyUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings.collect { current -> _state.update { it.copy(plus = current.profile.plus) } }
        }
        viewModelScope.launch {
            games.state.collect { game ->
                _state.update {
                    when (game) {
                        GameState.Unknown -> it
                        is GameState.None -> it.copy(closed = true)
                        is GameState.Joined -> it.copy(
                            game = game,
                            error = it.error.takeUnless { _ -> reconnected(it.game, game) },
                            draw = drawToShow(it, game.lobby.drawnAt),
                        )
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

    /** Un tirage ne se montre qu'en direct : pas à celui qui arrive après, ni au retour d'une longue coupure. */
    private fun drawToShow(state: LobbyUiState, drawnAt: Long?): Long? {
        val known = state.game?.lobby ?: return null
        val isNew = drawnAt != null && drawnAt != known.drawnAt && clock.now() - drawnAt < TeamDraw.FRESH
        return if (isNew) drawnAt else state.draw.takeIf { it == drawnAt }
    }

    /** Temps écoulé depuis le tirage [draw], le même sur tous les téléphones. */
    fun sinceDraw(draw: Long): Long = clock.now() - draw

    fun onDrawSeen() = _state.update { it.copy(draw = null) }

    fun onAgentOpened() = _state.update { it.copy(pickAgent = false) }

    fun toggleReady() {
        val self = _state.value.game?.self ?: return
        perform { games.setReady(!self.ready) }
    }

    fun chooseTeam(role: Role) = perform {
        games.chooseTeam(role).also { error ->
            _state.update { it.copy(pickAgent = error == null && it.game?.self?.agent == null) }
        }
    }

    /** null pour s'en remettre au hasard. Avec un camp et un agent, le joueur est prêt. */
    fun chooseAgent(agent: Agent?) {
        if (agent?.plus == true && !_state.value.plus) return
        perform {
            val error = games.chooseAgent(agent) ?: confirmReady()
            _state.update { it.copy(saved = error == null) }
            error
        }
    }

    private suspend fun confirmReady(): GameError? {
        val game = _state.value.game ?: return null
        val self = game.self ?: return null
        val placed = self.hasTeam || game.lobby.settings.mode != GameMode.CLASSIC
        return if (game.isHost || self.ready || !placed) null else games.setReady(true)
    }

    fun setRole(playerId: String, role: Role) = perform { games.setRole(playerId, role) }

    fun shuffleRoles() = perform { games.shuffleRoles() }

    fun kick(playerId: String) = perform { games.kick(playerId) }

    fun start() = perform {
        val lobby = _state.value.game?.lobby
        val zone = lobby?.zone
        val count = lobby?.placesNeeded ?: 0
        val found = if (zone == null || count == 0) emptyList() else places.find(zone, count)
        // Sans zone, c'est le serveur qui explique le refus.
        if (zone != null && found.size < count) return@perform GameError.PLACES_MISSING
        if (lobby?.obstacle == null && settings.settings.first().adsEnabled) ads.play()
        games.start(found)
    }

    fun leave() = perform { games.leave() }

    fun saveSettings(settings: GameSettings) = perform {
        games.updateSettings(settings).also { error ->
            if (error == null) _state.update { it.copy(saved = true) }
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
