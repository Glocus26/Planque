package io.github.glocus26.planque.ui.lobby

import android.content.Context
import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.GameMode
import io.github.glocus26.planque.domain.GameSettings

@get:StringRes
val GameMode.nameRes: Int
    get() = when (this) {
        GameMode.CLASSIC -> R.string.mode_classic
        GameMode.INFECTED -> R.string.mode_infected
        GameMode.HIDDEN -> R.string.mode_hidden
    }

/** Ce qui le distingue des autres, en une phrase. */
@get:StringRes
val GameMode.detailRes: Int
    get() = when (this) {
        GameMode.CLASSIC -> R.string.mode_classic_detail
        GameMode.INFECTED -> R.string.mode_infected_detail
        GameMode.HIDDEN -> R.string.mode_hidden_detail
    }

/** Les réglages en pastilles. */
fun Context.facts(settings: GameSettings): List<String> = getString(
    R.string.setup_facts,
    settings.durationMinutes,
    settings.headStartMinutes,
    settings.revealMinutes,
    settings.itemCount,
    settings.missionCount,
).split('|')
