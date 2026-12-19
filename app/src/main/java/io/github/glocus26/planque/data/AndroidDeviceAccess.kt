package io.github.glocus26.planque.data

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.glocus26.planque.BuildConfig
import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.DeviceAccess
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Vit aussi longtemps que l'app : l'écouteur n'a pas à être retiré. */
class AndroidDeviceAccess @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : DeviceAccess {

    private val _state = MutableStateFlow(read())
    override val state: StateFlow<Access> = _state.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(LocationManager.MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun refresh() {
        _state.value = read()
    }

    private fun read() = Access(
        preciseLocation = isGranted(Manifest.permission.ACCESS_FINE_LOCATION),
        locationOn = context.getSystemService<LocationManager>()?.let(LocationManagerCompat::isLocationEnabled) == true,
        // Une version de développement ne reçoit pas de mise à jour : voir UpdateModule.
        installs = BuildConfig.DEBUG || context.packageManager.canRequestPackageInstalls(),
        unrestrictedBattery =
            context.getSystemService<PowerManager>()?.isIgnoringBatteryOptimizations(context.packageName) == true,
        microphone = isGranted(Manifest.permission.RECORD_AUDIO),
        camera = isGranted(Manifest.permission.CAMERA),
    )

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
