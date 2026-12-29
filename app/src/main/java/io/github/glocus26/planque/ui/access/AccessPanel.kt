package io.github.glocus26.planque.ui.access

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import io.github.glocus26.planque.R
import io.github.glocus26.planque.databinding.ViewAccessRowBinding
import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.ui.common.openAppSettings

/** Les autorisations de Planque, une par ligne. À créer avec le fragment, avant son affichage. */
class AccessPanel(private val fragment: Fragment) {

    private var askedAt = 0L

    /**
     * Après un refus définitif, Android répond aussitôt sans rien afficher : il reste les paramètres de
     * l'app. Un refus que le joueur vient de choisir, lui, ne l'emmène nulle part.
     */
    private val request =
        fragment.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            val unseen = SystemClock.elapsedRealtime() - askedAt < UNSEEN_MILLIS
            if (unseen && answers.values.any { !it }) fragment.openAppSettings()
        }

    /** [playing] : la partie est lancée, seule la localisation compte. */
    @SuppressLint("BatteryLife") // Le Play Store réserve cette demande à certaines apps ; Planque n'y est pas.
    fun show(list: LinearLayout, access: Access, playing: Boolean) {
        list.removeAllViews()
        val off = access.preciseLocation && !access.locationOn
        list.add(
            R.drawable.ic_locate,
            access.canPlay,
            R.string.access_location,
            if (off) R.string.access_location_off else R.string.access_location_detail,
            if (off) R.string.access_turn_on else R.string.access_allow,
        ) {
            if (off) {
                open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            } else {
                // Android exige de demander les deux ; seule la précise permet de jouer.
                ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        if (playing) return
        val app = Uri.fromParts("package", fragment.requireContext().packageName, null)
        list.add(R.drawable.ic_battery, access.unrestrictedBattery, R.string.access_battery, R.string.access_battery_detail) {
            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app))
        }
        list.add(R.drawable.ic_download, access.installs, R.string.access_installs, R.string.access_installs_detail) {
            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app))
        }
        list.add(R.drawable.ic_mic, access.microphone, R.string.access_microphone, R.string.access_microphone_detail) {
            ask(Manifest.permission.RECORD_AUDIO)
        }
        list.add(R.drawable.ic_scan, access.camera, R.string.access_camera, R.string.access_camera_detail) {
            ask(Manifest.permission.CAMERA)
        }
    }

    private fun LinearLayout.add(
        @DrawableRes icon: Int,
        granted: Boolean,
        @StringRes title: Int,
        @StringRes detail: Int,
        @StringRes action: Int = R.string.access_allow,
        onClick: () -> Unit,
    ) {
        val row = ViewAccessRowBinding.inflate(fragment.layoutInflater, this, true)
        row.icon.setImageResource(icon)
        row.title.setText(title)
        row.detail.setText(detail)
        row.action.setText(action)
        row.action.isVisible = !granted
        row.granted.isVisible = granted
        if (!granted) row.root.setOnClickListener { onClick() }
    }

    private fun ask(vararg permissions: String) {
        askedAt = SystemClock.elapsedRealtime()
        request.launch(arrayOf(*permissions))
    }

    /** Certains téléphones n'ont pas la page directe. */
    private fun open(intent: Intent) = try {
        fragment.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        fragment.openAppSettings()
    }

    private companion object {
        const val UNSEEN_MILLIS = 400L
    }
}
