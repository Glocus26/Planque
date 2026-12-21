package io.github.glocus26.planque.domain

import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/**
 * La pub vidéo que l'hôte peut faire passer avant de lancer. La vidéo est dans l'app ; le serveur donne l'heure à
 * laquelle elle commence, et tous les téléphones montrent la même image, sauf ceux des membres Planque+.
 */
class AdBreak @Inject constructor(
    private val games: GameRepository,
    private val clock: ServerClock,
    private val settings: SettingsRepository,
) {

    /** Heure de début de la pub à montrer maintenant ; null quand il n'y en a pas. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val current: Flow<Long?> = combine(
        games.state.map { state -> (state as? GameState.Joined)?.lobby?.takeIf { it.startedAt == null }?.adAt },
        settings.settings.map { it.profile.plus },
    ) { at, plus -> at.takeUnless { plus } }
        .distinctUntilChanged()
        .transformLatest { at ->
            val left = if (at == null) 0 else at + DURATION + GRACE - clock.now()
            if (left > 0) {
                emit(at)
                delay(left)
            }
            emit(null)
        }
        .distinctUntilChanged()

    /** Pour l'hôte : revient une fois la vidéo finie. Une pub qui ne part pas n'empêche jamais de jouer. */
    suspend fun play() {
        if (games.playAd() != null) return
        val at = (games.state.value as? GameState.Joined)?.lobby?.adAt ?: return
        delay(at + DURATION - clock.now())
    }

    companion object {
        /** Durée de res/raw/ad_ddc_chat.mp4. */
        const val DURATION = 13_500L

        /** La dernière image reste le temps que la partie se lance, sans repasser par le salon. */
        const val GRACE = 3_000L
    }
}
