package io.github.glocus26.planque.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ViewVoiceBinding
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.VoiceState.Status
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.openAppSettings

/** Relie un bloc vocal à l'écran qui le contient. À créer avec l'écran, pour la demande d'accès au micro. */
class VoicePanel(private val fragment: Fragment, private val viewModel: () -> VoiceViewModel) {

    private var binding: ViewVoiceBinding? = null
    private var microphoneRefused = false

    private val requestMicrophone =
        fragment.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val refusedForGood = !granted &&
                !fragment.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            // Au second refus, Android ne pose plus la question : seuls ses paramètres restent.
            if (refusedForGood && microphoneRefused) fragment.openAppSettings()
            microphoneRefused = !granted
            binding?.let { render(it, viewModel().state.value) }
        }

    /** À appeler depuis onViewCreated. */
    fun attach(binding: ViewVoiceBinding) {
        this.binding = binding
        val model = viewModel()
        binding.join.setOnClickListener { model.setJoined(true) }
        binding.voiceLeave.setOnClickListener { model.setJoined(false) }
        binding.talk.onPress = {
            val allowed = isMicrophoneAllowed()
            if (allowed) model.talk(true) else requestMicrophone.launch(Manifest.permission.RECORD_AUDIO)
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
        state.status == Status.OFF ->
            text(
                when {
                    state.everyone -> R.string.voice_off_everyone
                    state.team == null -> R.string.voice_off_lobby
                    else -> R.string.voice_off_team
                },
            )
        state.status == Status.LOCKED -> text(R.string.voice_locked)
        state.status == Status.CONNECTING -> text(R.string.voice_connecting)
        state.status == Status.UNAVAILABLE -> text(R.string.voice_unavailable)
        state.speakers.size == 1 -> fragment.getString(R.string.voice_one_speaker, state.speakers.single())
        state.speakers.isNotEmpty() ->
            fragment.getString(R.string.voice_many_speakers, state.speakers.joinToString(", "))
        microphoneRefused && !isMicrophoneAllowed() -> text(R.string.voice_microphone_denied)
        state.everyone -> text(R.string.voice_on_everyone)
        state.team == null -> text(R.string.voice_on_lobby)
        state.team == Role.FUGITIVE -> text(R.string.voice_on_fugitive)
        else -> text(R.string.voice_on_hunter)
    }

    private fun text(id: Int): String = fragment.getString(id)

    private fun isMicrophoneAllowed(): Boolean = ContextCompat.checkSelfPermission(
        fragment.requireContext(),
        Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
}
