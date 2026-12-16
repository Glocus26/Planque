package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.Flow

data class Settings(
    val nickname: Nickname?,
    val glassEnabled: Boolean,
    /** Sons en plus des vibrations. */
    val soundsEnabled: Boolean = false,
    val profile: Profile = Profile(),
    /** Le joueur a lu les consignes de sécurité. */
    val safetyRead: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<Settings>

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setNickname(nickname: Nickname)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setGlassEnabled(enabled: Boolean)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setSoundsEnabled(enabled: Boolean)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setProfile(profile: Profile)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setSafetyRead()
}
