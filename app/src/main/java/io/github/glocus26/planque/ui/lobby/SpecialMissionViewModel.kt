package io.github.glocus26.planque.ui.lobby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.SpecialMission
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.ui.map.GameMapView
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SpecialMissionUiState(
    val zone: Zone? = null,
    /** Une mission attend déjà le lancement. Le serveur ne la renvoie pas : elle se remplace ou se retire. */
    val prepared: Boolean = false,
    val point: GeoPoint? = null,
    val problem: Problem? = null,
    val busy: Boolean = false,
    val error: GameError? = null,
    /** Enregistrée ou retirée, ou plus rien à régler ici : retour au salon. */
    val closed: Boolean = false,
) {
    enum class Problem { OUTSIDE_ZONE, INCOMPLETE }
}

@HiltViewModel
class SpecialMissionViewModel @Inject constructor(private val games: GameRepository) : ViewModel() {

    private val _state = MutableStateFlow(SpecialMissionUiState())
    val state: StateFlow<SpecialMissionUiState> = _state.asStateFlow()

    /** Endroit de la carte à retrouver quand l'écran est recréé. */
    var viewpoint: GameMapView.Viewpoint? = null

    init {
        viewModelScope.launch {
            games.state.collect { game ->
                val lobby = (game as? GameState.Joined)?.takeIf { it.isHost }?.lobby?.takeIf { it.startedAt == null }
                _state.update {
                    if (lobby?.zone == null) {
                        it.copy(closed = true)
                    } else {
                        it.copy(zone = lobby.zone, prepared = lobby.settings.specialMission)
                    }
                }
            }
        }
    }

    fun onMapTapped(point: GeoPoint) = _state.update {
        val inside = it.zone?.let { zone -> point in zone } == true
        when {
            it.busy -> it
            inside -> it.copy(point = point, problem = null, error = null)
            else -> it.copy(problem = SpecialMissionUiState.Problem.OUTSIDE_ZONE, error = null)
        }
    }

    fun save(question: String, answer: String) {
        val mission = _state.value.point?.let { SpecialMission.of(it, question, answer) }
        if (mission == null) {
            _state.update { it.copy(problem = SpecialMissionUiState.Problem.INCOMPLETE, error = null) }
        } else {
            send(mission)
        }
    }

    fun remove() = send(null)

    private fun send(mission: SpecialMission?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null, error = null) }
        viewModelScope.launch {
            val error = games.setSpecialMission(mission)
            _state.update { it.copy(busy = false, error = error, closed = it.closed || error == null) }
        }
    }
}
