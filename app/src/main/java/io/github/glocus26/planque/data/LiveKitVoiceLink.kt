package io.github.glocus26.planque.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.glocus26.planque.domain.VoiceLink
import io.github.glocus26.planque.domain.VoiceLink.Event
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import io.livekit.android.room.participant.AudioTrackPublishDefaults
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.Track
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** Vocal par LiveKit. Le serveur de jeu donne l'accès, qui ne vaut que pour un salon. */
class LiveKitVoiceLink @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val server: GameServer,
) : VoiceLink {

    override fun join(talking: StateFlow<Boolean>): Flow<Event> = channelFlow {
        val access = try {
            server.voiceAccess()
        } catch (_: IOException) {
            return@channelFlow
        } catch (_: GameServerException) {
            return@channelFlow
        } catch (_: NoGameServerException) {
            return@channelFlow
        }
        val room = createRoom()
        try {
            stay(room, access, talking)
        } finally {
            room.release()
        }
    }.flowOn(Dispatchers.Default)

    private suspend fun ProducerScope<Event>.stay(room: Room, access: VoiceAccess, talking: StateFlow<Boolean>) {
        // À l'écoute avant la connexion, pour ne manquer aucun événement.
        val events = launch(start = CoroutineStart.UNDISPATCHED) {
            room.events.events.takeWhile { it !is RoomEvent.Disconnected }.collect { event ->
                when (event) {
                    is RoomEvent.Reconnecting -> send(Event.Connection(false))
                    is RoomEvent.Reconnected -> {
                        send(Event.Connection(true))
                        send(Event.Speakers(room.speakerIds()))
                        send(Event.Microphone(room.localParticipant.isSpeaking()))
                    }
                    is RoomEvent.TrackSubscribed,
                    is RoomEvent.TrackUnsubscribed,
                    is RoomEvent.TrackMuted,
                    is RoomEvent.TrackUnmuted,
                    is RoomEvent.ParticipantDisconnected,
                    -> send(Event.Speakers(room.speakerIds()))
                    else -> Unit
                }
            }
        }
        try {
            room.connect(access.url, access.token)
        } catch (_: Exception) {
            // La bibliothèque annule aussi ses propres tâches : seule notre annulation doit remonter.
            currentCoroutineContext().ensureActive()
            // La bibliothèque ne précise pas ses erreurs de connexion. Toutes mènent à un nouvel essai.
            events.cancel()
            return
        }
        send(Event.Connection(true))
        send(Event.Speakers(room.speakerIds()))
        val microphone = launch { talking.collect { send(Event.Microphone(room.setMicrophone(it))) } }
        events.join()
        microphone.cancel()
    }

    /** Rend l'état réel du micro. */
    private suspend fun Room.setMicrophone(open: Boolean): Boolean {
        if (open && !isMicrophoneAllowed()) return false
        // Avant la première prise de parole, il n'y a rien à couper.
        if (!open && !localParticipant.isSpeaking()) return false
        try {
            localParticipant.setMicrophoneEnabled(open)
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
        }
        return localParticipant.isSpeaking()
    }

    /** Lu sur la piste : `isMicrophoneEnabled` se met à jour avec un temps de retard. */
    private fun Participant.isSpeaking(): Boolean = getTrackPublication(Track.Source.MICROPHONE)?.muted == false

    private fun Room.speakerIds(): Set<String> = remoteParticipants.values
        .filter { it.isSpeaking() }
        .mapNotNull { it.identity?.value }
        .toSet()

    private fun isMicrophoneAllowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun createRoom(): Room = LiveKit.create(
        appContext = context,
        options = RoomOptions(
            // Voix seule, en mono. Rien ne part pendant les silences.
            audioTrackPublishDefaults = AudioTrackPublishDefaults(audioBitrate = BITRATE, dtx = true, red = false),
        ),
        overrides = LiveKitOverrides(
            audioOptions = AudioOptions(
                // Pas de mode « appel » : il couperait la musique toute la partie, et son volume ne
                // descend pas à zéro, ce qui trahirait un fugitif caché.
                audioOutputType = AudioType.MediaAudioType(),
                audioHandler = NoAudioHandler(),
                // Sinon le micro resterait allumé entre deux prises de parole.
                disableAudioPrewarming = true,
            ),
        ),
    )

    private companion object {
        const val BITRATE = 20_000
    }
}
