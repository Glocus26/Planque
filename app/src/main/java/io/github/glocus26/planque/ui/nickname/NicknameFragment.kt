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
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.ui.access.AccessPanel
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

/** Choix du pseudo au premier lancement, puis modification depuis l'accueil ou les réglages. */
@AndroidEntryPoint
class NicknameFragment : Fragment(R.layout.fragment_nickname) {

    private val viewModel: NicknameViewModel by viewModels()
    private val accessPanel = AccessPanel(this)
    private var prefilled = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentNicknameBinding.bind(view)
        prefilled = savedInstanceState != null
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.nickname_title_edit)
        binding.save.setOnClickListener { submit(binding) }
        binding.input.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) submit(binding) }
        }
        // Sans pseudo, l'accueil ramènerait ici : retour quitte donc l'app.
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) {
            if (viewModel.state.value.current == null) {
                requireActivity().finish()
            } else {
                findNavController().navigateUp()
            }
        }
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
        val current = state.current
        val editing = current != null
        binding.content.isInvisible = !state.loaded
        binding.header.backGlass.isVisible = editing
        binding.header.title.setText(if (editing) R.string.nickname_title_edit else R.string.nickname_title_first)
        binding.save.setText(if (editing) R.string.nickname_save else R.string.nickname_start)
        binding.save.isEnabled = !state.saving
        binding.accessGroup.isVisible = !editing
        if (!editing) accessPanel.show(binding.access, state.access, installs = true, optional = true)
        if (current != null && !prefilled) {
            prefilled = true
            binding.input.setText(current.value)
            binding.input.setSelection(current.value.length)
        }
        binding.input.isActivated = state.problem != null && state.problem != NicknameUiState.Problem.ACCESS_MISSING
        binding.message.isInvisible = state.problem == null
        binding.message.text = when (state.problem) {
            null -> null
            NicknameUiState.Problem.TOO_SHORT -> getString(R.string.nickname_error_short, Nickname.MIN_LENGTH)
            NicknameUiState.Problem.TOO_LONG -> getString(R.string.nickname_error_long, Nickname.MAX_LENGTH)
            NicknameUiState.Problem.INVALID_CHARACTER -> getString(R.string.nickname_error_character)
            NicknameUiState.Problem.ACCESS_MISSING -> getString(R.string.nickname_error_access)
            NicknameUiState.Problem.SAVE_FAILED -> getString(R.string.error_save)
        }
    }
}
