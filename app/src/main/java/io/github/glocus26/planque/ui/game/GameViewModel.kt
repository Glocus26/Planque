package io.github.glocus26.planque.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Encounter
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSession
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemsState
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.SessionState
import io.github.glocus26.planque.domain.Timeline
import io.github.glocus26.planque.ui.map.GameMapView
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GameUiState(
    /** null pendant le chargement. */
    val game: GameState.Joined? = null,
    val phase: Timeline.Phase? = null,
    /** Jusqu'au départ des chasseurs, puis jusqu'à la fin. */
    val remainingSeconds: Long = 0,
    /** null s'il n'y a plus de révélation à venir. */
    val nextRevealSeconds: Long? = null,
    /** Avant l'ouverture des zones d'extraction. 0 une fois ouvertes, null s'il n'y en a pas. */
    val zonesOpenSeconds: Long? = null,
    /** Captures possibles en ce moment. */
    val encounters: List<Encounter> = emptyList(),
    val encounterSeconds: Long = 0,
    val session: SessionState = SessionState(),
    val items: ItemsState = ItemsState(),
    val busy: Boolean = false,
    val error: GameError? = null,
    val itemError: ItemError? = null,
    /** L'hôte a ramené tout le monde au salon. */
    val backToLobby: Boolean = false,
    val closed: Boolean = false,
)

@HiltViewModel
class GameViewModel @Inject constructor(
    private val games: GameRepository,
    session: GameSession,
    private val items: GameItems,
    private val clock: ServerClock,
) : ViewModel() {

    private data class Action(
        val busy: Boolean = false,
        val error: GameError? = null,
        val itemError: ItemError? = null,
    )

    /** Ce que le service de partie tient à jour. */
    private data class Live(val session: SessionState, val items: ItemsState)

    private val action = MutableStateFlow(Action())
    private val resumeFailed = MutableStateFlow(false)

    /** Endroit de la carte à retrouver quand l'écran est recréé. */
    var viewpoint: GameMapView.Viewpoint? = null

    /** Le chrono ne tourne que si l'écran est visible. */
    val state: StateFlow<GameUiState> =
        combine(games.state, combine(session.state, items.state, ::Live), action, resumeFailed, seconds(), ::describe)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), GameUiState())

    init {
        // L'app a été relancée directement sur cet écran.
        if (games.state.value == GameState.Unknown) {
            viewModelScope.launch { resumeFailed.value = games.resume() != null }
        }
    }

    private fun describe(
        game: GameState,
        live: Live,
        action: Action,
        resumeFailed: Boolean,
        now: Long,
    ): GameUiState {
        if (game is GameState.None || (game == GameState.Unknown && resumeFailed)) return GameUiState(closed = true)
        if (game !is GameState.Joined) return GameUiState()
        val timeline = game.lobby.timeline ?: return GameUiState(game, backToLobby = true)
        val phase = timeline.phaseAt(now)
        val encounters = live.items.items?.encounters.orEmpty().filter { it.expiresAt > now }
        return GameUiState(
            game = game,
            phase = phase,
            remainingSeconds = when (phase) {
                is Timeline.Phase.HeadStart -> secondsUntil(phase.releaseAt, now)
                is Timeline.Phase.Hunt -> secondsUntil(phase.endAt, now)
                Timeline.Phase.Over -> 0
            },
            nextRevealSeconds = (phase as? Timeline.Phase.Hunt)?.nextRevealAt?.let { secondsUntil(it, now) },
            zonesOpenSeconds = secondsUntil(timeline.zonesOpenAt, now).coerceAtLeast(0)
                .takeIf { live.items.items?.zones.orEmpty().isNotEmpty() },
            encounters = encounters,
            encounterSeconds = encounters.maxOfOrNull { secondsUntil(it.expiresAt, now) } ?: 0,
            session = live.session,
            items = live.items,
            busy = action.busy,
            error = action.error,
            itemError = action.itemError,
        )
    }

    private fun secondsUntil(time: Long, now: Long): Long = (time - now + 999) / 1000

    private fun seconds(): Flow<Long> = flow {
        while (true) {
            val now = clock.now()
            emit(now)
            delay(1000 - now % 1000)
        }
    }

    fun stop() = perform { games.stop() }

    fun leave() = perform { games.leave() }

    fun use(item: Item) = act { items.use(item) }

    fun contact() = act { items.contact() }

    private fun act(request: suspend () -> ItemError?) {
        if (action.value.busy) return
        action.value = Action(busy = true)
        viewModelScope.launch {
            val result = Action(itemError = request())
            action.value = result
            // Il prend la place des avertissements sur le GPS et la zone.
            delay(ITEM_ERROR_SHOWN_FOR)
            action.compareAndSet(result, Action())
        }
    }

    private fun perform(request: suspend () -> GameError?) {
        if (action.value.busy) return
        action.value = Action(busy = true)
        viewModelScope.launch { action.value = Action(error = request()) }
    }

    private companion object {
        const val ITEM_ERROR_SHOWN_FOR = 6_000L
    }
}
