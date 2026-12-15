package io.github.glocus26.planque.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.LocationTracker
import io.github.glocus26.planque.domain.LocationTracker.Event

class AndroidLocationTracker @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : LocationTracker {

    @SuppressLint("MissingPermission") // Vérifiée à la première ligne.
    override fun track(intervalMillis: Long): Flow<Event> = callbackFlow {
        val manager = context.getSystemService<LocationManager>()
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        if (manager == null || allowed != PackageManager.PERMISSION_GRANTED) {
            send(Event.Denied)
            channel.close()
            return@callbackFlow
        }
        val listener = object : LocationListenerCompat {
            private var lastGps = 0L

            override fun onLocationChanged(location: Location) {
                // Sans fournisseur fusionné, le réseau ne sert qu'à défaut de GPS.
                if (location.provider == LocationManager.GPS_PROVIDER) {
                    lastGps = location.elapsedRealtimeNanos
                } else if (location.provider == LocationManager.NETWORK_PROVIDER && lastGps != 0L &&
                    location.elapsedRealtimeNanos - lastGps < GPS_PRIORITY_NANOS
                ) {
                    return
                }
                trySend(Event.Moved(GeoPoint(location.latitude, location.longitude), location.accuracy))
            }

            override fun onProviderDisabled(provider: String) {
                if (!LocationManagerCompat.isLocationEnabled(manager)) trySend(Event.Disabled)
            }
        }
        val request = LocationRequestCompat.Builder(intervalMillis)
            .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(intervalMillis / 2)
            .build()
        if (!LocationManagerCompat.isLocationEnabled(manager)) send(Event.Disabled)
        providers(manager).forEach { provider ->
            LocationManagerCompat.requestLocationUpdates(
                manager,
                provider,
                request,
                ContextCompat.getMainExecutor(context),
                listener,
            )
        }
        awaitClose { LocationManagerCompat.removeUpdates(manager, listener) }
    }

    private fun providers(manager: LocationManager): List<String> {
        val known = manager.allProviders
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in known) {
            return listOf(LocationManager.FUSED_PROVIDER)
        }
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { it in known }
    }

    private companion object {
        const val GPS_PRIORITY_NANOS = 30_000_000_000L
    }
}
