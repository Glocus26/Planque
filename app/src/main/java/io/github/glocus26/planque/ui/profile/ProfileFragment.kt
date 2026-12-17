package io.github.glocus26.planque.ui.profile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.getSystemService
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentProfileBinding
import io.github.glocus26.planque.databinding.ViewAvatarBinding
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.ui.common.HexagonDrawable
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.nickname.NicknameUiState
import io.github.glocus26.planque.ui.nickname.NicknameViewModel
import io.github.glocus26.planque.ui.nickname.describe

/** Le pseudo, l'avatar, et Planque+ : des décorations gratuites, sans effet sur le jeu. */
@AndroidEntryPoint
class ProfileFragment : Fragment(R.layout.fragment_profile) {

    private val viewModel: ProfileViewModel by viewModels()
    private val naming: NicknameViewModel by viewModels()
    private var prefilled = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentProfileBinding.bind(view)
        prefilled = savedInstanceState != null
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.profile_title)
        binding.portrait.background = HexagonDrawable(
            requireContext(),
            requireContext().getColor(R.color.surface),
            requireContext().getColor(R.color.fugitive),
        )
        binding.save.setOnClickListener { rename(binding) }
        binding.input.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) rename(binding) }
        }
        collectWhileStarted(naming.state) { showNickname(binding, it) }
        showAvatars(binding)
    }

    /** Écoute la saisie après la restauration du champ, qui ne doit pas effacer l'erreur affichée. */
    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        val binding = FragmentProfileBinding.bind(requireView())
        binding.input.doAfterTextChanged {
            naming.onEdited()
            showNickname(binding, naming.state.value)
        }
    }

    private fun rename(binding: FragmentProfileBinding) {
        val typed = binding.input.text?.toString().orEmpty()
        if (typed.trim() != naming.state.value.current?.value) naming.save(typed)
        requireContext().getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(binding.input.windowToken, 0)
        binding.input.clearFocus()
    }

    private fun showNickname(binding: FragmentProfileBinding, state: NicknameUiState) {
        val current = state.current?.value
        binding.content.isInvisible = current == null
        if (current == null) return
        if (!prefilled) {
            prefilled = true
            binding.input.setText(current)
        }
        binding.input.isActivated = state.problem != null
        binding.nicknameMessage.isVisible = state.problem != null
        binding.nicknameMessage.text = state.problem?.let(requireContext()::describe)
        binding.save.isVisible = binding.input.text?.trim()?.toString() != current
        binding.save.isEnabled = !state.saving
        showPortrait(binding)
    }

    private fun showPortrait(binding: FragmentProfileBinding) {
        val avatar = viewModel.state.value?.profile?.avatar?.emoji
        binding.portrait.text = avatar ?: naming.state.value.current?.value?.let(Nickname::initialsOf)
    }

    private fun showAvatars(binding: FragmentProfileBinding) {
        val names = resources.getStringArray(R.array.avatar_names)
        val choices = Avatar.entries.map { avatar ->
            val grid = if (avatar.plus) binding.plusAvatars else binding.avatars
            avatar to ViewAvatarBinding.inflate(LayoutInflater.from(requireContext()), grid, true).root.apply {
                text = avatar.emoji
                contentDescription = names[avatar.ordinal]
                setOnClickListener { viewModel.choose(avatar) }
            }
        }
        collectWhileStarted(viewModel.state) { state ->
            if (state == null) return@collectWhileStarted
            val plus = state.profile.plus
            for ((avatar, choice) in choices) {
                choice.isSelected = avatar == state.profile.avatar
                choice.isEnabled = !avatar.plus || plus
                choice.alpha = if (choice.isEnabled) 1f else LOCKED_ALPHA
            }
            showPortrait(binding)
            binding.message.isVisible = state.saveFailed
            binding.plus.setText(if (plus) R.string.plus_disable else R.string.plus_enable)
            binding.plus.setOnClickListener { viewModel.setPlus(!plus) }
        }
    }

    private companion object {
        const val LOCKED_ALPHA = 0.35f
    }
}
