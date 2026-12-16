package io.github.glocus26.planque.ui.mission

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.AlibiGame
import io.github.glocus26.planque.domain.CheckpointGame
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
        Mission.Kind.PATROL -> R.string.mission_patrol
        Mission.Kind.SPECIAL -> R.string.mission_special
    }

/** Ce que la mission rapporte au camp du joueur. */
@StringRes
fun Mission.Kind.purposeRes(hunter: Boolean): Int = when (this) {
    Mission.Kind.QUIET -> R.string.mission_quiet_purpose
    Mission.Kind.PUBLIC -> if (hunter) R.string.mission_public_hunter else R.string.mission_public_fugitive
    Mission.Kind.RELAY -> R.string.mission_relay_purpose
    Mission.Kind.VAULT, Mission.Kind.SPECIAL ->
        if (hunter) R.string.mission_vault_hunter else R.string.mission_vault_fugitive
    Mission.Kind.PATROL -> R.string.mission_patrol_purpose
}

@get:StringRes
val Mission.Challenge.rulesRes: Int
    get() = when (this) {
        Mission.Challenge.SYNC -> R.string.mission_sync_rules
        Mission.Challenge.SEQUENCE -> R.string.mission_sequence_rules
        Mission.Challenge.SIGNAL -> R.string.mission_signal_rules
        Mission.Challenge.DEFUSE -> R.string.mission_defuse_rules
        Mission.Challenge.SAFE -> R.string.mission_safe_rules
        Mission.Challenge.ALIBI -> R.string.mission_alibi_rules
        Mission.Challenge.CHECKPOINT -> R.string.mission_checkpoint_rules
        Mission.Challenge.QUESTION -> R.string.mission_question_rules
    }

@get:StringRes
val Mission.Challenge.lostRes: Int
    get() = when (this) {
        Mission.Challenge.ALIBI -> R.string.mission_alibi_lost
        Mission.Challenge.QUESTION -> R.string.mission_question_lost
        else -> R.string.mission_lost
    }

@get:StringRes
val AlibiGame.Topic.nameRes: Int
    get() = when (this) {
        AlibiGame.Topic.NAME -> R.string.alibi_name
        AlibiGame.Topic.JOB -> R.string.alibi_job
        AlibiGame.Topic.HOME -> R.string.alibi_home
        AlibiGame.Topic.ERRAND -> R.string.alibi_errand
        AlibiGame.Topic.DRINK -> R.string.alibi_drink
        AlibiGame.Topic.PET -> R.string.alibi_pet
    }

@get:StringRes
val AlibiGame.Topic.questionRes: Int
    get() = when (this) {
        AlibiGame.Topic.NAME -> R.string.alibi_name_question
        AlibiGame.Topic.JOB -> R.string.alibi_job_question
        AlibiGame.Topic.HOME -> R.string.alibi_home_question
        AlibiGame.Topic.ERRAND -> R.string.alibi_errand_question
        AlibiGame.Topic.DRINK -> R.string.alibi_drink_question
        AlibiGame.Topic.PET -> R.string.alibi_pet_question
    }

/** [AlibiGame.VARIANTS] textes par sujet. */
@get:ArrayRes
val AlibiGame.Topic.variantsRes: Int
    get() = when (this) {
        AlibiGame.Topic.NAME -> R.array.alibi_names
        AlibiGame.Topic.JOB -> R.array.alibi_jobs
        AlibiGame.Topic.HOME -> R.array.alibi_homes
        AlibiGame.Topic.ERRAND -> R.array.alibi_errands
        AlibiGame.Topic.DRINK -> R.array.alibi_drinks
        AlibiGame.Topic.PET -> R.array.alibi_pets
    }

@get:StringRes
private val CheckpointGame.Coat.nameRes: Int
    get() = when (this) {
        CheckpointGame.Coat.RED -> R.string.coat_red
        CheckpointGame.Coat.BLUE -> R.string.coat_blue
        CheckpointGame.Coat.BLACK -> R.string.coat_black
        CheckpointGame.Coat.YELLOW -> R.string.coat_yellow
    }

/** Les consignes, une par ligne. */
fun Context.describeCheckpoint(rules: List<CheckpointGame.Rule>): String = rules.joinToString("\n") { rule ->
    when (rule) {
        CheckpointGame.Rule.Papers -> getString(R.string.checkpoint_rule_papers)
        CheckpointGame.Rule.Bag -> getString(R.string.checkpoint_rule_bag)
        CheckpointGame.Rule.Hat -> getString(R.string.checkpoint_rule_hat)
        is CheckpointGame.Rule.Wearing -> getString(R.string.checkpoint_rule_coat, getString(rule.coat.nameRes))
    }
}

fun Context.describe(subject: CheckpointGame.Subject): String = listOf(
    getString(R.string.checkpoint_coat, getString(subject.coat.nameRes)),
    getString(if (subject.bag) R.string.checkpoint_bag else R.string.checkpoint_no_bag),
    getString(if (subject.hat) R.string.checkpoint_hat else R.string.checkpoint_no_hat),
    getString(if (subject.papers) R.string.checkpoint_papers else R.string.checkpoint_no_papers),
).joinToString("\n")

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
