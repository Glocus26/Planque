package io.github.glocus26.planque.ui.agent

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.Agent
import io.github.glocus26.planque.domain.Role

@get:StringRes
val Agent.nameRes: Int
    get() = when (this) {
        Agent.PHANTOM -> R.string.agent_phantom
        Agent.WATCHER -> R.string.agent_watcher
        Agent.SCOUT -> R.string.agent_scout
        Agent.RABBIT -> R.string.agent_rabbit
        Agent.BOMBER -> R.string.agent_bomber
        Agent.PRANK -> R.string.agent_prank
    }

@get:DrawableRes
val Agent.iconRes: Int
    get() = when (this) {
        Agent.PHANTOM -> R.drawable.ic_ghost
        Agent.WATCHER -> R.drawable.ic_camera
        Agent.SCOUT -> R.drawable.ic_binoculars
        Agent.RABBIT -> R.drawable.ic_rabbit
        Agent.BOMBER -> R.drawable.ic_bomb
        Agent.PRANK -> R.drawable.ic_mask
    }

@get:ColorRes
val Agent.colorRes: Int
    get() = when (this) {
        Agent.PHANTOM -> R.color.agent_phantom
        Agent.WATCHER -> R.color.agent_watcher
        Agent.SCOUT -> R.color.agent_scout
        Agent.RABBIT -> R.color.agent_rabbit
        Agent.BOMBER -> R.color.agent_bomber
        Agent.PRANK -> R.color.agent_prank
    }

@get:StringRes
val Agent.styleRes: Int
    get() = when (this) {
        Agent.PHANTOM -> R.string.agent_phantom_style
        Agent.WATCHER -> R.string.agent_watcher_style
        Agent.SCOUT -> R.string.agent_scout_style
        Agent.RABBIT -> R.string.agent_rabbit_style
        Agent.BOMBER -> R.string.agent_bomber_style
        Agent.PRANK -> R.string.agent_prank_style
    }

/** [facts] : durées et distances, séparées par des barres. */
data class PowerText(
    @param:StringRes val name: Int,
    @param:StringRes val effect: Int,
    @param:StringRes val facts: Int,
)

fun Agent.powerText(role: Role, ultimate: Boolean): PowerText = when (role) {
    Role.FUGITIVE -> if (ultimate) fugitiveUltimate else fugitiveAbility
    Role.HUNTER -> if (ultimate) hunterUltimate else hunterAbility
}

private val Agent.fugitiveAbility: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_blur, R.string.power_blur_effect, R.string.power_blur_facts)
        Agent.WATCHER -> PowerText(R.string.power_alarm, R.string.power_alarm_effect, R.string.power_alarm_facts)
        Agent.SCOUT -> PowerText(R.string.power_spyglass, R.string.power_spyglass_effect, R.string.power_spyglass_facts)
        Agent.RABBIT -> PowerText(R.string.power_bait, R.string.power_bait_effect, R.string.power_bait_facts)
        Agent.BOMBER -> PowerText(R.string.power_wire, R.string.power_wire_effect, R.string.power_wire_facts)
        Agent.PRANK -> PowerText(R.string.power_echo, R.string.power_echo_effect, R.string.power_echo_facts)
    }

private val Agent.fugitiveUltimate: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_silence, R.string.power_silence_effect, R.string.power_silence_facts)
        Agent.WATCHER -> PowerText(R.string.power_hacked, R.string.power_hacked_effect, R.string.power_hacked_facts)
        Agent.SCOUT -> PowerText(R.string.power_offline, R.string.power_offline_effect, R.string.power_offline_facts)
        Agent.RABBIT -> PowerText(R.string.power_show, R.string.power_show_effect, R.string.power_show_facts)
        Agent.BOMBER -> PowerText(R.string.power_chain, R.string.power_chain_effect, R.string.power_chain_facts)
        Agent.PRANK -> PowerText(R.string.power_hack, R.string.power_hack_effect, R.string.power_hack_facts)
    }

private val Agent.hunterAbility: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_lock, R.string.power_lock_effect, R.string.power_lock_facts)
        Agent.WATCHER -> PowerText(R.string.power_camera, R.string.power_camera_effect, R.string.power_camera_facts)
        Agent.SCOUT -> PowerText(R.string.power_drone, R.string.power_drone_effect, R.string.power_drone_facts)
        Agent.RABBIT -> PowerText(R.string.power_sprint, R.string.power_sprint_effect, R.string.power_sprint_facts)
        Agent.BOMBER -> PowerText(R.string.power_cordon, R.string.power_cordon_effect, R.string.power_cordon_facts)
        Agent.PRANK -> PowerText(R.string.power_scarecrow, R.string.power_scarecrow_effect, R.string.power_scarecrow_facts)
    }

private val Agent.hunterUltimate: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_radar, R.string.power_radar_effect, R.string.power_radar_facts)
        Agent.WATCHER -> PowerText(R.string.power_confine, R.string.power_confine_effect, R.string.power_confine_facts)
        Agent.SCOUT -> PowerText(R.string.power_trail, R.string.power_trail_effect, R.string.power_trail_facts)
        Agent.RABBIT -> PowerText(R.string.power_drive, R.string.power_drive_effect, R.string.power_drive_facts)
        Agent.BOMBER -> PowerText(R.string.power_chain, R.string.power_chain_hunter_effect, R.string.power_chain_hunter_facts)
        Agent.PRANK -> PowerText(R.string.power_hack, R.string.power_hack_effect, R.string.power_hack_facts)
    }
