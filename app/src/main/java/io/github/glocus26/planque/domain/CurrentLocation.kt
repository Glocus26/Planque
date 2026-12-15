package io.github.glocus26.planque.domain

/** Position du téléphone, demandée une seule fois. */
fun interface CurrentLocation {

    /** À appeler avec la permission de localisation. */
    suspend fun find(): Result

    sealed interface Result {
        data class Found(val point: GeoPoint) : Result

        /** La localisation du téléphone est éteinte. */
        data object Disabled : Result
        data object NotFound : Result
    }
}
