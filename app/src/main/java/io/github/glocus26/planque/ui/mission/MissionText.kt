package io.github.glocus26.planque.ui.mission

import android.content.Context
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.DefuseGame
import io.github.glocus26.planque.domain.DefuseGame.Condition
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
        Mission.Kind.VAULT -> R.string.mission_vault
    }

/** Ce que la mission rapporte au camp du joueur. */
@StringRes
fun Mission.Kind.purposeRes(hunter: Boolean): Int = when (this) {
    Mission.Kind.QUIET -> R.string.mission_quiet_purpose
    Mission.Kind.PUBLIC -> if (hunter) R.string.mission_public_hunter else R.string.mission_public_fugitive
    Mission.Kind.RELAY -> R.string.mission_relay_purpose
    Mission.Kind.VAULT -> if (hunter) R.string.mission_vault_hunter else R.string.mission_vault_fugitive
}

@get:StringRes
val Mission.Challenge.rulesRes: Int
    get() = when (this) {
        Mission.Challenge.SYNC -> R.string.mission_sync_rules
        Mission.Challenge.SEQUENCE -> R.string.mission_sequence_rules
        Mission.Challenge.SIGNAL -> R.string.mission_signal_rules
        Mission.Challenge.DEFUSE -> R.string.mission_defuse_rules
        Mission.Challenge.SAFE -> R.string.mission_safe_rules
    }

@get:StringRes
val MissionReward.messageRes: Int
    get() = when (this) {
        MissionReward.WIDE_CIRCLE -> R.string.reward_wide
        MissionReward.TEAM_WIDE_CIRCLE -> R.string.reward_team_wide
        MissionReward.SCAN -> R.string.reward_scan
        MissionReward.RADAR -> R.string.reward_radar
        MissionReward.COMPASS -> R.string.reward_compass
        MissionReward.EXIT -> R.string.reward_exit
        MissionReward.SPOT -> R.string.reward_spot
    }

@get:StringRes
val ItemError.missionRes: Int
    get() = if (this == ItemError.UNAVAILABLE) R.string.mission_unavailable else messageRes

@get:StringRes
val DefuseGame.Wire.nameRes: Int
    get() = when (this) {
        DefuseGame.Wire.RED -> R.string.wire_red
        DefuseGame.Wire.BLUE -> R.string.wire_blue
        DefuseGame.Wire.YELLOW -> R.string.wire_yellow
        DefuseGame.Wire.GREEN -> R.string.wire_green
        DefuseGame.Wire.WHITE -> R.string.wire_white
    }

@get:ColorRes
val DefuseGame.Wire.colorRes: Int
    get() = when (this) {
        DefuseGame.Wire.RED -> R.color.wire_red
        DefuseGame.Wire.BLUE -> R.color.wire_blue
        DefuseGame.Wire.YELLOW -> R.color.wire_yellow
        DefuseGame.Wire.GREEN -> R.color.wire_green
        DefuseGame.Wire.WHITE -> R.color.text_primary
    }

/** La notice, une consigne par ligne. */
fun Context.describe(rules: List<DefuseGame.Rule>): String = rules.joinToString("\n") { rule ->
    val cut = rule.cut + 1
    when (val condition = rule.condition) {
        null -> getString(R.string.defuse_otherwise, cut)
        is Condition.Missing -> getString(R.string.defuse_missing, getString(condition.wire.nameRes), cut)
        is Condition.Several -> getString(R.string.defuse_several, getString(condition.wire.nameRes), cut)
        is Condition.StartsWith -> getString(R.string.defuse_first, getString(condition.wire.nameRes), cut)
        is Condition.EndsWith -> getString(R.string.defuse_last, getString(condition.wire.nameRes), cut)
    }
}
