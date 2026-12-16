package io.github.glocus26.planque.ui.lobby

import androidx.annotation.StringRes
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.GameMode

@get:StringRes
val GameMode.nameRes: Int
    get() = when (this) {
        GameMode.CLASSIC -> R.string.mode_classic
        GameMode.INFECTED -> R.string.mode_infected
        GameMode.HIDDEN -> R.string.mode_hidden
    }
