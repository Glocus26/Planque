package io.github.glocus26.planque.domain

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class VoiceState(
    val status: Status = Status.OFF,
    /** Le micro est ouvert : les autres entendent le joueur. */
    val speaking: Boolean = false,
    /** Les autres joueurs en train de parler. */
    val speakerIds: Set<String> = emptySet(),
) {
    enum class Status {
        /** Le joueur n'a pas rejoint le vocal, ou l'a coupé. */
        OFF,
        CONNECTING,
        CONNECTED,

        /** Le camp doit d'abord trouver un talkie. */
        LOCKED,

        /** Échec : un nouvel essai est prévu. */
        UNAVAILABLE,
    }
}

/** Liaison avec le service vocal. */
fun interface VoiceLink {

    /**
     * Rejoint le salon vocal auquel le serveur donne droit, et y reste tant que le flux est collecté.
     * Le micro suit [talking]. Le flux se termine si la liaison échoue ou se perd pour de bon.
     */
    fun join(talking: StateFlow<Boolean>): Flow<Event>

    sealed interface Event {
        data class Connection(val connected: Boolean) : Event
        data class Microphone(val open: Boolean) : Event
        data class Speakers(val playerIds: Set<String>) : Event
    }
}

/** Sons de talkie, au début et à la fin de chaque prise de parole. */
interface VoiceCues {
    fun started()
    fun ended()
}

/**
 * Le vocal de la partie. Dans le salon, le joueur choisit de le rejoindre : les amis y sont souvent
 * dans la même pièce. Une fois la partie lancée, il entend tout le monde jusqu'au départ des chasseurs,
 * puis son camp dès que celui-ci a son talkie. Il peut couper.
 */
@Singleton
class VoiceChat @Inject constructor(
    private val games: GameRepository,
    private val link: VoiceLink,
    private val cues: VoiceCues,
) {
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _everyone = MutableStateFlow(false)

    /** Partie lancée, mais les deux camps s'entendent encore. */
    val everyone: StateFlow<Boolean> = _everyone.asStateFlow()

    /** La partie dont le joueur a rejoint le vocal du salon. */
    private val lobbyJoined = MutableStateFlow<String?>(null)
    private val teamJoined = MutableStateFlow(true)
    private val talking = MutableStateFlow(false)

    /** Le salon et la partie se relaient : une seule liaison à la fois. */
    private val access = Mutex()

    fun setJoined(joined: Boolean) {
        val lobby = (games.state.value as? GameState.Joined)?.lobby ?: return
        if (lobby.startedAt == null) {
            lobbyJoined.value = lobby.id.takeIf { joined }
        } else {
            teamJoined.value = joined
        }
    }

    /** Vrai tant que le joueur appuie sur le bouton. */
    fun talk(pressed: Boolean) {
        talking.value = pressed
    }

    /** Vocal d'avant partie. À lancer tant que l'app est visible. */
    suspend fun followLobby(): Unit = games.state
        .map { state -> (state as? GameState.Joined)?.lobby?.takeIf { it.startedAt == null }?.id }
        .distinctUntilChanged()
        .collectLatest { id ->
            if (id != null) access.withLock { stayWhile(lobbyJoined.map { it == id }) }
        }

    /** Qui un joueur peut entendre une fois la partie lancée. */
    enum class Audience {
        EVERYONE,

        /** Le temps de changer de salon. */
        NOBODY,
        TEAM,
    }

    private data class Access(val audience: Audience, val joined: Boolean, val unlocked: Boolean?, val round: Int)

    /**
     * Vocal d'une partie lancée. [unlocked] : le camp a son talkie ; null si on l'ignore.
     * Le camp change de salon à chaque [round] : un capturé ne l'entend plus.
     */
    suspend fun followGame(audience: Flow<Audience>, unlocked: Flow<Boolean?>, round: Flow<Int>) {
        teamJoined.value = true
        access.withLock {
            try {
                combine(audience, teamJoined, unlocked, round) { audience, joined, unlocked, round ->
                    // Ce qui change dans un camp ne doit pas couper le salon commun.
                    if (audience == Audience.TEAM) Access(audience, joined, unlocked, round) else Access(audience, joined, null, 0)
                }.distinctUntilChanged().collectLatest { (audience, joined, unlocked) ->
                    _everyone.value = audience == Audience.EVERYONE
                    when {
                        !joined -> Unit
                        audience == Audience.EVERYONE -> stay()
                        unlocked == null -> _state.value = VoiceState(VoiceState.Status.CONNECTING)
                        unlocked -> stay()
                        else -> _state.value = VoiceState(VoiceState.Status.LOCKED)
                    }
                }
            } finally {
                _everyone.value = false
                _state.value = VoiceState()
            }
        }
    }

    private suspend fun stayWhile(joined: Flow<Boolean>) =
        joined.distinctUntilChanged().collectLatest { if (it) stay() }

    private suspend fun stay() {
        // Un appui resté en attente ne doit pas ouvrir le micro à la connexion.
        talking.value = false
        var failures = 0
        try {
            while (true) {
                _state.value = VoiceState(VoiceState.Status.CONNECTING)
                link.join(talking).collect { event ->
                    if (event == VoiceLink.Event.Connection(true)) failures = 0
                    show(event)
                }
                showAs(VoiceState(VoiceState.Status.UNAVAILABLE))
                delay(RETRY_DELAYS[minOf(failures++, RETRY_DELAYS.lastIndex)])
            }
        } finally {
            showAs(VoiceState())
        }
    }

    private fun show(event: VoiceLink.Event) = showAs(
        when (event) {
            is VoiceLink.Event.Connection ->
                if (event.connected) {
                    _state.value.copy(status = VoiceState.Status.CONNECTED)
                } else {
                    VoiceState(VoiceState.Status.CONNECTING)
                }
            is VoiceLink.Event.Microphone -> _state.value.copy(speaking = event.open)
            is VoiceLink.Event.Speakers -> _state.value.copy(speakerIds = event.playerIds)
        },
    )

    private fun showAs(next: VoiceState) {
        val before = _state.value.busy
        _state.value = next
        if (next.busy && !before) cues.started()
        if (!next.busy && before) cues.ended()
    }

    private val VoiceState.busy: Boolean get() = speaking || speakerIds.isNotEmpty()

    private companion object {
        val RETRY_DELAYS = listOf(3_000L, 10_000L, 30_000L, 60_000L)
    }
}
