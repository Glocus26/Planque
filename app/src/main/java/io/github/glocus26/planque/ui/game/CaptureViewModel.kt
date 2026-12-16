package io.github.glocus26.planque.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.CaptureCode
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ServerClock
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CaptureUiState(
    /** Fugitifs à portée. */
    val nicknames: List<String> = emptyList(),
    val secondsLeft: Int = 0,
    val busy: Boolean = false,
    val problem: Problem? = null,
    val captured: Boolean = false,
) {
    sealed interface Problem {
        data object IncompleteCode : Problem
        data class Refused(val error: ItemError) : Problem
    }
}

@HiltViewModel
class CaptureViewModel @Inject constructor(
    games: GameRepository,
    private val items: GameItems,
    private val clock: ServerClock,
) : ViewModel() {

    private data class Attempt(
        val busy: Boolean = false,
        val problem: CaptureUiState.Problem? = null,
        val captured: Boolean = false,
    )

    private val attempt = MutableStateFlow(Attempt())
    private val ticks = flow {
        while (true) {
            emit(clock.now())
            delay(1000)
        }
    }

    val state: StateFlow<CaptureUiState> =
        combine(games.state, items.state, attempt, ticks) { game, known, attempt, now ->
            val open = known.items?.encounters.orEmpty().filter { it.expiresAt > now }
            val players = (game as? GameState.Joined)?.lobby?.players.orEmpty()
            CaptureUiState(
                nicknames = open.mapNotNull { near -> players.find { it.id == near.playerId }?.nickname },
                secondsLeft = open.maxOfOrNull { ((it.expiresAt - now + 999) / 1000).toInt() } ?: 0,
                busy = attempt.busy,
                problem = attempt.problem,
                captured = attempt.captured,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), CaptureUiState())

    fun capture(raw: String) {
        if (attempt.value.busy || attempt.value.captured) return
        val code = CaptureCode.parse(raw)
        if (code == null) {
            attempt.value = Attempt(problem = CaptureUiState.Problem.IncompleteCode)
            return
        }
        attempt.value = Attempt(busy = true)
        viewModelScope.launch {
            val error = items.capture(code)
            attempt.value = Attempt(
                problem = error?.let { CaptureUiState.Problem.Refused(it) },
                captured = error == null,
            )
        }
    }

    fun onCodeEdited() {
        if (attempt.value.problem != null) attempt.value = Attempt()
    }
}
