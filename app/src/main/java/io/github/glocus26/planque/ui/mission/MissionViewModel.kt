package io.github.glocus26.planque.ui.mission

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemsState
import io.github.glocus26.planque.domain.MiniGame
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.MissionReward
import io.github.glocus26.planque.domain.PhoneSenses
import io.github.glocus26.planque.domain.PulseGame
import io.github.glocus26.planque.domain.QuestionGame
import io.github.glocus26.planque.domain.SequenceGame
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.TimedGame
import io.github.glocus26.planque.domain.playableWith
import io.github.glocus26.planque.ui.mission.MissionUiState.Stage
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MissionUiState(
    /** null si l'écran n'a plus de raison d'être : partie finie, ou écran restauré sans elle. */
    val mission: Mission? = null,
    val stage: Stage = Stage.Briefing,
    val nearby: Boolean = false,
    /** Attente après un échec. */
    val retrySeconds: Int = 0,
    /** Touche de la séquence allumée, ou rang du chiffre en train de vibrer. */
    val litPad: Int? = null,
    /** La séquence ou le code est en cours de démonstration. */
    val showing: Boolean = false,
    /** Change à chaque étape et à chaque seconde d'un jeu, pour rafraîchir l'écran. */
    val progress: Progress? = null,
    /** Question de la mission spéciale. */
    val question: String? = null,
    /** Essai hors partie, dans la version de développement. */
    val training: Boolean = false,
) {
    data class Progress(val step: Int, val secondsLeft: Int)

    sealed interface Stage {
        data object Briefing : Stage
        data class Playing(val game: MiniGame) : Stage
        data object Lost : Stage
        data object Sending : Stage

        /** Réussie, mais le serveur ne l'a pas enregistrée. */
        data class Refused(val error: ItemError) : Stage

        /** [clue] : une fausse zone d'extraction est aussi écartée. */
        data class Won(val reward: MissionReward, val clue: Boolean = false) : Stage

        /** Essai réussi en [seconds] : rien n'est envoyé. */
        data class Practiced(val seconds: Int) : Stage

        /** L'autre camp ou un équipier l'a réussie avant. */
        data object Taken : Stage
    }
}

@HiltViewModel
class MissionViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val items: GameItems,
    private val clock: ServerClock,
    senses: PhoneSenses,
) : ViewModel() {

    private data class Demo(val pad: Int? = null, val running: Boolean = false, val progress: MissionUiState.Progress? = null)

    private val trained: Mission? = handle.get<String>(TRAINING)?.let { name ->
        Mission(name, Mission.Kind.RELAY, Mission.Challenge.valueOf(name), GeoPoint(0.0, 0.0))
    }
    private var startedAt = 0L
    private val mission: Mission? = (trained ?: handle.get<String>(MISSION_ID)?.let { id ->
        items.state.value.items?.missions?.find { it.id == id }
    })?.let { it.copy(challenge = it.challenge.playableWith(senses)) }
    private val stage = MutableStateFlow<Stage>(Stage.Briefing)
    private val demo = MutableStateFlow(Demo())
    private val retrySeconds = MutableStateFlow(0)

    /** À renvoyer telle quelle si le serveur n'a pas répondu. */
    private var answer: String? = null

    val state: StateFlow<MissionUiState> = combine(stage, demo, retrySeconds, items.state, ::describe)
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            describe(stage.value, demo.value, retrySeconds.value, items.state.value),
        )

    init {
        waitForRetry()
    }

    private fun describe(stage: Stage, demo: Demo, retry: Int, items: ItemsState): MissionUiState {
        if (trained != null) {
            return MissionUiState(
                mission = mission,
                stage = stage,
                nearby = true,
                litPad = demo.pad,
                showing = demo.running,
                progress = demo.progress,
                training = true,
            )
        }
        val known = items.items?.missions
        val gone = known != null && known.none { it.id == mission?.id }
        val unfinished = stage is Stage.Briefing || stage is Stage.Playing || stage is Stage.Lost
        return MissionUiState(
            mission = mission.takeIf { known != null },
            stage = if (gone && unfinished) Stage.Taken else stage,
            nearby = items.nearby != null && items.nearby.id == mission?.id,
            retrySeconds = retry,
            litPad = demo.pad,
            showing = demo.running,
            progress = demo.progress,
            question = items.items?.question,
        )
    }

    fun start() {
        val mission = mission ?: return
        val ready = stage.value is Stage.Briefing || stage.value is Stage.Lost || stage.value is Stage.Practiced
        if (!ready || !state.value.nearby || state.value.retrySeconds > 0) return
        startedAt = clock.now()
        val game = MiniGame.of(mission.challenge)
        if (game is SequenceGame) demonstrate(game)
        if (game is PulseGame) transmit(game)
        stage.value = Stage.Playing(game)
        if (game is TimedGame) countDown(game)
    }

    private fun countDown(game: TimedGame) {
        viewModelScope.launch {
            while (game.outcome == MiniGame.Outcome.PLAYING) {
                show(game)
                delay(TICK)
                game.advance(TICK)
            }
            check()
        }
    }

    private fun show(game: TimedGame) {
        demo.value = Demo(progress = MissionUiState.Progress(game.step, game.secondsLeft))
    }

    /** Réponse [index] parmi celles affichées. */
    fun choose(index: Int) {
        val game = (stage.value as? Stage.Playing)?.game as? TimedGame ?: return
        game.choose(index)
        show(game)
        check()
    }

    /** À appeler après chaque coup. */
    fun check() {
        val game = (stage.value as? Stage.Playing)?.game ?: return
        when (game.outcome) {
            MiniGame.Outcome.PLAYING -> Unit
            MiniGame.Outcome.WON -> send()
            MiniGame.Outcome.LOST -> {
                lose()
                if (trained == null) mission?.let { viewModelScope.launch { items.reportFailure(it) } }
            }
        }
    }

    private fun lose() {
        if (trained == null) {
            items.missionFailed()
            waitForRetry()
        }
        stage.value = Stage.Lost
    }

    /** Réponse à la question de la mission spéciale. */
    fun answer(text: String) {
        if ((stage.value as? Stage.Playing)?.game != QuestionGame || text.isBlank()) return
        answer = text.trim()
        send()
    }

    fun press(pad: Int) {
        val game = (stage.value as? Stage.Playing)?.game as? SequenceGame ?: return
        if (demo.value.running) return
        val roundDone = game.press(pad)
        check()
        if (roundDone && game.outcome == MiniGame.Outcome.PLAYING) demonstrate(game)
    }

    private fun demonstrate(game: SequenceGame) {
        demo.value = Demo(running = true)
        viewModelScope.launch {
            delay(PAUSE)
            for (pad in game.steps) {
                demo.value = Demo(pad, running = true)
                delay(LIT)
                demo.value = Demo(running = true)
                delay(UNLIT)
            }
            demo.value = Demo()
        }
    }

    private val pulse get() = ((stage.value as? Stage.Playing)?.game as? PulseGame)?.takeIf { !demo.value.running }

    fun enterDigit(digit: Int) {
        val game = pulse ?: return
        game.enter(digit)
        show(game)
        check()
    }

    fun eraseDigit() {
        val game = pulse ?: return
        game.erase()
        show(game)
    }

    fun hearAgain() {
        val game = pulse ?: return
        if (game.replay()) transmit(game)
    }

    private fun show(game: PulseGame) {
        // Le même nombre de chiffres peut suivre une erreur : elle compte aussi.
        demo.value = Demo(progress = MissionUiState.Progress(game.entered.size + 10 * game.mistakes, 0))
    }

    /** L'écran fait vibrer chaque chiffre quand son rang s'allume. */
    private fun transmit(game: PulseGame) {
        demo.value = Demo(running = true)
        viewModelScope.launch {
            delay(PulseGame.PAUSE)
            game.code.forEachIndexed { index, digit ->
                demo.value = Demo(index, running = true)
                delay(digit * (PulseGame.BEAT + PulseGame.REST))
                demo.value = Demo(running = true)
                delay(PulseGame.PAUSE)
            }
            show(game)
        }
    }

    /** Envoie la réussite. Après un refus, le joueur peut la renvoyer sans rejouer. */
    fun send() {
        val mission = mission ?: return
        if (trained != null) {
            stage.value = Stage.Practiced(((clock.now() - startedAt) / 1000).toInt())
            return
        }
        stage.value = Stage.Sending
        viewModelScope.launch {
            val result = answer?.let { items.answer(mission, it) } ?: items.finish(mission)
            val reward = result.reward
            when {
                reward != null -> stage.value = Stage.Won(reward, result.clue)
                result.error == ItemError.WRONG_ANSWER -> lose()
                else -> stage.value = Stage.Refused(result.error ?: ItemError.NETWORK)
            }
        }
    }

    private fun waitForRetry() {
        retrySeconds.value = secondsBeforeRetry()
        viewModelScope.launch {
            while (retrySeconds.value > 0) {
                delay(1000)
                retrySeconds.value = secondsBeforeRetry()
            }
        }
    }

    private fun secondsBeforeRetry(): Int =
        ((items.missionRetryAt - clock.now() + 999) / 1000).toInt().coerceAtLeast(0)

    companion object {
        const val MISSION_ID = "missionId"

        /** Nom du défi à essayer hors partie, à la place de [MISSION_ID]. */
        const val TRAINING = "training"
        private const val PAUSE = 700L
        private const val TICK = 250L
        private const val LIT = 450L
        private const val UNLIT = 200L
    }
}
