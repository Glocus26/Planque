package io.github.glocus26.planque.ui.common

import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.GameError

@get:StringRes
val GameError.messageRes: Int
    get() = when (this) {
        GameError.OFFLINE -> R.string.error_offline
        GameError.SERVER -> R.string.error_server
        GameError.NO_SERVER -> R.string.error_no_server
        GameError.GAME_NOT_FOUND -> R.string.error_game_not_found
        GameError.TOO_MANY_ATTEMPTS -> R.string.error_too_many_attempts
        GameError.GAME_FULL -> R.string.error_game_full
        GameError.NOT_IN_GAME -> R.string.error_not_in_game
        GameError.NOT_HOST -> R.string.error_not_host
        GameError.ALREADY_STARTED -> R.string.error_already_started
        GameError.ZONE_MISSING -> R.string.error_zone_missing
        GameError.TEAM_MISSING -> R.string.error_team_missing
        GameError.ROLES_MISSING -> R.string.error_roles_missing
        GameError.TOO_FEW_PLAYERS -> R.string.error_too_few_players
        GameError.NOT_FUGITIVE -> R.string.error_not_fugitive
        GameError.PLACES_MISSING -> R.string.error_places_missing
    }
