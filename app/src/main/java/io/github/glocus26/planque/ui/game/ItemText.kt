package io.github.glocus26.planque.ui.game

import android.content.Context
import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.ItemError
import io.github.glocus26.planque.domain.ItemKind
import io.github.glocus26.planque.domain.ItemsState.News
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Timeline.Stage
import io.github.glocus26.planque.ui.agent.powerText

@get:StringRes
val ItemKind.nameRes: Int
    get() = when (this) {
        ItemKind.TALKIE -> R.string.item_talkie
        ItemKind.RADAR -> R.string.item_radar
        ItemKind.COMPASS -> R.string.item_compass
        ItemKind.JAMMER -> R.string.item_jammer
        ItemKind.BEACON -> R.string.item_beacon
        ItemKind.CAMERA -> R.string.item_camera
        ItemKind.WANTED -> R.string.item_wanted
    }

@get:StringRes
val ItemKind.effectRes: Int
    get() = when (this) {
        ItemKind.TALKIE -> R.string.item_talkie_effect
        ItemKind.RADAR -> R.string.item_radar_effect
        ItemKind.COMPASS -> R.string.item_compass_effect
        ItemKind.JAMMER -> R.string.item_jammer_effect
        ItemKind.BEACON -> R.string.item_beacon_effect
        ItemKind.CAMERA -> R.string.item_camera_effect
        ItemKind.WANTED -> R.string.item_wanted_effect
    }

@get:StringRes
val ItemError.messageRes: Int
    get() = when (this) {
        ItemError.NETWORK -> R.string.item_error_network
        ItemError.NO_POSITION -> R.string.item_error_no_position
        ItemError.NO_REVEAL_LEFT -> R.string.item_error_no_reveal
        ItemError.ALREADY_ACTIVE -> R.string.item_error_active
        ItemError.UNAVAILABLE -> R.string.item_error_unavailable
        ItemError.NOT_READY -> R.string.power_error_not_ready
        ItemError.POWER_UNAVAILABLE -> R.string.power_error_unavailable
        ItemError.NO_TRAP -> R.string.power_error_no_trap
        ItemError.RETREAT -> R.string.power_retreat
        ItemError.NO_CONTACT -> R.string.capture_no_contact
        ItemError.WRONG_CODE -> R.string.capture_wrong_code
    }

fun Context.describe(news: News, role: Role): String = when (news) {
    is News.Picked -> getString(R.string.news_picked, getString(news.kind.nameRes), getString(news.kind.effectRes))
    is News.Gone -> getString(R.string.news_gone, getString(news.kind.nameRes))
    is News.Activated -> getString(
        when (news.kind) {
            ItemKind.JAMMER -> R.string.news_jammer_active
            ItemKind.WANTED -> R.string.news_wanted_active
            else -> R.string.news_beacon_active
        },
    )
    is News.Searching -> getString(R.string.news_searching, getString(news.kind.nameRes))
    is News.NothingFound -> getString(
        when (news.kind) {
            ItemKind.RADAR -> R.string.news_radar_nothing
            ItemKind.CAMERA -> R.string.news_camera_nothing
            else -> R.string.news_compass_nothing
        },
    )
    is News.Spotted -> resources.getQuantityString(R.plurals.news_spotted, news.count, news.count)
    is News.PublicMission -> getString(if (news.ours) R.string.news_mission_ours else R.string.news_mission_theirs)
    News.SearchingContact -> getString(R.string.news_contact_searching)
    News.NoContact -> getString(R.string.news_no_contact)
    is News.PowerUsed -> getString(R.string.news_power_used, getString(news.agent.powerText(role, news.ultimate).name))
    News.Watched -> getString(R.string.news_camera_found)
    News.DecoyFound -> getString(R.string.news_decoy_found)
    News.AlarmRinging -> getString(R.string.news_alarm)
    is News.StageReached -> getString(
        when (news.stage) {
            Stage.MISSIONS -> R.string.news_missions
            Stage.ZONES -> if (role == Role.HUNTER) R.string.news_zones_hunter else R.string.news_zones_fugitive
            Stage.ZONES_OPEN -> R.string.news_zones_open
            Stage.LAST_ZONE -> R.string.news_last_zone
        },
    )
    News.SeenByOpponents -> getString(if (role == Role.HUNTER) R.string.news_seen_by_fugitives else R.string.news_seen_by_hunters)
    is News.Heading -> getString(R.string.news_heading, resources.getStringArray(R.array.directions)[directionOf(news.bearing)])
}

/** Rang parmi les huit directions, depuis le nord. */
fun directionOf(bearing: Int): Int = Math.floorMod(bearing + 22, 360) / 45
