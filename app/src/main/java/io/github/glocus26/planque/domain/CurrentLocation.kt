package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.LocationTracker.Event
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull

/** Position du téléphone, demandée une seule fois. */
fun interface CurrentLocation {

    /**
     * À appeler avec la permission de localisation. [onSearching] reçoit le nombre de satellites
     * captés tant que rien n'est trouvé.
     */
    suspend fun find(onSearching: (satellites: Int) -> Unit): Result

    sealed interface Result {
        data class Found(val point: GeoPoint) : Result

        /** La localisation du téléphone est éteinte. */
        data object Disabled : Result
        data object NotFound : Result
    }
}

class TrackedLocation @Inject constructor(private val tracker: LocationTracker) : CurrentLocation {

    override suspend fun find(onSearching: (satellites: Int) -> Unit): CurrentLocation.Result {
        val event = withTimeoutOrNull(PATIENCE) {
            tracker.track(INTERVAL)
                .onEach { if (it is Event.Searching) onSearching(it.satellites) }
                .first { it !is Event.Searching }
        }
        return when (event) {
            is Event.Moved -> CurrentLocation.Result.Found(event.point)
            Event.Disabled -> CurrentLocation.Result.Disabled
            else -> CurrentLocation.Result.NotFound
        }
    }

    private companion object {
        const val INTERVAL = 1_000L

        /** Sans Wi-Fi ni réseau pour l'aider, un GPS met souvent plus d'une minute la première fois. */
        const val PATIENCE = 180_000L
    }
}
