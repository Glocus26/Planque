package io.github.glocus26.planque.ui.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.VoiceChat
import io.github.glocus26.planque.domain.VoiceState
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class VoiceUiState(
    val status: VoiceState.Status = VoiceState.Status.OFF,
    val speaking: Boolean = false,
    /** Pseudos des joueurs en train de parler. */
    val speakers: List<String> = emptyList(),
    /** Le camp du joueur ; null dans le salon, où tout le monde s'entend. */
    val team: Role? = null,
    /** La partie est lancée, mais tout le monde s'entend jusqu'au départ des chasseurs. */
    val everyone: Boolean = false,
)

/** Sert le bloc vocal du salon et de la partie. */
@HiltViewModel
class VoiceViewModel @Inject constructor(
    games: GameRepository,
    private val voice: VoiceChat,
) : ViewModel() {

    val state: StateFlow<VoiceUiState> = combine(games.state, voice.state, voice.everyone) { game, voice, everyone ->
        val joined = game as? GameState.Joined
        VoiceUiState(
            status = voice.status,
            speaking = voice.speaking,
            speakers = joined?.lobby?.players.orEmpty().filter { it.id in voice.speakerIds }.map { it.nickname },
            team = joined?.self?.role?.takeIf { joined.lobby.startedAt != null },
            everyone = everyone,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), VoiceUiState())

    fun setJoined(joined: Boolean) = voice.setJoined(joined)

    fun talk(pressed: Boolean) = voice.talk(pressed)
}
