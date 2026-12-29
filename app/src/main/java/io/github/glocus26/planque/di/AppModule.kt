package io.github.glocus26.planque.di

import android.content.Context
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.glocus26.planque.BuildConfig
import io.github.glocus26.planque.data.AndroidDeviceAccess
import io.github.glocus26.planque.data.AndroidLocationTracker
import io.github.glocus26.planque.data.AndroidNetworkStatus
import io.github.glocus26.planque.data.AndroidPhoneSenses
import io.github.glocus26.planque.data.DataStoreSettingsRepository
import io.github.glocus26.planque.data.FileTrackStore
import io.github.glocus26.planque.data.GameServer
import io.github.glocus26.planque.data.LiveKitVoiceLink
import io.github.glocus26.planque.data.NetworkStatus
import io.github.glocus26.planque.data.NoGameServer
import io.github.glocus26.planque.data.OnlineGameRepository
import io.github.glocus26.planque.data.OnlineItems
import io.github.glocus26.planque.data.OnlineTeamChannel
import io.github.glocus26.planque.data.RadioCues
import io.github.glocus26.planque.data.SupabaseGameServer
import io.github.glocus26.planque.data.VibratingAlerts
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.GameAlerts
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.ItemRepository
import io.github.glocus26.planque.domain.LocationTracker
import io.github.glocus26.planque.domain.PhoneSenses
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.TeamChannel
import io.github.glocus26.planque.domain.TrackStore
import io.github.glocus26.planque.domain.VoiceCues
import io.github.glocus26.planque.domain.VoiceLink
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    @Singleton
    abstract fun settingsRepository(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun gameRepository(impl: OnlineGameRepository): GameRepository

    @Binds
    @Singleton
    abstract fun deviceAccess(impl: AndroidDeviceAccess): DeviceAccess

    @Binds
    abstract fun networkStatus(impl: AndroidNetworkStatus): NetworkStatus

    @Binds
    abstract fun phoneSenses(impl: AndroidPhoneSenses): PhoneSenses

    @Binds
    abstract fun locationTracker(impl: AndroidLocationTracker): LocationTracker

    @Binds
    abstract fun teamChannel(impl: OnlineTeamChannel): TeamChannel

    @Binds
    abstract fun itemRepository(impl: OnlineItems): ItemRepository

    @Binds
    abstract fun gameAlerts(impl: VibratingAlerts): GameAlerts

    @Binds
    abstract fun voiceLink(impl: LiveKitVoiceLink): VoiceLink

    @Binds
    abstract fun voiceCues(impl: RadioCues): VoiceCues

    companion object {
        @Provides
        @Singleton
        fun preferences(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                produceFile = { context.preferencesDataStoreFile("settings") },
            )

        @Provides
        @Singleton
        fun trackStore(@ApplicationContext context: Context): TrackStore =
            FileTrackStore(File(context.filesDir, "tracks"), Dispatchers.IO)

        @Provides
        @Singleton
        fun serverClock(): ServerClock =
            ServerClock(elapsed = SystemClock::elapsedRealtime, fallback = System::currentTimeMillis)

        @Provides
        @Singleton
        fun gameServer(): GameServer =
            if (BuildConfig.SUPABASE_URL.isEmpty() || BuildConfig.SUPABASE_PUBLISHABLE_KEY.isEmpty()) {
                NoGameServer
            } else {
                SupabaseGameServer(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            }
    }
}
