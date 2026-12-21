package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.Flow

data class Settings(
    val nickname: Nickname?,
    val glassEnabled: Boolean,
    /** Sons en plus des vibrations. */
    val soundsEnabled: Boolean = false,
    /** Une pub passe chez tous les joueurs avant les parties que ce téléphone lance. */
    val adsEnabled: Boolean = false,
    val profile: Profile = Profile(),
    /** Le joueur a lu les consignes de sécurité. */
    val safetyRead: Boolean = false,
    /** Jour d'entrée dans Planque+, pour la carte de membre. */
    val plusSince: Long? = null,
    /** La page Planque+ a déjà été vue : elle ne s'ouvre plus d'elle-même. */
    val plusSeen: Boolean = false,
) {
    /** Planque+ retire la pub, quel que soit le réglage. */
    val playsAds: Boolean get() = adsEnabled && !profile.plus
}

interface SettingsRepository {
    val settings: Flow<Settings>

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setNickname(nickname: Nickname)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setGlassEnabled(enabled: Boolean)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setSoundsEnabled(enabled: Boolean)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setAdsEnabled(enabled: Boolean)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setProfile(profile: Profile)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setSafetyRead()

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setPlusSince(time: Long)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setPlusSeen()
}
