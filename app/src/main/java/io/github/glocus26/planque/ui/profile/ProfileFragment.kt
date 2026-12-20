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
import io.github.glocus26.planque.ui.common.irisColors
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setIris
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.nickname.NicknameUiState
import io.github.glocus26.planque.ui.nickname.NicknameViewModel
import io.github.glocus26.planque.ui.nickname.describe

/** Le pseudo, l'avatar, et le chemin vers Planque+. */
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
        binding.plusTitle.setIris(true)
        binding.plus.setOnClickListener { openPlus() }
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

    private fun openPlus() = navigateFrom(R.id.profileFragment, R.id.action_profile_to_plus)

    private fun showPortrait(binding: FragmentProfileBinding) {
        val profile = viewModel.state.value?.profile
        val avatar = profile?.avatar?.emoji
        binding.portrait.background = HexagonDrawable(
            requireContext(),
            requireContext().getColor(R.color.surface),
            requireContext().getColor(R.color.fugitive),
            borderColors = requireContext().irisColors().takeIf { profile?.plus == true },
        )
        binding.portrait.text = avatar ?: naming.state.value.current?.value?.let(Nickname::initialsOf)
    }

    private fun showAvatars(binding: FragmentProfileBinding) {
        val names = resources.getStringArray(R.array.avatar_names)
        val choices = Avatar.entries.map { avatar ->
            avatar to ViewAvatarBinding.inflate(LayoutInflater.from(requireContext()), binding.avatars, true).root.apply {
                text = avatar.emoji
                setOnClickListener {
                    if (viewModel.state.value?.profile?.plus == true) viewModel.choose(avatar) else openPlus()
                }
            }
        }
        collectWhileStarted(viewModel.state) { state ->
            if (state == null) return@collectWhileStarted
            val plus = state.profile.plus
            for ((avatar, choice) in choices) {
                choice.isSelected = avatar == state.profile.avatar
                choice.alpha = if (plus) 1f else LOCKED_ALPHA
                val name = names[avatar.ordinal]
                choice.contentDescription = if (plus) name else getString(R.string.plus_locked_description, name)
            }
            showPortrait(binding)
            binding.message.isVisible = state.saveFailed
            binding.avatarsDetail.setText(if (plus) R.string.profile_detail else R.string.profile_locked)
            binding.plus.setText(if (plus) R.string.plus_home_member else R.string.plus_discover)
        }
    }

    private companion object {
        const val LOCKED_ALPHA = 0.5f
    }
}
