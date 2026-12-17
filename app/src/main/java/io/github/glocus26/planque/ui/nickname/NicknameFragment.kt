package io.github.glocus26.planque.ui.nickname

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.addCallback
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentNicknameBinding
import io.github.glocus26.planque.ui.access.AccessPanel
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

/** Choix du pseudo et autorisations, au premier lancement. La suite se passe dans le profil. */
@AndroidEntryPoint
class NicknameFragment : Fragment(R.layout.fragment_nickname) {

    private val viewModel: NicknameViewModel by viewModels()
    private val accessPanel = AccessPanel(this)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentNicknameBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.nickname_title_first)
        binding.header.backGlass.isVisible = false
        binding.save.setOnClickListener { submit(binding) }
        binding.input.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) submit(binding) }
        }
        // Sans pseudo, l'accueil ramènerait ici : retour quitte donc l'app.
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { requireActivity().finish() }
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    /** Écoute la saisie après la restauration du champ, qui ne doit pas effacer l'erreur affichée. */
    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        FragmentNicknameBinding.bind(requireView()).input.doAfterTextChanged { viewModel.onEdited() }
    }

    private fun submit(binding: FragmentNicknameBinding) {
        viewModel.save(binding.input.text?.toString().orEmpty())
    }

    private fun render(binding: FragmentNicknameBinding, state: NicknameUiState) {
        if (state.saved) {
            findNavController().popBackStack(R.id.nicknameFragment, true)
            return
        }
        binding.content.isInvisible = !state.loaded
        binding.save.isEnabled = !state.saving
        accessPanel.show(binding.access, state.access, installs = true, optional = true)
        binding.input.isActivated = state.problem != null && state.problem != NicknameUiState.Problem.ACCESS_MISSING
        binding.message.isInvisible = state.problem == null
        binding.message.text = state.problem?.let(requireContext()::describe)
    }
}
