package io.github.glocus26.planque.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.ui.common.openAppSettings

/** Demande l'accès au micro. À créer avec l'écran, comme Android l'exige. */
class Microphone(private val fragment: Fragment, private val onAnswer: () -> Unit = {}) {

    var refused = false
        private set

    val isAllowed: Boolean
        get() = ContextCompat.checkSelfPermission(
            fragment.requireContext(),
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    private val request =
        fragment.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val refusedForGood = !granted &&
                !fragment.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            // Au second refus, Android ne pose plus la question : seuls ses paramètres restent.
            if (refusedForGood && refused) fragment.openAppSettings()
            refused = !granted
            onAnswer()
        }

    fun ask() = request.launch(Manifest.permission.RECORD_AUDIO)
}
