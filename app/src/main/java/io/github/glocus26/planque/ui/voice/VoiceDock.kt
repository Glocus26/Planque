package io.github.glocus26.planque.ui.voice

import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.VoiceState.Status
import io.github.glocus26.planque.ui.common.collectWhileStarted

/** Le vocal, réduit à un bouton. [explain] montre brièvement une phrase au joueur. */
class VoiceDock(
    private val fragment: Fragment,
    private val viewModel: () -> VoiceViewModel,
    private val explain: (String) -> Unit,
) {
    private val microphone = Microphone(fragment)
    private var heardByEveryone: Boolean? = null

    val isJoined: Boolean get() = viewModel().state.value.status != Status.OFF

    fun setJoined(joined: Boolean) = viewModel().setJoined(joined)

    /** À appeler depuis onViewCreated. */
    fun attach(button: TalkButton) {
        val model = viewModel()
        button.onPress = { press(model) }
        button.onRelease = { model.talk(false) }
        fragment.collectWhileStarted(model.state) { state ->
            // Qui entend change au départ des chasseurs : mieux vaut le dire.
            if (state.status == Status.CONNECTED && heardByEveryone != state.everyone) {
                heardByEveryone = state.everyone
                explain(fragment.getString(audience(state)))
            }
            button.render(state)
        }
    }

    /** Vrai si le micro s'ouvre. Sinon, l'appui sert à rejoindre le vocal ou à comprendre ce qui manque. */
    private fun press(model: VoiceViewModel): Boolean {
        when (model.state.value.status) {
            Status.CONNECTED -> {
                if (microphone.isAllowed) {
                    model.talk(true)
                    return true
                }
                microphone.ask()
            }
            Status.OFF -> model.setJoined(true)
            Status.LOCKED -> explain(fragment.getString(R.string.voice_locked))
            Status.CONNECTING -> explain(fragment.getString(R.string.voice_connecting))
            Status.UNAVAILABLE -> explain(fragment.getString(R.string.voice_unavailable))
        }
        return false
    }

    private fun audience(state: VoiceUiState): Int = when {
        state.everyone -> R.string.voice_on_everyone
        state.team == null -> R.string.voice_on_lobby
        state.team == Role.FUGITIVE -> R.string.voice_on_fugitive
        else -> R.string.voice_on_hunter
    }

    private fun TalkButton.render(state: VoiceUiState) {
        val (icon, label, description) = when (state.status) {
            Status.OFF -> Triple(R.drawable.ic_mic_off, R.string.voice_muted, R.string.voice_join)
            Status.CONNECTING -> Triple(R.drawable.ic_mic, R.string.voice_waiting, R.string.voice_connecting)
            Status.LOCKED -> Triple(R.drawable.ic_lock, R.string.voice_no_talkie, R.string.voice_locked)
            Status.UNAVAILABLE -> Triple(R.drawable.ic_mic_off, R.string.voice_lost, R.string.voice_unavailable)
            Status.CONNECTED -> if (state.speaking) {
                Triple(R.drawable.ic_mic, R.string.voice_open, R.string.voice_talking)
            } else {
                Triple(R.drawable.ic_mic, R.string.voice_hold, R.string.voice_talk)
            }
        }
        isActivated = state.speaking
        alpha = if (state.status == Status.CONNECTED || state.status == Status.OFF) 1f else 0.45f
        setIconResource(icon)
        // Entendre quelqu'un compte plus que le nom du bouton.
        text = state.speakers.firstOrNull()?.takeUnless { state.speaking } ?: context.getString(label)
        contentDescription = context.getString(description)
    }
}
