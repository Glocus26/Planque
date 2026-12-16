package io.github.glocus26.planque.ui.game

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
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
import io.github.glocus26.planque.domain.CaptureApdu
import io.github.glocus26.planque.domain.CaptureCode
import io.github.glocus26.planque.ui.common.collectWhileStarted
import io.github.glocus26.planque.ui.common.navigateFrom
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader
import io.github.glocus26.planque.ui.join.ScanFragment
import java.io.IOException

/** Le chasseur saisit ou scanne le code affiché par le fugitif. */
@AndroidEntryPoint
class CaptureFragment : Fragment(R.layout.fragment_capture) {

    private val viewModel: CaptureViewModel by viewModels()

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
        binding.nfc.isVisible = NfcAdapter.getDefaultAdapter(requireContext())?.isEnabled == true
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

    override fun onResume() {
        super.onResume()
        val nfc = NfcAdapter.getDefaultAdapter(requireContext())?.takeIf { it.isEnabled } ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        nfc.enableReaderMode(requireActivity(), ::readCode, flags, null)
    }

    override fun onPause() {
        NfcAdapter.getDefaultAdapter(requireContext())?.disableReaderMode(requireActivity())
        super.onPause()
    }

    /** Appelé hors du fil principal, pour chaque téléphone ou carte approché. */
    private fun readCode(tag: Tag) {
        val code = try {
            IsoDep.get(tag)?.use { link ->
                link.connect()
                CaptureApdu.readAnswer(link.transceive(CaptureApdu.request))
            }
        } catch (_: IOException) {
            // Éloignés trop tôt : le joueur recommence.
            null
        } ?: return
        view?.post { view?.let { FragmentCaptureBinding.bind(it).code.setText(code.value) }.also { viewModel.capture(code.value) } }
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
