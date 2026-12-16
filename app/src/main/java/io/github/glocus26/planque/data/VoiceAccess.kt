package io.github.glocus26.planque.data

import kotlinx.serialization.Serializable

/** Adresse du service vocal et jeton limité au salon du joueur. */
@Serializable
data class VoiceAccess(val url: String, val token: String)
