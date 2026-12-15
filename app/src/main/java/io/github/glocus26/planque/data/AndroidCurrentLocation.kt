package io.github.glocus26.planque.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import io.github.glocus26.planque.domain.CurrentLocation
import io.github.glocus26.planque.domain.GeoPoint

class AndroidCurrentLocation @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : CurrentLocation {

    @SuppressLint("MissingPermission") // Demandée par l'écran ; son retrait entre-temps est rattrapé.
    override suspend fun find(): CurrentLocation.Result {
        val manager = context.getSystemService<LocationManager>()
        if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) return CurrentLocation.Result.Disabled
        for (provider in PROVIDERS.filter { it in manager.allProviders && manager.isProviderEnabled(it) }) {
            val found = try {
                locate(manager, provider)
            } catch (_: SecurityException) {
                null // Position précise refusée : le fournisseur suivant peut suffire.
            }
            if (found != null) return CurrentLocation.Result.Found(found)
        }
        return CurrentLocation.Result.NotFound
    }

    /** null après le délai d'attente d'Android, 30 s. */
    @SuppressLint("MissingPermission")
    private suspend fun locate(manager: LocationManager, provider: String): GeoPoint? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(
                manager,
                provider,
                signal,
                ContextCompat.getMainExecutor(context),
            ) { location ->
                continuation.resume(location?.let { GeoPoint(it.latitude, it.longitude) })
            }
        }

    private companion object {
        val PROVIDERS = listOfNotNull(
            LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S },
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        )
    }
}
