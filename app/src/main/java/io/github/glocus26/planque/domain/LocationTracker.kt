package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.Flow

/** Suivi continu de la position du téléphone, tant que le flux est collecté. */
fun interface LocationTracker {

    fun track(intervalMillis: Long): Flow<Event>

    sealed interface Event {
        data class Moved(val point: GeoPoint, val accuracyMeters: Float) : Event

        /** Aucune position encore. [satellites] : ceux que le GPS capte en ce moment. */
        data class Searching(val satellites: Int) : Event

        /** La localisation du téléphone est éteinte. Le suivi reprend seul si elle est rallumée. */
        data object Disabled : Event

        /** La position précise n'est pas autorisée. Le flux s'arrête. */
        data object Denied : Event
    }
}
