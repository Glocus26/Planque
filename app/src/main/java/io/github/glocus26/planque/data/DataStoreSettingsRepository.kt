package io.github.glocus26.planque.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.Profile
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
                soundsEnabled = preferences[SOUNDS_ENABLED] ?: false,
                adsEnabled = preferences[ADS_ENABLED] ?: false,
                profile = Profile.of(
                    avatar = preferences[AVATAR]?.let { name -> Avatar.entries.find { it.name == name } },
                    plus = preferences[PLUS] ?: false,
                ),
                safetyRead = preferences[SAFETY_READ] ?: false,
                plusSince = preferences[PLUS_SINCE],
                plusSeen = preferences[PLUS_SEEN] ?: false,
            )
        }
        .distinctUntilChanged()

    override suspend fun setNickname(nickname: Nickname) {
        dataStore.edit { it[NICKNAME] = nickname.value }
    }

    override suspend fun setGlassEnabled(enabled: Boolean) {
        dataStore.edit { it[GLASS_ENABLED] = enabled }
    }

    override suspend fun setSoundsEnabled(enabled: Boolean) {
        dataStore.edit { it[SOUNDS_ENABLED] = enabled }
    }

    override suspend fun setAdsEnabled(enabled: Boolean) {
        dataStore.edit { it[ADS_ENABLED] = enabled }
    }

    override suspend fun setProfile(profile: Profile) {
        dataStore.edit { preferences ->
            val avatar = profile.avatar
            if (avatar == null) preferences.remove(AVATAR) else preferences[AVATAR] = avatar.name
            preferences[PLUS] = profile.plus
        }
    }

    override suspend fun setSafetyRead() {
        dataStore.edit { it[SAFETY_READ] = true }
    }

    override suspend fun setPlusSince(time: Long) {
        dataStore.edit { it[PLUS_SINCE] = time }
    }

    override suspend fun setPlusSeen() {
        dataStore.edit { it[PLUS_SEEN] = true }
    }

    private companion object {
        val SOUNDS_ENABLED = booleanPreferencesKey("sounds_enabled")
        val ADS_ENABLED = booleanPreferencesKey("ads_enabled")
        val AVATAR = stringPreferencesKey("avatar")
        val PLUS = booleanPreferencesKey("plus")
        val SAFETY_READ = booleanPreferencesKey("safety_read")
        val PLUS_SINCE = longPreferencesKey("plus_since")
        val PLUS_SEEN = booleanPreferencesKey("plus_seen")
        val NICKNAME = stringPreferencesKey("nickname")
        val GLASS_ENABLED = booleanPreferencesKey("glass_enabled")
    }
}
