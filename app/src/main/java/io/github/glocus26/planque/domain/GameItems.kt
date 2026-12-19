package io.github.glocus26.planque.domain

import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ItemsState(
    /** null tant que le serveur ne les a pas donnés. */
    val items: TeamItems? = null,
    /** Cercles du radar, chacun autour d'un adversaire. */
    val contacts: List<Contact> = emptyList(),
    /** Mission que le joueur peut commencer là où il est. */
    val nearby: Mission? = null,
    val extraction: Extraction? = null,
    /** Alarmes du camp où se trouve un adversaire, et l'heure du dernier signal. */
    val ringing: Map<String, Long> = emptyMap(),
    /** Bande ou secteur que le joueur vient d'observer. */
    val observed: Zone? = null,
    /** Offre du QG qui attend une réponse. */
    val pact: Pact? = null,
    /** Voir [PositionAnswer.ran]. */
    val ran: Int? = null,
    val news: News? = null,
) {
    /** [seenAt] : heure du serveur. */
    data class Contact(
        val area: Zone.Circle,
        val seenAt: Long,
        val playerId: String? = null,
        val minutesAgo: Int? = null,
        /** null pour un adversaire. */
        val role: Role? = null,
    )

    /** Jauge de la zone tenue en ce moment, d'après les fugitifs sur place. */
    data class Extraction(val percent: Int, val contested: Boolean, val seenAt: Long)

    /** Dernier événement à montrer au joueur, pour un moment. */
    sealed interface News {
        data class Picked(val kind: ItemKind) : News
        data class Gone(val kind: ItemKind) : News

        /** Brouilleur ou balise en attente de la prochaine révélation. */
        data class Activated(val kind: ItemKind) : News
        data class Searching(val kind: ItemKind) : News
        data class NothingFound(val kind: ItemKind) : News
        data class Spotted(val count: Int) : News
        data object SearchingContact : News
        data object NoContact : News

        /** Réponses à la radio, en Rôle caché : pour chaque joueur, s'il est un allié. */
        data class Identified(val allies: Map<String, Boolean>) : News

        /** Joueurs éclairés par une fusée. */
        data class Lit(val count: Int) : News
        data object PactSigned : News
        data class PowerUsed(val agent: Agent, val ultimate: Boolean) : News
        data object AlarmRinging : News

        /** Un fugitif est dans le secteur de la caméra. */
        data object Watched : News
        data object DecoyFound : News
        data class StageReached(val stage: Timeline.Stage) : News

        /** L'autre camp voit le joueur en ce moment. */
        data object SeenByOpponents : News

        /** Une mission publique a été réussie, par son camp ou par l'autre. */
        data class PublicMission(val ours: Boolean) : News

        /** En degrés depuis le nord, dans le sens des aiguilles d'une montre. */
        data class Heading(val bearing: Int) : News
    }
}

/**
 * Les objets et les missions pendant une partie : ramassage automatique en passant à côté, utilisation,
 * radar et boussole, missions à portée, contacts, zones d'extraction et pouvoirs des agents.
 */
@Singleton
class GameItems @Inject constructor(
    private val repository: ItemRepository,
    private val clock: ServerClock,
    private val alerts: GameAlerts,
) {
    private val _state = MutableStateFlow(ItemsState())
    val state: StateFlow<ItemsState> = _state.asStateFlow()

    private val reloads = Channel<Unit>(Channel.CONFLATED)
    private var position: GeoPoint? = null
    private var role: Role? = null
    private var pickAfter = 0L
    private val passed = RecentPositions()

    /** La boussole ne répond qu'à celui qui l'utilise ; le radar, à tout le camp. */
    private var ownProbe: String? = null

    /** Heure du serveur avant laquelle le joueur ne peut pas recommencer une mission ratée. */
    var missionRetryAt = 0L
        private set

    /** Accompagne une partie, tant que l'appel dure. */
    suspend fun follow(role: Role, timeline: Timeline, positions: Flow<LocationTracker.Event.Moved?>) {
        position = null
        ownProbe = null
        missionRetryAt = 0
        pickAfter = 0
        passed.clear()
        this.role = role
        try {
            coroutineScope {
                launch { keepLoaded() }
                launch { forgetOldNews() }
                launch { forgetOldContacts() }
                launch { watchMissions(role, timeline, positions) }
                launch { watchEncounters(role) }
                launch { forgetOldExtraction() }
                launch { holdZones(timeline) }
                launch { followStages(role, timeline) }
                launch { reportPositions() }
                launch { watchConfinements() }
                launch { forgetOldAlarms() }
                launch { forgetObserved() }
                launch { watchPact() }
                positions.filterNotNull().collect { moved ->
                    position = moved.point
                    passed.add(clock.now(), moved.point)
                    pickNearby(role, timeline, moved)
                }
            }
        } finally {
            _state.value = ItemsState()
        }
    }

    private suspend fun keepLoaded() {
        reloads.trySend(Unit)
        for (request in reloads) {
            while (true) {
                val items = repository.load().items
                if (items != null) {
                    _state.update { it.copy(items = items) }
                    break
                }
                delay(RETRY_DELAY)
            }
        }
    }

    /** Après un refus ou sans réseau, un point GPS suivant vaudra nouvel essai. */
    private suspend fun pickNearby(role: Role, timeline: Timeline, moved: LocationTracker.Event.Moved) {
        if (moved.accuracyMeters > MAX_ERROR_METERS) return
        if (clock.now() < pickAfter) return
        if (role == Role.HUNTER && timeline.phaseAt(clock.now()) is Timeline.Phase.HeadStart) return
        val reach = REACH_METERS + minOf(moved.accuracyMeters, MAX_TOLERANCE_METERS)
        val nearest = _state.value.items?.onMap.orEmpty()
            .filter { it.point.distanceTo(moved.point) <= reach }
            .minByOrNull { it.point.distanceTo(moved.point) } ?: return
        val answer = repository.pick(nearest.id, moved.point)
        show(answer)
        if (answer.picked == null) pickAfter = clock.now() + RETRY_PICK_DELAY
        answer.picked?.let {
            tell(ItemsState.News.Picked(it))
            alerts.itemPicked()
        }
        answer.gone?.let { tell(ItemsState.News.Gone(it)) }
    }

    private suspend fun watchMissions(role: Role, timeline: Timeline, positions: Flow<LocationTracker.Event.Moved?>) {
        // Un chasseur peut attendre son départ à côté d'une mission, sans bouger ensuite.
        val release = flow {
            emit(Unit)
            delay(timeline.releaseAt - clock.now())
            emit(Unit)
        }
        val announced = mutableSetOf<String>()
        val missions = _state.map { it.items?.missions.orEmpty() }.distinctUntilChanged()
        combine(positions.filterNotNull(), missions, release) { moved, known, _ -> moved to known }
            .collect { (moved, known) ->
                val next = nearestMission(known.filter { it.isOpen(role, timeline) }, moved)
                _state.update { it.copy(nearby = next) }
                if (next != null && announced.add(next.id)) alerts.missionNearby()
            }
    }

    private suspend fun watchEncounters(role: Role) {
        var known = emptySet<String>()
        _state.map { it.items?.encounters.orEmpty() }.distinctUntilChanged().collect { encounters ->
            val current = encounters.map { it.playerId }.toSet()
            if ((current - known).isNotEmpty()) {
                if (role == Role.FUGITIVE) alerts.mustWalk() else alerts.contact()
                _state.update { if (it.news == ItemsState.News.SearchingContact) it.copy(news = null) else it }
            }
            known = current
            // Le serveur les oublie sans prévenir.
            val next = encounters.minOfOrNull { it.expiresAt } ?: return@collect
            reloadAt(next)
        }
    }

    private suspend fun reloadAt(time: Long) {
        delay(time - clock.now())
        reloads.send(Unit)
    }

    /** Le serveur ne prévient pas : chaque téléphone connaît l'heure à laquelle la carte se complète. */
    private suspend fun followStages(role: Role, timeline: Timeline) {
        val start = clock.now()
        if (timeline.releaseAt > start) reloadAt(timeline.releaseAt + SERVER_MARGIN)
        for ((stage, at) in timeline.stages(role).filter { it.at > start }) {
            reloadAt(at + SERVER_MARGIN)
            tell(ItemsState.News.StageReached(stage))
            alerts.stageReached()
        }
    }

    /** Un appel toutes les 10 s, et seulement sur place. */
    private suspend fun holdZones(timeline: Timeline) {
        delay(timeline.zonesOpenAt - clock.now())
        while (true) {
            val here = position
            val zone = _state.value.items?.zones.orEmpty().find {
                here != null && !it.ruledOut && it.point.distanceTo(here) <= ExtractionZone.RADIUS_METERS
            }
            if (here != null && zone != null) show(repository.holdZone(zone.id, here))
            delay(HOLD_INTERVAL)
        }
    }

    suspend fun signalPresence(at: GeoPoint): Boolean = repository.signalPresence(at)

    /** La radio du mode Rôle caché. null si la recherche est partie. La réponse arrive dans les rencontres. */
    suspend fun contact(): ItemError? {
        val from = position ?: return ItemError.NO_POSITION
        tell(ItemsState.News.SearchingContact)
        val probe = UUID.randomUUID().toString()
        ownProbe = probe
        val answer = repository.startContact(probe, from)
        show(answer)
        if (answer.error != null) _state.update { it.copy(news = null) }
        return if (answer.error == ItemError.UNAVAILABLE) ItemError.RADIO_BUSY else answer.error
    }

    /** null si le fugitif est capturé. */
    suspend fun capture(code: CaptureCode): ItemError? = repository.capture(code).also(::show).error

    /** Celle en cours tient un peu plus loin : le GPS bouge même quand le joueur ne bouge pas. */
    private fun nearestMission(open: List<Mission>, moved: LocationTracker.Event.Moved): Mission? {
        val current = _state.value.nearby?.let { old -> open.find { it.id == old.id } }
        val reach = REACH_METERS + minOf(moved.accuracyMeters, MAX_TOLERANCE_METERS)
        if (current != null && current.point.distanceTo(moved.point) <= reach + MISSION_MARGIN_METERS) return current
        if (moved.accuracyMeters > MAX_ERROR_METERS) return null
        return open.filter { it.point.distanceTo(moved.point) <= reach }.minByOrNull { it.point.distanceTo(moved.point) }
    }

    private fun Mission.isOpen(role: Role, timeline: Timeline): Boolean = when (val phase = timeline.phaseAt(clock.now())) {
        is Timeline.Phase.HeadStart -> role == Role.FUGITIVE
        // La mission discrète ne change que la prochaine révélation.
        is Timeline.Phase.Hunt -> kind != Mission.Kind.QUIET || phase.nextRevealAt != null
        Timeline.Phase.Over -> false
    }

    /** Le mini-jeu est réussi : le serveur vérifie que le joueur est sur place et donne la récompense. */
    suspend fun finish(mission: Mission): ItemAnswer {
        val from = position ?: return ItemAnswer(items = null, error = ItemError.NO_POSITION)
        return repository.finishMission(mission.id, from).also(::show)
    }

    suspend fun answer(mission: Mission, text: String): ItemAnswer {
        val from = position ?: return ItemAnswer(items = null, error = ItemError.NO_POSITION)
        return repository.answerMission(mission.id, text, from).also(::show)
    }

    fun missionFailed() {
        missionRetryAt = clock.now() + RETRY_MISSION_DELAY
    }

    /** Certains échecs ont une suite, que le serveur applique. */
    suspend fun reportFailure(mission: Mission) {
        if (mission.challenge == Mission.Challenge.ALIBI) show(repository.failMission(mission.id))
    }

    /** null si la réponse est enregistrée. */
    suspend fun answerPact(accept: Boolean): ItemError? {
        val answer = repository.answerPact(accept)
        show(answer)
        // L'offre tient encore : le joueur peut répondre à nouveau.
        if (answer.error == ItemError.NETWORK) return answer.error
        _state.update { it.copy(pact = null) }
        if (answer.error != null) return ItemError.PACT_EXPIRED
        if (accept) tell(ItemsState.News.PactSigned)
        return null
    }

    private suspend fun watchPact() =
        _state.map { it.items?.pactAt }.distinctUntilChanged().collectLatest { at ->
            _state.update { it.copy(pact = null) }
            if (at == null) return@collectLatest
            delay(at + SERVER_MARGIN - clock.now())
            var answer = repository.openPact()
            while (answer.error == ItemError.NETWORK) {
                delay(RETRY_DELAY)
                answer = repository.openPact()
            }
            val pact = answer.pact ?: return@collectLatest
            _state.update { it.copy(pact = pact) }
            alerts.pactOffered()
            delay(pact.until - clock.now())
            _state.update { it.copy(pact = null) }
        }

    /** null si l'objet a servi. [at] : l'endroit choisi, pour un objet qui vise. */
    suspend fun use(item: Item, at: GeoPoint? = null): ItemError? {
        val from = at ?: position
        val searching = item.kind == ItemKind.RADAR || item.kind == ItemKind.COMPASS ||
            item.kind == ItemKind.CAMERA || item.kind == ItemKind.FLARE
        if (searching && from == null) return ItemError.NO_POSITION
        val probe = UUID.randomUUID().toString()
        val before = _state.value.news
        if (searching) ownProbe = probe
        val answer = repository.use(item.id, probe, from.takeIf { searching || item.kind.isAimed })
        show(answer)
        if (answer.error != null) return answer.error
        if (at != null && searching) _state.update { it.copy(observed = Zone.Circle(at, AIMED_RADIUS)) }
        // Une réponse du radar a pu arriver avant celle du serveur.
        val answered = searching && _state.value.news.let {
            it !== before && (it is ItemsState.News.Spotted || it is ItemsState.News.Heading ||
                it is ItemsState.News.Lit || it == ItemsState.News.Watched)
        }
        if (!answered) tell(if (searching) ItemsState.News.Searching(item.kind) else ItemsState.News.Activated(item.kind))
        return null
    }

    /** [towards] : endroit montré par le joueur, pour un pouvoir qui vise une direction. null si le pouvoir agit. */
    suspend fun usePower(ultimate: Boolean, towards: GeoPoint? = null): ItemError? {
        val agent = _state.value.items?.power?.agent ?: return ItemError.POWER_UNAVAILABLE
        val from = position ?: return ItemError.NO_POSITION
        val bearing = if (agent.needsDirection(ultimate)) {
            towards?.let { from.bearingTo(it) } ?: return ItemError.POWER_UNAVAILABLE
        } else {
            null
        }
        val probe = UUID.randomUUID().toString()
        val before = _state.value.news
        if (agent.givesHeading(role, ultimate)) ownProbe = probe
        val answer = repository.usePower(ultimate, probe, from, bearing)
        show(answer)
        if (answer.error != null) {
            return if (answer.error == ItemError.UNAVAILABLE) ItemError.POWER_UNAVAILABLE else answer.error
        }
        if (bearing != null) _state.update { it.copy(observed = bandFrom(from, bearing)) }
        // Un adversaire a pu être repéré avant que la réponse n'arrive.
        if (_state.value.news === before) tell(ItemsState.News.PowerUsed(agent, ultimate))
        return null
    }

    /** Tant qu'un pouvoir concerne le joueur. Le serveur n'en transmet qu'un cercle, et seulement s'il est repéré. */
    private suspend fun reportPositions() {
        var reportedAt = 0L
        var seenAt = 0L
        _state.map { it.items?.tracking }.distinctUntilChanged().collectLatest { tracking ->
            while (tracking != null) {
                delay(reportedAt + tracking.everyMillis - clock.now())
                if (clock.now() >= tracking.until) break
                reportedAt = clock.now()
                val here = position ?: continue
                val trail = if (tracking.trail) passed.at(clock.now()) else emptyList()
                val answer = repository.reportPosition(here, trail) ?: continue
                if (answer.spotted) {
                    if (clock.now() - seenAt > SEEN_MEMORY) alerts.spotted()
                    seenAt = clock.now()
                    tell(ItemsState.News.SeenByOpponents)
                }
                _state.update { it.copy(ran = answer.ran, items = it.items?.copy(tracking = answer.tracking)) }
            }
            _state.update { it.copy(ran = null, items = it.items?.copy(tracking = null)) }
        }
    }

    private suspend fun watchConfinements() {
        val known = mutableSetOf<String>()
        _state.map { it.items?.sensors.orEmpty() }.distinctUntilChanged().collect { sensors ->
            for (sensor in sensors) {
                val closing = sensor.closesAt != null && !sensor.ours
                if (closing && known.add(sensor.id) && position?.let { it in sensor.area } != false) alerts.alarm()
            }
        }
    }

    suspend fun on(event: TeamEvent) {
        when (event) {
            // À la connexion aussi : un ramassage a pu passer pendant une coupure.
            TeamEvent.Joined, TeamEvent.ItemsChanged, TeamEvent.Touch -> reloads.send(Unit)
            is TeamEvent.Extraction -> _state.update {
                it.copy(extraction = ItemsState.Extraction(event.percent, event.contested, clock.now()))
            }
            is TeamEvent.Probe -> position?.let { repository.answerProbe(event.id, it) }
            is TeamEvent.RadarContact -> {
                val contact = ItemsState.Contact(event.area, clock.now(), event.playerId, event.minutesAgo)
                _state.update { state ->
                    val others = state.contacts.filterNot {
                        // Un joueur suivi n'a qu'un cercle, qui avance avec lui.
                        it.playerId != null && it.playerId == event.playerId && it.minutesAgo == event.minutesAgo
                    }
                    state.copy(contacts = others + contact)
                }
                tell(ItemsState.News.Spotted(_state.value.contacts.distinctBy { it.playerId ?: it }.size))
            }
            is TeamEvent.Alarm -> {
                val known = event.sensorId in _state.value.ringing
                _state.update { it.copy(ringing = it.ringing + (event.sensorId to clock.now())) }
                if (!known) {
                    tell(ItemsState.News.AlarmRinging)
                    alerts.alarm()
                }
            }
            is TeamEvent.Identified -> if (event.probeId == ownProbe) {
                _state.update { state ->
                    val known = (state.news as? ItemsState.News.Identified)?.allies.orEmpty()
                    state.copy(news = ItemsState.News.Identified(known + (event.playerId to event.ally)))
                }
            }
            is TeamEvent.Lit -> {
                val contact = ItemsState.Contact(event.area, clock.now(), event.playerId, role = event.role)
                _state.update { state ->
                    state.copy(contacts = state.contacts.filterNot { it.playerId == event.playerId } + contact)
                }
                tell(ItemsState.News.Lit(_state.value.contacts.count { it.role != null }))
            }
            is TeamEvent.Watched -> if (event.probeId == ownProbe) tell(ItemsState.News.Watched)
            is TeamEvent.DecoyFound -> {
                _state.update { state -> state.copy(contacts = state.contacts.filterNot { it.playerId == event.playerId }) }
                tell(ItemsState.News.DecoyFound)
            }
            is TeamEvent.CompassHeading ->
                if (event.probeId == ownProbe) tell(ItemsState.News.Heading(event.bearing))
            is TeamEvent.MissionWon -> {
                reloads.send(Unit)
                tell(ItemsState.News.PublicMission(ours = event.by == role))
            }
            is TeamPosition -> Unit
        }
    }

    private fun show(answer: ItemAnswer) {
        if (answer.items != null) _state.update { it.copy(items = answer.items) }
    }

    private fun tell(news: ItemsState.News) = _state.update { it.copy(news = news) }

    private suspend fun forgetOldNews() =
        _state.map { it.news }.distinctUntilChanged().collectLatest { news ->
            if (news is ItemsState.News.Searching) {
                delay(ANSWER_TIME)
                tell(ItemsState.News.NothingFound(news.kind))
            } else if (news == ItemsState.News.SearchingContact) {
                delay(ANSWER_TIME)
                tell(ItemsState.News.NoContact)
            } else if (news != null) {
                delay(SHOWN_FOR)
                _state.update { it.copy(news = null) }
            }
        }

    /** Sans nouvelle, plus personne ne tient la zone. */
    private suspend fun forgetOldExtraction() = 
        _state.map { it.extraction }.distinctUntilChanged().collectLatest { extraction ->
            if (extraction == null) return@collectLatest
            delay(HOLD_MEMORY)
            _state.update { it.copy(extraction = null) }
        }

    /** Sans nouveau signal, l'intrus est sorti du cercle. */
    private suspend fun forgetOldAlarms() =
        _state.map { it.ringing }.distinctUntilChanged().collectLatest { ringing ->
            val oldest = ringing.values.minOrNull() ?: return@collectLatest
            delay(oldest + ALARM_MEMORY - clock.now())
            _state.update { state ->
                state.copy(ringing = state.ringing.filterValues { clock.now() - it < ALARM_MEMORY })
            }
        }

    private suspend fun forgetObserved() =
        _state.map { it.observed }.distinctUntilChanged().collectLatest { observed ->
            if (observed == null) return@collectLatest
            delay(OBSERVED_SHOWN_FOR)
            _state.update { it.copy(observed = null) }
        }

    private suspend fun forgetOldContacts() =
        _state.map { it.contacts }.distinctUntilChanged().collectLatest { contacts ->
            val oldest = contacts.minOfOrNull { it.seenAt } ?: return@collectLatest
            delay(oldest + SHOWN_FOR - clock.now())
            _state.update { state ->
                state.copy(contacts = state.contacts.filter { clock.now() - it.seenAt < SHOWN_FOR })
            }
        }

    private companion object {
        const val REACH_METERS = 15f
        const val MAX_TOLERANCE_METERS = 10f

        /** Au-delà, le GPS ne dit pas si le joueur est vraiment à côté. */
        const val MAX_ERROR_METERS = 30f
        const val MISSION_MARGIN_METERS = 10f
        const val HOLD_INTERVAL = 10_000L
        const val HOLD_MEMORY = 25_000L
        const val RETRY_PICK_DELAY = 5_000L
        const val RETRY_DELAY = 10_000L

        /** Les deux horloges ne sont pas accordées à la milliseconde. */
        const val SERVER_MARGIN = 1_000L
        const val SEEN_MEMORY = 15_000L

        /** Un téléphone dans le cercle se signale toutes les 15 s. */
        const val ALARM_MEMORY = 22_000L
        const val OBSERVED_SHOWN_FOR = 12_000L
        const val AIMED_RADIUS = 150
        const val RETRY_MISSION_DELAY = 15_000L
        const val ANSWER_TIME = 8_000L
        const val SHOWN_FOR = 30_000L
    }
}
