package io.github.glocus26.planque.ui.mission

import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.Mission
import io.github.glocus26.planque.domain.MissionReward
import io.github.glocus26.planque.ui.game.messageRes

@get:StringRes
val Mission.Kind.nameRes: Int
    get() = when (this) {
        Mission.Kind.QUIET -> R.string.mission_quiet
        Mission.Kind.PUBLIC -> R.string.mission_public
        Mission.Kind.RELAY -> R.string.mission_relay
    }

/** Ce que la mission rapporte au camp du joueur. */
@StringRes
fun Mission.Kind.purposeRes(hunter: Boolean): Int = when (this) {
    Mission.Kind.QUIET -> R.string.mission_quiet_purpose
    Mission.Kind.PUBLIC -> if (hunter) R.string.mission_public_hunter else R.string.mission_public_fugitive
    Mission.Kind.RELAY -> R.string.mission_relay_purpose
}

@get:StringRes
val Mission.Challenge.rulesRes: Int
    get() = when (this) {
        Mission.Challenge.SYNC -> R.string.mission_sync_rules
        Mission.Challenge.SEQUENCE -> R.string.mission_sequence_rules
        Mission.Challenge.SIGNAL -> R.string.mission_signal_rules
    }

@get:StringRes
val MissionReward.messageRes: Int
    get() = when (this) {
        MissionReward.WIDE_CIRCLE -> R.string.reward_wide
        MissionReward.TEAM_WIDE_CIRCLE -> R.string.reward_team_wide
        MissionReward.SCAN -> R.string.reward_scan
        MissionReward.RADAR -> R.string.reward_radar
        MissionReward.COMPASS -> R.string.reward_compass
    }

@get:StringRes
val ItemError.missionRes: Int
    get() = if (this == ItemError.UNAVAILABLE) R.string.mission_unavailable else messageRes
