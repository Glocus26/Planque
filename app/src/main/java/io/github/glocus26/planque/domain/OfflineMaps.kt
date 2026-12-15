package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.StateFlow

/** Carte de la zone de jeu, gardée sur le téléphone pour ne rien télécharger pendant la partie. */
interface OfflineMaps {
    val status: StateFlow<OfflineMapStatus>

    /** Prépare la carte de cette zone. Sans Wi-Fi, attend un appel à [download]. */
    fun prepare(zone: Zone)

    /** Télécharge ou reprend le téléchargement, même en données mobiles. */
    fun download(zone: Zone)
}

sealed interface OfflineMapStatus {
    data object Unknown : OfflineMapStatus

    /** Connexion limitée : c'est au joueur de lancer le téléchargement. */
    data object WaitingForWifi : OfflineMapStatus
    data class Downloading(val percent: Int) : OfflineMapStatus
    data class Ready(val bytes: Long) : OfflineMapStatus
    data class Failed(val offline: Boolean) : OfflineMapStatus
}
