package io.github.glocus26.planque.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.Encounter
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameItems
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSession
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Item
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemsState
import io.github.glocus26.planque.domain.Pact
import io.github.glocus26.planque.domain.Power
import io.github.glocus26.planque.domain.Sensor
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.SessionState
import io.github.glocus26.planque.domain.Settings
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.Timeline
import io.github.glocus26.planque.ui.game.PowersState.Status
import io.github.glocus26.planque.ui.map.GameMapView
import java.io.IOException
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
    /** Ce qui va s'ajouter à la carte, et dans combien de temps. null quand tout y est. */
    val nextStage: Timeline.Stage? = null,
    val nextStageSeconds: Long = 0,
    val zonesOpen: Boolean = false,
    /** Captures possibles en ce moment. */
    val encounters: List<Encounter> = emptyList(),
    val encounterSeconds: Long = 0,
    val session: SessionState = SessionState(),
    val items: ItemsState = ItemsState(),
    /** null si le joueur ne peut pas en utiliser en ce moment. */
    val powers: PowersState? = null,
    /** Le joueur doit montrer un endroit sur la carte. */
    val aim: Aim? = null,
    /** Le joueur est dans un cercle qu'il doit quitter à temps. */
    val escape: Escape? = null,
    /** Il doit s'éloigner d'une explosion avant de chercher un contact. */
    val retreating: Boolean = false,
    /** Durée du piratage de l'écran. */
    val hackedSeconds: Long? = null,
    val sensors: List<Sensor> = emptyList(),
    /** Offre du QG, et le temps qu'il reste pour répondre. */
    val pact: Pact? = null,
    val pactSeconds: Long = 0,
    val busy: Boolean = false,
    val error: GameError? = null,
    val itemError: ItemError? = null,
    /** L'hôte a ramené tout le monde au salon. */
    val backToLobby: Boolean = false,
    val closed: Boolean = false,
    /** On ne joue pas sans position : la partie attend derrière l'écran des autorisations. */
    val locationMissing: Boolean = false,
    val pause: Pause? = null,
    /** Le joueur vient d'être capturé : la grille doit se refermer, une fois. */
    val caged: Boolean = false,
    /** Consignes de sécurité à montrer avant la première partie. */
    val safetyUnread: Boolean = false,
)

sealed interface Aim {
    /** Une direction à observer. */
    data object Power : Aim

    /** Un endroit, pour un objet. */
    data class Place(val item: Item) : Aim
}

data class Escape(val kind: Sensor.Kind, val seconds: Long)

/** [by] : qui l'a demandée, null s'il est parti. */
data class Pause(val by: String?, val canResume: Boolean)

data class PowersState(val agent: Agent, val ability: Status, val ultimate: Status) {
    sealed interface Status {
        data object Ready : Status
        data class Active(val seconds: Long) : Status
        data class Recharging(val seconds: Long) : Status
        data object Used : Status
    }
}

@HiltViewModel
class GameViewModel @Inject constructor(
    private val games: GameRepository,
    private val session: GameSession,
    private val items: GameItems,
    private val clock: ServerClock,
    access: DeviceAccess,
    private val settings: SettingsRepository,
) : ViewModel() {

    private data class Action(
        val busy: Boolean = false,
        val error: GameError? = null,
        val itemError: ItemError? = null,
        val aim: Aim? = null,
        val cageSeen: Long? = null,
    )

    /** Ce que le service de partie tient à jour. */
    private data class Live(val session: SessionState, val items: ItemsState, val access: Access, val settings: Settings)

    private val action = MutableStateFlow(Action())
    private val aim = MutableStateFlow<Aim?>(null)

    /** Capture dont la grille a déjà été montrée. */
    private val cageSeen = MutableStateFlow<Long?>(null)
    private val resumeFailed = MutableStateFlow(false)

    /** Endroit de la carte à retrouver quand l'écran est recréé. */
    var viewpoint: GameMapView.Viewpoint? = null

    /** Le chrono ne tourne que si l'écran est visible. */
    val state: StateFlow<GameUiState> =
        combine(
            games.state,
            combine(session.state, items.state, access.state, settings.settings, ::Live),
            combine(action, aim, cageSeen) { action, aim, seen -> action.copy(aim = aim, cageSeen = seen) },
            resumeFailed,
            seconds(),
            ::describe,
        )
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
        time: Long,
    ): GameUiState {
        if (game is GameState.None || (game == GameState.Unknown && resumeFailed)) return GameUiState(closed = true)
        if (game !is GameState.Joined) return GameUiState()
        val timeline = game.lobby.timeline ?: return GameUiState(game, backToLobby = true)
        val now = timeline.gameTime(time)
        val phase = timeline.phaseAt(now)
        val next = game.self?.takeIf { phase is Timeline.Phase.Hunt && !it.isOut }?.role?.let { role ->
            timeline.stages(role).firstOrNull { it.at > now }
        }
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
            nextStage = next?.stage,
            nextStageSeconds = next?.let { secondsUntil(it.at, now) } ?: 0,
            zonesOpen = now >= timeline.zonesOpenAt && live.items.items?.zones.orEmpty().isNotEmpty(),
            encounters = encounters,
            encounterSeconds = encounters.maxOfOrNull { secondsUntil(it.expiresAt, now) } ?: 0,
            powers = live.items.items?.power?.takeIf { phase is Timeline.Phase.Hunt && live.session.running }?.let { describe(it, now) },
            aim = action.aim.takeIf { phase is Timeline.Phase.Hunt },
            escape = live.items.items?.sensors.orEmpty().firstNotNullOfOrNull { sensor ->
                val here = live.session.own?.point
                sensor.closesAt?.takeIf { it > now && !sensor.ours && here != null && here in sensor.area }
                    ?.let { Escape(sensor.kind, secondsUntil(it, now)) }
            },
            retreating = live.items.items?.sensors.orEmpty().any { it.kind == Sensor.Kind.RETREAT && it.until > now },
            hackedSeconds = live.items.items?.hackedUntil?.takeIf { it > now && phase != Timeline.Phase.Over }
                ?.let { secondsUntil(it, now) },
            sensors = live.items.items?.sensors.orEmpty().filter { it.until > now },
            pact = live.items.pact,
            pactSeconds = live.items.pact?.let { secondsUntil(it.until, now).coerceAtLeast(0) } ?: 0,
            session = live.session,
            items = live.items,
            busy = action.busy,
            error = action.error,
            itemError = action.itemError,
            locationMissing = !live.access.canPlay && phase != Timeline.Phase.Over && game.self?.isOut == false,
            pause = game.lobby.takeIf { it.pausedAt != null && phase != Timeline.Phase.Over }?.let { lobby ->
                Pause(
                    by = lobby.players.find { it.id == lobby.pausedBy }?.nickname,
                    canResume = game.isHost || lobby.pausedBy == game.ownId,
                )
            },
            caged = game.self?.capturedAt?.let { it != action.cageSeen && time - it < CAGE_MEMORY } == true,
            safetyUnread = !live.settings.safetyRead,
        )
    }

    private fun describe(power: Power, now: Long) = PowersState(
        agent = power.agent,
        ability = active(power.abilityUntil, now)
            ?: if (power.readyAt > now) Status.Recharging(secondsUntil(power.readyAt, now)) else Status.Ready,
        ultimate = active(power.ultimateUntil, now) ?: if (power.ultimateUsed) Status.Used else Status.Ready,
    )

    private fun active(until: Long?, now: Long): Status? =
        until?.takeIf { it > now }?.let { Status.Active(secondsUntil(it, now)) }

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

    fun skipHeadStart() = perform { games.skipHeadStart() }

    fun forceCapture(playerId: String) = perform { games.forceCapture(playerId) }

    fun pause() = perform { games.pause() }

    fun endPause() = perform { games.endPause() }

    /** La carte est à l'écran, ou ne l'est plus. */
    fun onScreen(visible: Boolean) = session.watch(visible)

    fun onCageShown() {
        cageSeen.value = (games.state.value as? GameState.Joined)?.self?.capturedAt
    }

    fun onSafetyRead() {
        viewModelScope.launch {
            try {
                settings.setSafetyRead()
            } catch (_: IOException) {
                // Elles reviendront à la prochaine partie.
            }
        }
    }

    /** Un objet qui vise attend que le joueur touche la carte. */
    fun use(item: Item) {
        if (item.kind.isAimed) aim.value = Aim.Place(item) else act { items.use(item) }
    }

    fun contact() = act { items.contact() }

    fun answerPact(accept: Boolean) = act { items.answerPact(accept) }

    /** Un pouvoir qui vise attend que le joueur touche la carte. */
    fun usePower(ultimate: Boolean) {
        val agent = items.state.value.items?.power?.agent ?: return
        if (agent.needsDirection(ultimate)) aim.value = Aim.Power else act { items.usePower(ultimate) }
    }

    fun aimAt(point: GeoPoint) {
        val target = aim.value ?: return
        if (action.value.busy) return
        aim.value = null
        act {
            when (target) {
                Aim.Power -> items.usePower(ultimate = false, towards = point)
                is Aim.Place -> items.use(target.item, at = point)
            }
        }
    }

    fun stopAiming() {
        aim.value = null
    }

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
        /** Téléphone en poche, la grille attend que l'écran se rallume, mais pas au-delà. */
        const val CAGE_MEMORY = 2 * 60_000L
        const val ITEM_ERROR_SHOWN_FOR = 6_000L
    }
}
