package io.github.glocus26.planque.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Settings
import io.github.glocus26.planque.domain.SettingsRepository
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class DataStoreSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<Settings> = dataStore.data
        // Lecture impossible : on repart des valeurs par défaut plutôt que de bloquer l'app.
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { preferences ->
            Settings(
                nickname = preferences[NICKNAME]?.let { stored ->
                    (Nickname.parse(stored) as? Nickname.ParseResult.Valid)?.nickname
                },
                glassEnabled = preferences[GLASS_ENABLED] ?: true,
            )
        }
        .distinctUntilChanged()

    override suspend fun setNickname(nickname: Nickname) {
        dataStore.edit { it[NICKNAME] = nickname.value }
    }

    override suspend fun setGlassEnabled(enabled: Boolean) {
        dataStore.edit { it[GLASS_ENABLED] = enabled }
    }

    private companion object {
        val NICKNAME = stringPreferencesKey("nickname")
        val GLASS_ENABLED = booleanPreferencesKey("glass_enabled")
    }
}
