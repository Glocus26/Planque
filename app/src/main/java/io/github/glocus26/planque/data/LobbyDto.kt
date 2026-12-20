package io.github.glocus26.planque.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import io.github.glocus26.planque.domain.Avatar
import io.github.glocus26.planque.domain.GameCode
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameSettings
import io.github.glocus26.planque.domain.Lobby
import io.github.glocus26.planque.domain.Player
import io.github.glocus26.planque.domain.Profile
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Signature

/** État du lobby tel que le serveur l'envoie (voir supabase/migrations). */
@Serializable
data class LobbyDto(
    val id: String,
    val code: String,
    @SerialName("host_id") val hostId: String,
    val version: Long,
    val settings: SettingsDto,
    val zone: ZoneDto? = null,
    val players: List<PlayerDto>,
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("server_time") val serverTime: Long? = null,
    val signatures: List<SignatureDto> = emptyList(),
    @SerialName("ended_at") val endedAt: Long? = null,
    val winner: RoleDto? = null,
    @SerialName("team_round") val teamRound: Int = 0,
    @SerialName("paused_at") val pausedAt: Long? = null,
    @SerialName("paused_by") val pausedBy: String? = null,
    @SerialName("launched_at") val launchedAt: Long? = null,
    /** Seulement dans la réponse de get_lobby : le reste est envoyé tel quel à tous. */
    @SerialName("own_role") val ownRole: RoleDto? = null,
    val special: Boolean = false,
    @SerialName("drawn_at") val drawnAt: Long? = null,
    @SerialName("ad_at") val adAt: Long? = null,
) {
    fun toDomain(): Lobby = Lobby(
        id = id,
        code = requireNotNull((GameCode.parse(code) as? GameCode.ParseResult.Valid)?.code) { "Code invalide" },
        hostId = hostId,
        version = version,
        settings = GameSettings(
            mode = settings.mode.toDomain(),
            durationMinutes = settings.durationMinutes,
            headStartMinutes = settings.headStartMinutes,
            revealMinutes = settings.revealMinutes,
            itemCount = settings.items,
            missionCount = settings.missions,
            specialMission = special,
        ),
        zone = zone?.toDomain(),
        players = players.map { it.toDomain() },
        startedAt = startedAt,
        signatures = signatures.map { it.toDomain() },
        endedAt = endedAt,
        winner = winner?.toDomain(),
        teamRound = teamRound,
        pausedAt = pausedAt,
        pausedBy = pausedBy,
        launchedAt = launchedAt,
        drawnAt = drawnAt,
        adAt = adAt,
    )
}

@Serializable
data class SignatureDto(
    @SerialName("player_id") val playerId: String,
    val index: Int,
    val center: PointDto,
    val radius: Int,
) {
    fun toDomain(): Signature = Signature(playerId, index, center.toDomain(), radius)
}

@Serializable
data class SettingsDto(
    val mode: ModeDto,
    @SerialName("duration_minutes") val durationMinutes: Int,
    @SerialName("head_start_minutes") val headStartMinutes: Int,
    @SerialName("reveal_minutes") val revealMinutes: Int,
    val items: Int = 0,
    val missions: Int = 0,
)

@Serializable
data class PlayerDto(
    val id: String,
    val nickname: String,
    val role: RoleDto?,
    val ready: Boolean,
    @SerialName("captured_at") val capturedAt: Long? = null,
    val catches: Int = 0,
    val agent: String? = null,
    val avatar: String? = null,
    val plus: Boolean = false,
    val chosen: Boolean = true,
) {
    fun toDomain(): Player =
        Player(id, nickname, role?.toDomain(), ready, capturedAt, catches, agentOf(agent), profile(), chosen)

    /** Un avatar inconnu vient d'une version plus récente : les initiales le remplacent. */
    private fun profile() = Profile.of(Avatar.entries.find { it.name.lowercase() == avatar }, plus)
}

@Serializable
enum class ModeDto(val wire: String) {
    @SerialName("classic")
    CLASSIC("classic"),

    @SerialName("infected")
    INFECTED("infected"),

    @SerialName("hidden")
    HIDDEN("hidden"),
    ;

    fun toDomain(): GameMode = when (this) {
        CLASSIC -> GameMode.CLASSIC
        INFECTED -> GameMode.INFECTED
        HIDDEN -> GameMode.HIDDEN
    }

    companion object {
        fun of(mode: GameMode): ModeDto = when (mode) {
            GameMode.CLASSIC -> CLASSIC
            GameMode.INFECTED -> INFECTED
            GameMode.HIDDEN -> HIDDEN
        }
    }
}

@Serializable
enum class RoleDto(val wire: String) {
    @SerialName("hunter")
    HUNTER("hunter"),

    @SerialName("fugitive")
    FUGITIVE("fugitive"),
    ;

    fun toDomain(): Role = when (this) {
        HUNTER -> Role.HUNTER
        FUGITIVE -> Role.FUGITIVE
    }

    companion object {
        fun of(role: Role): RoleDto = when (role) {
            Role.HUNTER -> HUNTER
            Role.FUGITIVE -> FUGITIVE
        }
    }
}
