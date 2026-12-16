package io.github.glocus26.planque.ui.join

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResult
import androidx.navigation.fragment.findNavController
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.FragmentScanBinding
import io.github.glocus26.planque.domain.CaptureCode
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.ui.common.padForSystemBars
import io.github.glocus26.planque.ui.common.setUpHeader

/** Lit le QR code d'une partie, ou d'une capture avec l'argument [CAPTURE], et renvoie son code. */
class ScanFragment : Fragment(R.layout.fragment_scan) {

    private var binding: FragmentScanBinding? = null
    private var asked = false
    private val capture get() = arguments?.getBoolean(CAPTURE) == true

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { showCamera() }

    private val onScan = BarcodeCallback { result ->
        val text = result.text.orEmpty()
        val code = if (capture) CaptureCode.fromQr(text)?.value else GameCode.fromQr(text)?.value
        if (code == null) {
            binding?.hint?.setText(if (capture) R.string.capture_wrong_qr else R.string.scan_wrong_qr)
        } else {
            binding?.camera?.stopDecoding()
            setFragmentResult(RESULT, Bundle().apply { putString(CODE, code) })
            findNavController().popBackStack(R.id.scanFragment, true)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentScanBinding.bind(view).also { this.binding = it }
        asked = savedInstanceState?.getBoolean(ASKED) ?: false
        binding.content.padForSystemBars()
        setUpHeader(binding.header, R.string.scan_title)
        if (capture) binding.hint.setText(R.string.capture_scan_hint)
        binding.camera.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
        binding.camera.cameraSettings.isContinuousFocusEnabled = true
        binding.cameraFrame.clipToOutline = true
        binding.camera.decodeContinuous(onScan)
        binding.allow.setOnClickListener { askAgain() }
        if (!hasCamera() && !asked) {
            asked = true
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    /** Après deux refus, Android n'affiche plus la demande : il reste les paramètres de l'app. */
    private fun askAgain() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            requestCamera.launch(Manifest.permission.CAMERA)
        } else {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", requireContext().packageName, null),
                ),
            )
        }
    }

    private fun hasCamera(): Boolean =
        ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun showCamera() {
        val binding = binding ?: return
        val granted = hasCamera()
        binding.cameraFrame.isVisible = granted
        binding.hint.isVisible = granted
        binding.denied.isVisible = !granted
        if (granted && isResumed) binding.camera.resume()
    }

    override fun onResume() {
        super.onResume()
        showCamera()
    }

    override fun onPause() {
        binding?.camera?.pause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ASKED, asked)
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    companion object {
        const val RESULT = "scan"
        const val CODE = "code"
        const val CAPTURE = "capture"
        private const val ASKED = "asked"
    }
}
