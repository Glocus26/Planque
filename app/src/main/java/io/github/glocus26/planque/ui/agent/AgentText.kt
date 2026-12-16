package io.github.glocus26.planque.ui.agent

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
    }

@get:StringRes
val Agent.styleRes: Int
    get() = when (this) {
        Agent.PHANTOM -> R.string.agent_phantom_style
        Agent.WATCHER -> R.string.agent_watcher_style
        Agent.SCOUT -> R.string.agent_scout_style
        Agent.RABBIT -> R.string.agent_rabbit_style
    }

data class PowerText(@param:StringRes val name: Int, @param:StringRes val effect: Int)

fun Agent.powerText(role: Role, ultimate: Boolean): PowerText = when (role) {
    Role.FUGITIVE -> if (ultimate) fugitiveUltimate else fugitiveAbility
    Role.HUNTER -> if (ultimate) hunterUltimate else hunterAbility
}

private val Agent.fugitiveAbility: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_blur, R.string.power_blur_effect)
        Agent.WATCHER -> PowerText(R.string.power_alarm, R.string.power_alarm_effect)
        Agent.SCOUT -> PowerText(R.string.power_spyglass, R.string.power_spyglass_effect)
        Agent.RABBIT -> PowerText(R.string.power_bait, R.string.power_bait_effect)
    }

private val Agent.fugitiveUltimate: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_silence, R.string.power_silence_effect)
        Agent.WATCHER -> PowerText(R.string.power_hacked, R.string.power_hacked_effect)
        Agent.SCOUT -> PowerText(R.string.power_offline, R.string.power_offline_effect)
        Agent.RABBIT -> PowerText(R.string.power_show, R.string.power_show_effect)
    }

private val Agent.hunterAbility: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_lock, R.string.power_lock_effect)
        Agent.WATCHER -> PowerText(R.string.power_camera, R.string.power_camera_effect)
        Agent.SCOUT -> PowerText(R.string.power_drone, R.string.power_drone_effect)
        Agent.RABBIT -> PowerText(R.string.power_sprint, R.string.power_sprint_effect)
    }

private val Agent.hunterUltimate: PowerText
    get() = when (this) {
        Agent.PHANTOM -> PowerText(R.string.power_radar, R.string.power_radar_effect)
        Agent.WATCHER -> PowerText(R.string.power_confine, R.string.power_confine_effect)
        Agent.SCOUT -> PowerText(R.string.power_trail, R.string.power_trail_effect)
        Agent.RABBIT -> PowerText(R.string.power_drive, R.string.power_drive_effect)
    }
