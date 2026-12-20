package io.github.glocus26.planque.ui

import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.CaptureCode
import io.github.glocus26.planque.domain.GameAlerts
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameError
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.ItemAnswer
import io.github.glocus26.planque.domain.ItemRepository
import io.github.glocus26.planque.domain.Lobby
import io.github.glocus26.planque.domain.Nickname
import io.github.glocus26.planque.domain.OfflineMapStatus
import io.github.glocus26.planque.domain.OfflineMaps
import io.github.glocus26.planque.domain.PastPosition
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.PositionAnswer
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Settings
import io.github.glocus26.planque.domain.SpecialMission
import io.github.glocus26.planque.domain.SettingsRepository
import io.github.glocus26.planque.domain.Access
import io.github.glocus26.planque.domain.DeviceAccess
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.Release
import io.github.glocus26.planque.domain.ReleaseInstaller
import io.github.glocus26.planque.domain.ReleaseSource
import io.github.glocus26.planque.domain.TrackRecorder
import io.github.glocus26.planque.domain.TrackStep
import io.github.glocus26.planque.domain.TrackStore
import io.github.glocus26.planque.domain.Updates
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.TeamItems
import io.github.glocus26.planque.domain.VoiceCues
import io.github.glocus26.planque.domain.VoiceLink
import io.github.glocus26.planque.domain.Zone
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

fun nickname(value: String): Nickname = (Nickname.parse(value) as Nickname.ParseResult.Valid).nickname

fun gameCode(value: String): GameCode = (GameCode.parse(value) as GameCode.ParseResult.Valid).code

/** Partie K7Q2 vue par le joueur « u1 ». */
fun joinedGame(hostId: String = "u1", vararg playerIds: String = arrayOf("u1", "u2")) = GameState.Joined(
    lobby = Lobby(
        id = "g1",
        code = gameCode("K7Q2"),
        hostId = hostId,
        version = 1,
        settings = GameSettings(GameMode.CLASSIC, 45, 5, 5),
        zone = null,
        players = playerIds.map { Player(it, "Joueur $it", Role.FUGITIVE, ready = false) },
    ),
    ownId = "u1",
)

class FakeTrackStore : TrackStore {
    val steps = mutableListOf<TrackStep>()
    override suspend fun add(game: String, steps: List<TrackStep>) {
        this.steps += steps
    }
    override suspend fun load(game: String): List<TrackStep> = steps
}

fun noRecord() = TrackRecorder(FakeTrackStore(), ServerClock(elapsed = { 0 }, fallback = { 0 }))

/** Comme dans une version de développement. */
fun noUpdates() = Updates(
    source = object : ReleaseSource {
        override suspend fun latest(): Release? = null
    },
    installer = object : ReleaseInstaller {
        override suspend fun install(release: Release, onProgress: (Int) -> Unit) = Unit
    },
    currentVersion = "0.0.0",
    enabled = false,
)

class FakeDeviceAccess(
    initial: Access = Access(preciseLocation = true, locationOn = true, installs = true, unrestrictedBattery = true),
) : DeviceAccess {
    override val state = MutableStateFlow(initial)
    override fun refresh() = Unit
}

class FakeSettingsRepository(nickname: Nickname? = null) : SettingsRepository {
    override val settings = MutableStateFlow(Settings(nickname, glassEnabled = true))
    var writesFail = false

    override suspend fun setNickname(nickname: Nickname) = write { it.copy(nickname = nickname) }

    override suspend fun setGlassEnabled(enabled: Boolean) = write { it.copy(glassEnabled = enabled) }

    override suspend fun setSoundsEnabled(enabled: Boolean) = write { it.copy(soundsEnabled = enabled) }

    override suspend fun setAdsEnabled(enabled: Boolean) = write { it.copy(adsEnabled = enabled) }

    override suspend fun setProfile(profile: Profile) = write { it.copy(profile = profile) }

    override suspend fun setSafetyRead() = write { it.copy(safetyRead = true) }

    override suspend fun setPlusSince(time: Long) = write { it.copy(plusSince = time) }

    override suspend fun setPlusSeen() = write { it.copy(plusSeen = true) }

    private fun write(change: (Settings) -> Settings) {
        if (writesFail) throw IOException("disque plein")
        settings.update(change)
    }
}

/** Chaque demande attend que le test fournisse la réponse. */
class FakeGameRepository(initial: GameState = GameState.None()) : GameRepository {
    override val state = MutableStateFlow(initial)
    val requests = mutableListOf<String>()
    var answer = CompletableDeferred<GameError?>()

    override suspend fun resume() = request("resume")
    override suspend fun create(host: Nickname) = request("create ${host.value}")
    override suspend fun join(code: GameCode, player: Nickname) = request("join ${code.value} ${player.value}")
    override suspend fun leave() = request("leave")
    override suspend fun setReady(ready: Boolean) = request("ready $ready")
    override suspend fun chooseTeam(role: Role) = request("team $role")
    override suspend fun chooseAgent(agent: Agent?) = request("agent $agent")
    override suspend fun setProfile(profile: Profile) = request("profile ${profile.avatar} ${profile.plus}")
    override suspend fun pause() = request("pause")
    override suspend fun endPause() = request("end pause")
    override suspend fun setRole(playerId: String, role: Role) = request("role $playerId $role")
    override suspend fun shuffleRoles() = request("shuffle")
    override suspend fun kick(playerId: String) = request("kick $playerId")
    override suspend fun updateSettings(settings: GameSettings) = request("settings ${settings.durationMinutes}")
    override suspend fun updateZone(zone: Zone) = request("zone ${zone.outline.size}")
    override suspend fun setSpecialMission(mission: SpecialMission?) = request("special ${mission?.question}")
    override suspend fun playAd() = request("ad")
    override suspend fun start(places: List<GeoPoint>) = request("start ${places.size}")
    override suspend fun skipHeadStart() = request("skip head start")
    override suspend fun forceCapture(playerId: String) = request("force capture $playerId")
    override suspend fun stop() = request("stop")
    override suspend fun sendSignature(index: Int, position: GeoPoint) = request("signature $index")
    override suspend fun keepInSync() = awaitCancellation()

    override fun acknowledgeRemoval() {
        if (state.value is GameState.None) state.value = GameState.None()
    }

    private suspend fun request(description: String): GameError? {
        requests += description
        return answer.await()
    }
}

/** Serveur d'objets dont le test écrit les réponses. */
class FakeItemRepository : ItemRepository {
    var answer = ItemAnswer(TeamItems(voiceUnlocked = true, onMap = emptyList(), owned = emptyList()))
    val requests = mutableListOf<String>()
    var lastProbe = ""

    override suspend fun load(): ItemAnswer = answer.also { requests += "load" }
    override suspend fun pick(itemId: String, position: GeoPoint): ItemAnswer = answer.also { requests += "pick $itemId" }
    override suspend fun use(itemId: String, probeId: String, position: GeoPoint?): ItemAnswer {
        requests += "use $itemId"
        lastProbe = probeId
        return answer
    }
    override suspend fun finishMission(missionId: String, position: GeoPoint) = answer.also { requests += "finish $missionId" }
    override suspend fun answerMission(missionId: String, answer: String, position: GeoPoint) =
        this.answer.also { requests += "answer $missionId $answer" }
    override suspend fun failMission(missionId: String) = answer.also { requests += "fail $missionId" }

    /** Réponses à l'ouverture du pacte, une par appel. */
    val offers = ArrayDeque<ItemAnswer>()
    override suspend fun openPact(): ItemAnswer {
        requests += "open pact"
        return offers.removeFirst()
    }
    override suspend fun answerPact(accept: Boolean) = answer.also { requests += "pact $accept" }
    override suspend fun startContact(probeId: String, position: GeoPoint) = answer.also { requests += "contact" }
    override suspend fun capture(code: CaptureCode) = answer.also { requests += "capture ${code.value}" }
    override suspend fun holdZone(zoneId: String, position: GeoPoint) = answer.also { requests += "hold $zoneId" }
    override suspend fun signalPresence(position: GeoPoint): Boolean {
        requests += "presence"
        return true
    }
    override suspend fun answerProbe(probeId: String, position: GeoPoint) {
        requests += "answer $probeId"
    }

    /** Réponses aux positions envoyées, une par appel ; la dernière reste. */
    val reports = ArrayDeque<PositionAnswer>()
    var lastTrail = emptyList<PastPosition>()

    override suspend fun usePower(ultimate: Boolean, probeId: String, position: GeoPoint, bearing: Int?): ItemAnswer {
        requests += listOfNotNull(if (ultimate) "ultimate" else "ability", bearing).joinToString(" ")
        lastProbe = probeId
        return answer
    }
    override suspend fun reportPosition(position: GeoPoint, trail: List<PastPosition>): PositionAnswer? {
        requests += "report"
        lastTrail = trail
        return if (reports.size > 1) reports.removeFirst() else reports.firstOrNull()
    }
}

object SilentAlerts : GameAlerts {
    override fun huntersReleased() = Unit
    override fun revealed() = Unit
    override fun leftZone() = Unit
    override fun itemPicked() = Unit
    override fun missionNearby() = Unit
    override fun contact() = Unit
    override fun mustWalk() = Unit
    override fun pactOffered() = Unit
    override fun alarm() = Unit
    override fun stageReached() = Unit
    override fun locationLost() = Unit
    override fun paused() = Unit
    override fun resumed() = Unit
    override fun spotted() = Unit
    override fun captured() = Unit
    override fun gameOver() = Unit
}

/** Vocal sans réseau : le test choisit ce qui arrive sur la liaison en cours. */
class FakeVoiceLink : VoiceLink {
    var link = Channel<VoiceLink.Event>(Channel.UNLIMITED)
    var joins = 0
    var talking: StateFlow<Boolean>? = null

    override fun join(talking: StateFlow<Boolean>): Flow<VoiceLink.Event> {
        joins++
        this.talking = talking
        return Channel<VoiceLink.Event>(Channel.UNLIMITED).also { link = it }.receiveAsFlow()
    }
}

class FakeVoiceCues : VoiceCues {
    val played = mutableListOf<String>()
    override fun started() { played += "start" }
    override fun ended() { played += "end" }
}

class FakeOfflineMaps : OfflineMaps {
    override val status = MutableStateFlow<OfflineMapStatus>(OfflineMapStatus.Unknown)
    val requests = mutableListOf<String>()

    override fun prepare(zone: Zone) {
        requests += "prepare"
    }

    override fun download(zone: Zone) {
        requests += "download"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())
    override fun finished(description: Description) = Dispatchers.resetMain()
}
