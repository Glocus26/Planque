package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.StateFlow

/** Ce que le joueur autorise sur son téléphone. Le micro et la caméra restent facultatifs. */
data class Access(
    val preciseLocation: Boolean = false,
    /** La localisation du téléphone est allumée. */
    val locationOn: Boolean = false,
    /** Planque peut installer ses mises à jour, sans passer par un magasin d'applications. */
    val installs: Boolean = false,
    val microphone: Boolean = false,
    val camera: Boolean = false,
) {
    val canPlay: Boolean get() = preciseLocation && locationOn

    /** Pour créer son profil, puis pour créer ou rejoindre une partie. */
    val canJoin: Boolean get() = canPlay && installs
}

interface DeviceAccess {
    val state: StateFlow<Access>

    /** Android n'annonce pas un changement d'autorisation : à relire au retour dans l'app. */
    fun refresh()
}
