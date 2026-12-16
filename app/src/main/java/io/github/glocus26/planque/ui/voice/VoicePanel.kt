package io.github.glocus26.planque.ui.voice

import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ViewVoiceBinding
import io.github.glocus26.planque.domain.VoiceState.Status
import io.github.glocus26.planque.ui.common.collectWhileStarted

/** Relie le bloc vocal du salon à son écran. À créer avec lui, pour la demande d'accès au micro. */
class VoicePanel(private val fragment: Fragment, private val viewModel: () -> VoiceViewModel) {

    private var binding: ViewVoiceBinding? = null
    private val microphone = Microphone(fragment) { binding?.let { render(it, viewModel().state.value) } }

    /** À appeler depuis onViewCreated. */
    fun attach(binding: ViewVoiceBinding) {
        this.binding = binding
        val model = viewModel()
        binding.join.setOnClickListener { model.setJoined(true) }
        binding.voiceLeave.setOnClickListener { model.setJoined(false) }
        binding.talk.onPress = {
            val allowed = microphone.isAllowed
            if (allowed) model.talk(true) else microphone.ask()
            allowed
        }
        binding.talk.onRelease = { model.talk(false) }
        fragment.collectWhileStarted(model.state) { render(binding, it) }
    }

    fun detach() {
        binding = null
    }

    private fun render(binding: ViewVoiceBinding, state: VoiceUiState) {
        val off = state.status == Status.OFF
        binding.buttons.isVisible = state.status != Status.LOCKED
        binding.join.isVisible = off
        binding.talk.isVisible = !off
        binding.leaveGlass.isVisible = !off
        binding.talk.isEnabled = state.status == Status.CONNECTED
        binding.talk.isActivated = state.speaking
        binding.talk.setText(if (state.speaking) R.string.voice_talking else R.string.voice_talk)
        binding.status.text = describe(state)
    }

    private fun describe(state: VoiceUiState): String = when {
        state.status == Status.OFF -> text(R.string.voice_off_lobby)
        state.status == Status.LOCKED -> text(R.string.voice_locked)
        state.status == Status.CONNECTING -> text(R.string.voice_connecting)
        state.status == Status.UNAVAILABLE -> text(R.string.voice_unavailable)
        state.speakers.size == 1 -> fragment.getString(R.string.voice_one_speaker, state.speakers.single())
        state.speakers.isNotEmpty() ->
            fragment.getString(R.string.voice_many_speakers, state.speakers.joinToString(", "))
        microphone.refused && !microphone.isAllowed -> text(R.string.voice_microphone_denied)
        else -> text(R.string.voice_on_lobby)
    }

    private fun text(id: Int): String = fragment.getString(id)
}
