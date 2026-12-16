package io.github.glocus26.planque.ui.game

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.os.bundleOf
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResultListener
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentCaptureBinding
import io.github.glocus26.planque.domain.CaptureCode
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.isNfcOn
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.readPhones
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.join.ScanFragment

/** Le chasseur saisit ou scanne le code affiché par le fugitif. */
@AndroidEntryPoint
class CaptureFragment : Fragment(R.layout.fragment_capture) {

    private val viewModel: CaptureViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readPhones { content ->
            val code = CaptureCode.fromQr(content) ?: return@readPhones
            val binding = FragmentCaptureBinding.bind(requireView())
            binding.code.setText(code.value)
            submit(binding)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentCaptureBinding.bind(view)
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.capture_title)
        binding.capture.setOnClickListener { submit(binding) }
        binding.scan.setOnClickListener {
            navigateFrom(R.id.captureFragment, R.id.action_capture_to_scan, bundleOf(ScanFragment.CAPTURE to true))
        }
        binding.code.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_GO).also { if (it) submit(binding) }
        }
        binding.nfc.isVisible = isNfcOn
        collectWhileStarted(viewModel.state) { render(binding, it) }
    }

    /** Écoute la saisie après la restauration du champ, qui ne doit pas effacer l'erreur affichée. */
    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        val binding = FragmentCaptureBinding.bind(requireView())
        binding.code.doAfterTextChanged { viewModel.onCodeEdited() }
        setFragmentResultListener(ScanFragment.RESULT) { _, result ->
            binding.code.setText(result.getString(ScanFragment.CODE))
            submit(binding)
        }
    }

    private fun submit(binding: FragmentCaptureBinding) {
        viewModel.capture(binding.code.text?.toString().orEmpty())
    }

    private fun render(binding: FragmentCaptureBinding, state: CaptureUiState) {
        if (state.captured) {
            findNavController().popBackStack(R.id.captureFragment, true)
            return
        }
        val near = state.nicknames.isNotEmpty()
        binding.detail.text = if (near) {
            getString(R.string.capture_detail, state.nicknames.joinToString(), state.secondsLeft)
        } else {
            getString(R.string.capture_lost)
        }
        binding.capture.isEnabled = near && !state.busy
        binding.scan.isEnabled = near && !state.busy
        binding.message.isInvisible = state.problem == null
        binding.message.text = when (val problem = state.problem) {
            null -> null
            CaptureUiState.Problem.IncompleteCode -> getString(R.string.capture_incomplete, CaptureCode.LENGTH)
            is CaptureUiState.Problem.Refused -> getString(problem.error.messageRes)
        }
    }
}
