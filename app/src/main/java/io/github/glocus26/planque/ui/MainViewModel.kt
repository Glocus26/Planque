package io.github.glocus26.planque.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.glocus26.planque.data.AdAppDownload
import io.github.glocus26.planque.domain.AdBreak
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.ProfileSync
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.Settings
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.VoiceChat
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class MainViewModel @Inject constructor(
    repository: SettingsRepository,
    private val games: GameRepository,
    private val voice: VoiceChat,
    private val access: DeviceAccess,
    private val profile: ProfileSync,
    private val clock: ServerClock,
    ads: AdBreak,
    private val adApp: AdAppDownload,
) : ViewModel() {

    /** null tant que les réglages ne sont pas lus. */
    val settings: StateFlow<Settings?> =
        repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Heure de début de la pub à montrer. */
    val ad: Flow<Long?> = ads.current

    fun serverTime(): Long = clock.now()

    fun downloadAdApp(): Boolean = adApp.start()

    suspend fun keepGameInSync() = games.keepInSync()

    fun refreshAccess() = access.refresh()

    suspend fun keepProfile() = profile.run()

    suspend fun keepLobbyVoice() = voice.followLobby()
}
