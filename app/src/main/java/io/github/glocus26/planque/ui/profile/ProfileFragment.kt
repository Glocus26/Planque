package io.github.glocus26.planque.ui.profile

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentProfileBinding
import io.github.glocus26.planque.databinding.ViewAvatarBinding
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

/** L'avatar, et Planque+ : des décorations gratuites, sans effet sur le jeu. */
@AndroidEntryPoint
class ProfileFragment : Fragment(R.layout.fragment_profile) {

    private val viewModel: ProfileViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentProfileBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.profile_title)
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
            binding.message.isVisible = state.saveFailed
            binding.plus.setText(if (plus) R.string.plus_disable else R.string.plus_enable)
            binding.plus.setOnClickListener { viewModel.setPlus(!plus) }
        }
    }

    private companion object {
        const val LOCKED_ALPHA = 0.35f
    }
}
