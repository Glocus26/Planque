package io.github.glocus26.planque.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.glocus26.planque.domain.VoiceCues
import javax.inject.Inject
import javax.inject.Singleton

/** Joue les sons de talkie et baisse la musique le temps que quelqu'un parle. */
@Singleton
class RadioCues @Inject constructor(@param:ApplicationContext private val context: Context) : VoiceCues {

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { }
        .build()
    private val opening by lazy { RadioNoise.opening() }
    private val closing by lazy { RadioNoise.closing() }
    private var playing: AudioTrack? = null

    override fun started() {
        context.getSystemService<AudioManager>()?.requestAudioFocus(focus)
        play(opening)
    }

    override fun ended() {
        play(closing)
        context.getSystemService<AudioManager>()?.abandonAudioFocusRequest(focus)
    }

    @Synchronized
    private fun play(sound: ShortArray) {
        playing?.release()
        playing = try {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RadioNoise.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(sound.size * Short.SIZE_BYTES)
                .build()
                .apply {
                    write(sound, 0, sound.size)
                    play()
                }
        } catch (_: UnsupportedOperationException) {
            // Le téléphone n'a plus de sortie audio libre : la voix passe sans le son de talkie.
            null
        }
    }
}
