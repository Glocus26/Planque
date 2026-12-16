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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ItemsState(
    /** null tant que le serveur ne les a pas donnés. */
    val items: TeamItems? = null,
    /** Cercles du radar, chacun autour d'un adversaire. */
    val contacts: List<Contact> = emptyList(),
    val news: News? = null,
) {
    /** [seenAt] : heure du serveur. */
    data class Contact(val area: Zone.Circle, val seenAt: Long)

    /** Dernier événement à montrer au joueur, pour un moment. */
    sealed interface News {
        data class Picked(val kind: ItemKind) : News
        data class Gone(val kind: ItemKind) : News

        /** Brouilleur ou balise en attente de la prochaine révélation. */
        data class Activated(val kind: ItemKind) : News
        data class Searching(val kind: ItemKind) : News
        data class NothingFound(val kind: ItemKind) : News
        data class Spotted(val count: Int) : News

        /** En degrés depuis le nord, dans le sens des aiguilles d'une montre. */
        data class Heading(val bearing: Int) : News
    }
}

/** Les objets pendant une partie : ramassage automatique en passant à côté, utilisation, radar et boussole. */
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

    /** La boussole ne répond qu'à celui qui l'utilise ; le radar, à tout le camp. */
    private var ownProbe: String? = null

    /** Accompagne une partie, tant que l'appel dure. */
    suspend fun follow(role: Role, timeline: Timeline, positions: Flow<LocationTracker.Event.Moved?>) {
        position = null
        ownProbe = null
        try {
            coroutineScope {
                launch { keepLoaded() }
                launch { forgetOldNews() }
                launch { forgetOldContacts() }
                positions.filterNotNull().collect { moved ->
                    position = moved.point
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

    /** Sans réseau, le prochain point GPS vaudra nouvel essai. */
    private suspend fun pickNearby(role: Role, timeline: Timeline, moved: LocationTracker.Event.Moved) {
        if (moved.accuracyMeters > MAX_ERROR_METERS) return
        if (role == Role.HUNTER && timeline.phaseAt(clock.now()) is Timeline.Phase.HeadStart) return
        val reach = REACH_METERS + minOf(moved.accuracyMeters, MAX_TOLERANCE_METERS)
        val nearest = _state.value.items?.onMap.orEmpty()
            .filter { it.point.distanceTo(moved.point) <= reach }
            .minByOrNull { it.point.distanceTo(moved.point) } ?: return
        val answer = repository.pick(nearest.id, moved.point)
        show(answer)
        answer.picked?.let {
            tell(ItemsState.News.Picked(it))
            alerts.itemPicked()
        }
        answer.gone?.let { tell(ItemsState.News.Gone(it)) }
    }

    /** null si l'objet a servi. */
    suspend fun use(item: Item): ItemError? {
        val from = position
        val searching = item.kind == ItemKind.RADAR || item.kind == ItemKind.COMPASS
        if (searching && from == null) return ItemError.NO_POSITION
        val probe = UUID.randomUUID().toString()
        val before = _state.value.news
        if (searching) ownProbe = probe
        val answer = repository.use(item.id, probe, from.takeIf { searching })
        show(answer)
        if (answer.error != null) return answer.error
        // Une réponse du radar a pu arriver avant celle du serveur.
        val answered = searching && _state.value.news.let {
            it !== before && (it is ItemsState.News.Spotted || it is ItemsState.News.Heading)
        }
        if (!answered) tell(if (searching) ItemsState.News.Searching(item.kind) else ItemsState.News.Activated(item.kind))
        return null
    }

    suspend fun on(event: TeamEvent) {
        when (event) {
            // À la connexion aussi : un ramassage a pu passer pendant une coupure.
            TeamEvent.Joined, TeamEvent.ItemsChanged -> reloads.send(Unit)
            is TeamEvent.Probe -> position?.let { repository.answerProbe(event.id, it) }
            is TeamEvent.RadarContact -> {
                _state.update { it.copy(contacts = it.contacts + ItemsState.Contact(event.area, clock.now())) }
                tell(ItemsState.News.Spotted(_state.value.contacts.size))
            }
            is TeamEvent.CompassHeading ->
                if (event.probeId == ownProbe) tell(ItemsState.News.Heading(event.bearing))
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
            } else if (news != null) {
                delay(SHOWN_FOR)
                _state.update { it.copy(news = null) }
            }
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
        const val RETRY_DELAY = 10_000L
        const val ANSWER_TIME = 8_000L
        const val SHOWN_FOR = 30_000L
    }
}
