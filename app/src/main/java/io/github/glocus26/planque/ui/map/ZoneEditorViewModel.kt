package io.github.glocus26.planque.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.CurrentLocation
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Zone
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ZoneEditorUiState(
    val shape: Shape = Shape.CIRCLE,
    val center: GeoPoint? = null,
    val radiusMeters: Int = DEFAULT_RADIUS_METERS,
    val points: List<GeoPoint> = emptyList(),
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: GameError? = null,
    val locating: Boolean = false,
    /** Satellites captés pendant la recherche. */
    val satellites: Int = 0,
    val locationProblem: LocationProblem? = null,
    /** Zone ou position à montrer une fois, puis [ZoneEditorViewModel.onFramed]. */
    val frame: Frame? = null,
    /** Plus hôte, ou plus dans la partie. */
    val closed: Boolean = false,
) {
    enum class Shape { CIRCLE, POLYGON }
    enum class LocationProblem { DENIED, DISABLED, NOT_FOUND }

    data class Frame(val zone: Zone, val animate: Boolean)

    /** Points que l'on peut glisser : seulement le centre d'un cercle. */
    val handles: List<GeoPoint> get() = if (shape == Shape.CIRCLE) listOfNotNull(center) else emptyList()

    /** Le doigt dessine au lieu de déplacer la carte. */
    val tracing: Boolean get() = shape == Shape.POLYGON && points.isEmpty() && !saving

    val outline: List<GeoPoint>
        get() = if (shape == Shape.CIRCLE) circle?.outline.orEmpty() else points

    val problem: Zone.Problem?
        get() = when {
            shape == Shape.CIRCLE -> Zone.Problem.INCOMPLETE.takeIf { center == null }
            points.isEmpty() -> Zone.Problem.INCOMPLETE
            else -> Zone.Polygon(points).problem()
        }

    /** La zone dessinée, ou null si elle n'est pas valable. */
    val zone: Zone?
        get() = when {
            problem != null -> null
            shape == Shape.CIRCLE -> circle
            else -> Zone.Polygon(points)
        }

    private val circle get() = center?.let { Zone.Circle(it, radiusMeters) }

    companion object {
        const val DEFAULT_RADIUS_METERS = 500
    }
}

@HiltViewModel
class ZoneEditorViewModel @Inject constructor(
    private val games: GameRepository,
    private val location: CurrentLocation,
) : ViewModel() {

    private val _state = MutableStateFlow(ZoneEditorUiState())
    val state: StateFlow<ZoneEditorUiState> = _state.asStateFlow()

    /** Endroit de la carte à retrouver quand l'écran est recréé. */
    var viewpoint: GameMapView.Viewpoint? = null

    init {
        viewModelScope.launch {
            val zone = games.state.filterIsInstance<GameState.Joined>().first().lobby.zone
            if (zone != null) _state.update { it.startingFrom(zone) }
        }
        viewModelScope.launch {
            games.state.collect { game ->
                if (game is GameState.None || (game is GameState.Joined && (!game.isHost || game.lobby.startedAt != null))) {
                    _state.update { it.copy(closed = true) }
                }
            }
        }
    }

    private fun ZoneEditorUiState.startingFrom(zone: Zone): ZoneEditorUiState {
        val framed = copy(frame = ZoneEditorUiState.Frame(zone, animate = false))
        return when (zone) {
            is Zone.Circle -> framed.copy(center = zone.center, radiusMeters = zone.radiusMeters)
            is Zone.Polygon -> framed.copy(shape = ZoneEditorUiState.Shape.POLYGON, points = zone.points)
        }
    }

    fun setShape(shape: ZoneEditorUiState.Shape) = _state.update { it.copy(shape = shape, error = null) }

    fun setRadius(meters: Int) = _state.update { it.copy(radiusMeters = meters, error = null) }

    fun onMapTapped(point: GeoPoint) = _state.update { state ->
        if (state.saving || state.shape != ZoneEditorUiState.Shape.CIRCLE) return@update state
        val frame = ZoneEditorUiState.Frame(Zone.Circle(point, state.radiusMeters), animate = true)
        // Le premier appui se fait souvent de loin : on s'approche pour régler le rayon.
        state.copy(center = point, error = null, frame = frame.takeIf { state.center == null })
    }

    fun onCenterMoved(point: GeoPoint) = _state.update { state ->
        if (state.saving || state.shape != ZoneEditorUiState.Shape.CIRCLE) state else state.copy(center = point, error = null)
    }

    /** [trace] : le chemin du doigt, d'un seul geste. */
    fun onTraced(trace: List<GeoPoint>) = _state.update { state ->
        if (!state.tracing) state else state.copy(points = Zone.Polygon.traced(trace)?.points.orEmpty(), error = null)
    }

    fun clearTrace() = _state.update { if (it.saving) it else it.copy(points = emptyList(), error = null) }

    fun save() {
        val state = _state.value
        val zone = state.zone ?: return
        if (state.saving || state.saved) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val error = games.updateZone(zone)
            _state.update { it.copy(saving = false, saved = error == null, error = error) }
        }
    }

    /** Centre la carte sur le téléphone. À appeler avec la permission de localisation. */
    fun locate() {
        if (_state.value.locating) return
        _state.update { it.copy(locating = true, satellites = 0, locationProblem = null) }
        viewModelScope.launch {
            val result = location.find { satellites -> _state.update { it.copy(satellites = satellites) } }
            _state.update {
                val done = it.copy(locating = false)
                when (result) {
                    is CurrentLocation.Result.Found -> {
                        val around = Zone.Circle(result.point, it.radiusMeters)
                        done.copy(frame = ZoneEditorUiState.Frame(around, animate = true))
                    }
                    CurrentLocation.Result.Disabled ->
                        done.copy(locationProblem = ZoneEditorUiState.LocationProblem.DISABLED)
                    CurrentLocation.Result.NotFound ->
                        done.copy(locationProblem = ZoneEditorUiState.LocationProblem.NOT_FOUND)
                }
            }
        }
    }

    fun onLocationDenied() =
        _state.update { it.copy(locationProblem = ZoneEditorUiState.LocationProblem.DENIED) }

    fun onFramed() = _state.update { it.copy(frame = null) }
}
