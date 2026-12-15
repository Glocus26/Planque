package io.github.glocus26.planque.domain

import kotlinx.coroutines.flow.Flow

data class Settings(
    val nickname: Nickname?,
    val glassEnabled: Boolean,
)

interface SettingsRepository {
    val settings: Flow<Settings>

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setNickname(nickname: Nickname)

    /** @throws java.io.IOException si l'écriture échoue. */
    suspend fun setGlassEnabled(enabled: Boolean)
}
