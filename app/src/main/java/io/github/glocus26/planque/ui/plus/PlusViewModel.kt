package io.github.glocus26.planque.ui.plus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.SettingsRepository
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlusUiState(
    /** null pendant le chargement. */
    val nickname: Nickname? = null,
    val profile: Profile = Profile(),
    val since: Long? = null,
    val payment: Payment = Payment.NONE,
    /** Planque+ n'a pas pu être rendu. */
    val leaveFailed: Boolean = false,
    /** La partie vient d'être lancée : elle passe avant cette page. */
    val closed: Boolean = false,
) {
    enum class Payment { NONE, PROCESSING, ACCEPTED, FAILED }

    /** Pendant le paiement, la page garde son offre : la carte de membre arrive avec la fête. */
    val member: Boolean get() = profile.plus && (payment == Payment.NONE || payment == Payment.FAILED)
}

/** Ddc Pay est une monnaie de jeu : rien n'est débité, et rien ne quitte le téléphone. */
@HiltViewModel
class PlusViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val games: GameRepository,
    private val clock: ServerClock,
) : ViewModel() {

    private val _state = MutableStateFlow(PlusUiState())
    val state: StateFlow<PlusUiState> = _state.asStateFlow()

    init {
        val alreadyStarted = games.state.value.started
        viewModelScope.launch {
            repository.settings.collect { settings ->
                _state.update {
                    it.copy(nickname = settings.nickname, profile = settings.profile, since = settings.plusSince)
                }
            }
        }
        viewModelScope.launch {
            games.state.collect { game -> _state.update { it.copy(closed = game.started && !alreadyStarted) } }
        }
        viewModelScope.launch {
            try {
                repository.setPlusSeen()
            } catch (_: IOException) {
                // La page se proposera encore une fois au prochain lancement.
            }
        }
    }

    fun pay() {
        val current = _state.value
        val busy = current.payment == PlusUiState.Payment.PROCESSING || current.payment == PlusUiState.Payment.ACCEPTED
        if (busy || current.profile.plus) return
        _state.update { it.copy(payment = PlusUiState.Payment.PROCESSING) }
        viewModelScope.launch {
            delay(PROCESSING_MILLIS)
            val payment = try {
                repository.setPlusSince(clock.now())
                repository.setProfile(repository.settings.first().profile.copy(plus = true))
                PlusUiState.Payment.ACCEPTED
            } catch (_: IOException) {
                PlusUiState.Payment.FAILED
            }
            _state.update { it.copy(payment = payment) }
        }
    }

    /** La fête a commencé : la carte de membre peut prendre la place de l'offre. */
    fun onUnlockShown() = _state.update { it.copy(payment = PlusUiState.Payment.NONE) }

    /** Rend aussi ce qui allait avec : l'avatar, et l'agent choisi au salon. */
    fun leave() {
        _state.update { it.copy(leaveFailed = false) }
        viewModelScope.launch {
            try {
                repository.setProfile(Profile())
            } catch (_: IOException) {
                _state.update { it.copy(leaveFailed = true) }
                return@launch
            }
            val game = games.state.value as? GameState.Joined
            if (game?.lobby?.startedAt == null && game?.self?.agent?.plus == true) games.chooseAgent(null)
        }
    }

    private val GameState.started get() = (this as? GameState.Joined)?.lobby?.startedAt != null

    companion object {
        /** Assez pour y croire, pas assez pour s'impatienter. */
        const val PROCESSING_MILLIS = 1_300L
    }
}
