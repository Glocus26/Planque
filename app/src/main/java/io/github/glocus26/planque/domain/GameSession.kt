package io.github.glocus26.planque.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class SessionState(
    val running: Boolean = false,
    val own: LocationTracker.Event.Moved? = null,
    /** Satellites captés tant que [own] manque. */
    val satellites: Int = 0,
    val teammates: Map<String, Teammate> = emptyMap(),
    val outsideZone: Boolean = false,
    /** Le service veille, mais plus rien n'est suivi ni envoyé. */
    val paused: Boolean = false,
) {
    /** [seenAt] : heure du serveur. */
    data class Teammate(val point: GeoPoint, val seenAt: Long)
}

/**
 * Ce que fait le téléphone pendant une partie, écran éteint compris : suivre sa position, la partager
 * avec son camp, l'entendre, ramasser les objets et répondre aux révélations.
 */
@Singleton
class GameSession @Inject constructor(
    private val games: GameRepository,
    private val locations: LocationTracker,
    private val team: TeamChannel,
    private val clock: ServerClock,
    private val alerts: GameAlerts,
    private val voice: VoiceChat,
    private val items: GameItems,
    private val tracks: TrackRecorder,
) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** La carte est à l'écran : la flèche suit le joueur en direct. En poche, des points espacés suffisent. */
    private val watched = MutableStateFlow(false)

    fun watch(visible: Boolean) {
        watched.value = visible
    }

    private data class Running(
        val gameId: String,
        val ownId: String,
        val role: Role,
        val timeline: Timeline,
        val zone: Zone?,
    ) {
        val trackKey get() = timeline.trackKey(gameId)
        val hidden get() = timeline.settings.mode == GameMode.HIDDEN
    }

    /**
     * Accompagne la partie lancée. Rend la main quand elle finit, est arrêtée, ou que le joueur la quitte
     * ou est capturé. En Infecté, un fugitif capturé continue comme chasseur.
     */
    suspend fun run() {
        // Les chasseurs n'étaient pas encore lâchés : s'ils le sont au tour suivant, l'hôte a écourté l'avance.
        var waiting = false
        while (true) {
            val game = runningGame(games.state.value) ?: return
            if (game.timeline.pausedAt != null) {
                waitForResume(game)
                continue
            }
            val remaining = game.timeline.endAt - clock.now()
            if (remaining <= 0) return
            follow(game, remaining, waiting)
            waiting = game.timeline.phaseAt(clock.now()) is Timeline.Phase.HeadStart
        }
    }

    /** Écran éteint, Android ne laisserait pas relancer le service à la reprise : il reste en place. */
    private suspend fun waitForResume(game: Running) {
        _state.value = SessionState(running = true, paused = true)
        alerts.paused()
        try {
            coroutineScope {
                val sync = launch { games.keepInSync() }
                val next = games.state.first { runningGame(it) != game }
                sync.cancel()
                if (runningGame(next) != null) alerts.resumed()
            }
        } finally {
            _state.value = SessionState()
        }
    }

    private suspend fun follow(game: Running, remaining: Long, waiting: Boolean) {
        _state.value = SessionState(running = true)
        try {
            coroutineScope {
                val work = launch {
                    launch { games.keepInSync() }
                    launch { trackOwnPosition(game) }
                    launch { shareWithTeam(game) }
                    launch { signalPresence(game) }
                    launch { followTimeline(game, waiting) }
                    launch { tracks.record(game.trackKey, game.ownId, game.role, _state) }
                    launch { items.follow(game.role, game.timeline, _state.map { it.own }.distinctUntilChanged()) }
                    launch {
                        val round = games.state.mapNotNull { (it as? GameState.Joined)?.lobby?.teamRound }
                        voice.followGame(audience(game.timeline), items.state.map { it.items?.voiceUnlocked }, round)
                    }
                }
                val stopped = withTimeoutOrNull(remaining) { games.state.first { runningGame(it) != game } }
                work.cancel()
                val now = stopped as? GameState.Joined
                when {
                    stopped == null || now?.lobby?.endedAt != null -> alerts.gameOver()
                    now?.self?.capturedAt != null -> alerts.captured()
                }
            }
        } finally {
            _state.value = SessionState()
        }
    }

    private fun runningGame(state: GameState): Running? {
        val joined = state as? GameState.Joined ?: return null
        val timeline = joined.lobby.timeline ?: return null
        val self = joined.self?.takeUnless { it.isOut } ?: return null
        if (timeline.endedAt != null) return null
        val role = self.role ?: return null
        return Running(joined.lobby.id, joined.ownId, role, timeline, joined.lobby.zone)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun trackOwnPosition(game: Running) {
        // Certains pouvoirs regardent si le joueur court ou s'arrête : il faut des points rapprochés.
        val intervals = combine(items.state, watched) { state, watched ->
            val closely = state.items?.tracking?.let { it.everyMillis <= CLOSE_REPORTS }
            when {
                watched -> LIVE_INTERVAL
                closely == true -> CLOSE_INTERVAL
                else -> game.role.interval
            }
        }.distinctUntilChanged()
        intervals.flatMapLatest(locations::track).collect { event ->
            when (event) {
                is LocationTracker.Event.Moved -> {
                    val wasOutside = _state.value.outsideZone
                    // Une position imprécise ne suffit ni à accuser une sortie, ni à confirmer un retour.
                    val outside = if (game.zone == null || event.accuracyMeters > MAX_ZONE_ERROR_METERS) {
                        wasOutside
                    } else {
                        event.point !in game.zone
                    }
                    _state.update { it.copy(own = event, outsideZone = outside) }
                    if (outside && !wasOutside) alerts.leftZone()
                }
                // Le suivi reprend aussi à zéro quand son rythme change : la position connue reste bonne.
                is LocationTracker.Event.Searching -> _state.update { it.copy(satellites = event.satellites) }
                // L'écran de partie est bloqué, mais le téléphone est peut-être en poche.
                LocationTracker.Event.Disabled, LocationTracker.Event.Denied -> alerts.locationLost()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun shareWithTeam(game: Running) = coroutineScope {
        launch {
            while (true) {
                delay(HEARTBEAT)
                _state.update { state ->
                    state.copy(teammates = state.teammates.filterValues { clock.now() - it.seenAt < LOST_AFTER })
                }
            }
        }
        // En Rôle caché, une position dirait qui est dans quel camp.
        val positions = if (game.hidden) {
            emptyFlow()
        } else {
            flow {
                sendWhenUseful(game.role) {
                    emit(it.point)
                    true
                }
            }
        }
        val rounds = games.state.mapNotNull { (it as? GameState.Joined)?.lobby?.teamRound }.distinctUntilChanged()
        rounds.flatMapLatest { round ->
            team.exchange(game.gameId, round, game.ownId, game.role, positions)
        }.collect { event ->
            if (event !is TeamPosition) {
                // Sans retenir les positions pendant les échanges avec le serveur.
                launch { items.on(event) }
            } else if (event.playerId != game.ownId) {
                val teammate = SessionState.Teammate(event.point, clock.now())
                _state.update { it.copy(teammates = it.teammates + (event.playerId to teammate)) }
            }
        }
    }

    /** Le serveur ouvre un contact quand un chasseur et un fugitif sont proches. En Rôle caché, il trahirait les rôles. */
    private suspend fun signalPresence(game: Running) {
        if (game.hidden) return
        delayUntil(game.timeline.releaseAt + SERVER_MARGIN)
        sendWhenUseful(game.role) { it.accuracyMeters <= MAX_CONTACT_ERROR_METERS && items.signalPresence(it.point) }
    }

    /** Un joueur caché n'envoie qu'un signe de vie par minute. [send] renvoie faux pour réessayer au tour suivant. */
    private suspend fun sendWhenUseful(role: Role, send: suspend (LocationTracker.Event.Moved) -> Boolean) {
        var sent: GeoPoint? = null
        var sentAt = 0L
        while (true) {
            val current = _state.value.own
            val last = sent
            if (current != null &&
                (last == null || last.distanceTo(current.point) >= MIN_MOVE_METERS || clock.now() - sentAt >= HEARTBEAT) &&
                send(current)
            ) {
                sent = current.point
                sentAt = clock.now()
            }
            delay(role.interval)
        }
    }

    private fun audience(timeline: Timeline): Flow<VoiceChat.Audience> = flow {
        val start = timeline.phaseAt(clock.now())
        if (start is Timeline.Phase.HeadStart) {
            emit(VoiceChat.Audience.EVERYONE)
            delayUntil(start.releaseAt)
            emit(VoiceChat.Audience.NOBODY)
            // Un téléphone un peu en avance serait renvoyé dans le salon commun, et y resterait.
            delay(VOICE_CHANGE)
        }
        emit(VoiceChat.Audience.TEAM)
    }

    private suspend fun followTimeline(game: Running, waiting: Boolean) = coroutineScope {
        val timeline = game.timeline
        val start = timeline.phaseAt(clock.now())
        if (start is Timeline.Phase.HeadStart) {
            delayUntil(start.releaseAt)
            alerts.huntersReleased()
        } else if (waiting) {
            alerts.huntersReleased()
        }
        val current = (timeline.phaseAt(clock.now()) as? Timeline.Phase.Hunt)?.reveal ?: 0
        // L'app a pu être relancée après une révélation qui attend encore une réponse.
        if (current > 0) launch { answerReveal(game, current) }
        for (index in current + 1..timeline.revealCount) {
            delayUntil(timeline.revealAt(index))
            alerts.revealed()
            launch { answerReveal(game, index) }
        }
    }

    /** Insiste tant que la révélation suivante n'est pas arrivée : couper le réseau ne suffit pas à y échapper. */
    private suspend fun answerReveal(game: Running, index: Int) {
        if (game.role != Role.FUGITIVE && !game.hidden) return
        val known = (games.state.value as? GameState.Joined)?.lobby?.signatures?.find { it.playerId == game.ownId }
        if (known != null && known.index >= index) return
        val closesAt = minOf(game.timeline.revealAt(index + 1), game.timeline.endAt)
        withTimeoutOrNull(closesAt - clock.now()) {
            do {
                val position = state.mapNotNull { it.own?.point }.first()
                val error = games.sendSignature(index, position)
                if (error != null) delay(RETRY_DELAY)
            } while (error != null)
        }
    }

    private suspend fun delayUntil(time: Long) {
        // L'horloge peut se recaler pendant l'attente.
        while (true) {
            val remaining = time - clock.now()
            if (remaining <= 0) return
            delay(remaining)
        }
    }

    private val Role.interval: Long
        get() = when (this) {
            Role.HUNTER -> 5_000
            Role.FUGITIVE -> 10_000
        }

    private companion object {
        const val LIVE_INTERVAL = 1_000L
        const val CLOSE_REPORTS = 5_000L
        const val CLOSE_INTERVAL = 2_500L
        const val MIN_MOVE_METERS = 10.0
        const val MAX_ZONE_ERROR_METERS = 40f

        /** Au-delà, un fugitif pourrait être arrêté par un chasseur d'une autre rue. */
        const val MAX_CONTACT_ERROR_METERS = 30f

        /** Les deux horloges ne sont pas accordées à la milliseconde. */
        const val SERVER_MARGIN = 1_000L
        const val HEARTBEAT = 60_000L
        const val LOST_AFTER = 3 * HEARTBEAT
        const val RETRY_DELAY = 10_000L
        const val VOICE_CHANGE = 2_000L
    }
}
