package io.github.glocus26.planque.ui.replay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Replay
import io.github.glocus26.planque.domain.TrackStore
import io.github.glocus26.planque.domain.Zone
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReplayUiState(
    val loaded: Boolean = false,
    /** Aucun trajet sur ce téléphone. */
    val empty: Boolean = false,
    val zone: Zone? = null,
    val trails: List<Replay.Trail> = emptyList(),
    val nicknames: Map<String, String> = emptyMap(),
    val ownId: String = "",
    val ownMeters: Int = 0,
    /** De 0 à 1. */
    val progress: Float = 0f,
    val seconds: Long = 0,
    val playing: Boolean = false,
)

/** La partie est lue une fois : le replay reste ouvert même si l'hôte ramène tout le monde au salon. */
@HiltViewModel
class ReplayViewModel @Inject constructor(games: GameRepository, store: TrackStore) : ViewModel() {

    private val _state = MutableStateFlow(ReplayUiState())
    val state: StateFlow<ReplayUiState> = _state.asStateFlow()

    private var replay = Replay(emptyList())
    private var playing: Job? = null

    init {
        val game = games.state.value as? GameState.Joined
        val key = game?.lobby?.run { timeline?.trackKey(id) }
        viewModelScope.launch {
            replay = Replay(key?.let { store.load(it) }.orEmpty())
            _state.value = ReplayUiState(
                loaded = true,
                empty = replay.isEmpty,
                zone = game?.lobby?.zone,
                nicknames = game?.lobby?.players.orEmpty().associate { it.id to it.nickname },
                ownId = game?.ownId.orEmpty(),
                ownMeters = game?.let { replay.meters(it.ownId) } ?: 0,
            )
            show(1f)
        }
    }

    fun seek(progress: Float) {
        pause()
        show(progress)
    }

    fun togglePlay() {
        if (playing != null) return pause()
        if (replay.isEmpty) return
        var progress = _state.value.progress.takeIf { it < 1f } ?: 0f
        _state.update { it.copy(playing = true) }
        playing = viewModelScope.launch {
            while (progress < 1f) {
                show(progress)
                delay(FRAME)
                progress += FRAME.toFloat() / LENGTH
            }
            show(1f)
            pause()
        }
    }

    fun pause() {
        playing?.cancel()
        playing = null
        _state.update { it.copy(playing = false) }
    }

    private fun show(progress: Float) {
        val elapsed = ((replay.end - replay.start) * progress.toDouble()).toLong()
        _state.update {
            it.copy(progress = progress, seconds = elapsed / 1000, trails = replay.trails(replay.start + elapsed))
        }
    }

    private companion object {
        const val FRAME = 100L

        /** Une partie entière défile en trente secondes. */
        const val LENGTH = 30_000L
    }
}
