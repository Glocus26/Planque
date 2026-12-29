package io.github.glocus26.planque.ui.join

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResultListener
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentJoinBinding
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.focusWithKeyboard
import io.github.glocus26.planque.ui.common.isNfcOn
import io.github.glocus26.planque.ui.common.messageRes
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.readPhones
import io.github.glocus26.planque.ui.common.setLeadingIcon
import io.github.glocus26.planque.ui.common.setUpHeader

@AndroidEntryPoint
class JoinFragment : Fragment(R.layout.fragment_join) {

    private val viewModel: JoinViewModel by viewModels()
    private var openedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readPhones { content ->
            val code = GameCode.fromQr(content) ?: return@readPhones
            val binding = FragmentJoinBinding.bind(requireView())
            binding.code.setText(code.value)
            submit(binding)
        }
    }

    /** Aussi au retour des paramètres, où le NFC a pu être allumé. */
    override fun onResume() {
        super.onResume()
        val binding = FragmentJoinBinding.bind(requireView())
        binding.nfc.isVisible = NfcAdapter.getDefaultAdapter(requireContext()) != null
        binding.nfc.setText(if (isNfcOn) R.string.join_nfc else R.string.join_nfc_off)
        binding.nfc.setLeadingIcon(R.drawable.ic_nfc, NFC_ICON)
        binding.nfc.setOnClickListener { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
        binding.nfc.isClickable = !isNfcOn
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentJoinBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.join_title)
        binding.join.setOnClickListener { submit(binding) }
        binding.scan.setOnClickListener { navigateFrom(R.id.joinFragment, R.id.action_join_to_scan) }
        binding.code.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_GO).also { if (it) submit(binding) }
        }
        // Pas au retour du scan : le clavier cacherait le résultat.
        if (savedInstanceState == null && !openedOnce) binding.code.focusWithKeyboard()
        openedOnce = true
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    /** Écoute la saisie après la restauration du champ, qui ne doit pas effacer l'erreur affichée. */
    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        val binding = FragmentJoinBinding.bind(requireView())
        binding.code.doAfterTextChanged { viewModel.onCodeEdited() }
        setFragmentResultListener(ScanFragment.RESULT) { _, result ->
            binding.code.setText(result.getString(ScanFragment.CODE))
            submit(binding)
        }
    }

    private fun submit(binding: FragmentJoinBinding) {
        viewModel.join(binding.code.text?.toString().orEmpty())
    }

    private fun render(binding: FragmentJoinBinding, state: JoinUiState) {
        if (state.joined) {
            navigateFrom(R.id.joinFragment, R.id.action_join_to_lobby)
            return
        }
        val problem = state.problem
        binding.join.isEnabled = !state.joining
        binding.scan.isEnabled = !state.joining
        binding.join.setText(if (state.joining) R.string.join_joining else R.string.join_action)
        binding.code.hasError = problem == JoinUiState.Problem.IncompleteCode ||
            problem == JoinUiState.Problem.InvalidCharacter ||
            problem == JoinUiState.Problem.Refused(GameError.GAME_NOT_FOUND)
        binding.message.isInvisible = problem == null
        binding.message.text = when (problem) {
            null -> null
            JoinUiState.Problem.IncompleteCode -> getString(R.string.join_error_incomplete, GameCode.LENGTH)
            JoinUiState.Problem.InvalidCharacter -> getString(R.string.join_error_character)
            JoinUiState.Problem.NoNickname -> getString(R.string.join_error_nickname)
            JoinUiState.Problem.NoAccess -> getString(R.string.join_error_access)
            is JoinUiState.Problem.Outdated -> getString(R.string.join_error_outdated, problem.version)
            is JoinUiState.Problem.Refused -> getString(problem.error.messageRes)
        }
    }

    private companion object {
        const val NFC_ICON = 22
    }
}
