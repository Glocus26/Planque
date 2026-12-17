package io.github.glocus26.planque.ui.nickname

import android.content.Context
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.Nickname

fun Context.describe(problem: NicknameUiState.Problem): String = when (problem) {
    NicknameUiState.Problem.TOO_SHORT -> getString(R.string.nickname_error_short, Nickname.MIN_LENGTH)
    NicknameUiState.Problem.TOO_LONG -> getString(R.string.nickname_error_long, Nickname.MAX_LENGTH)
    NicknameUiState.Problem.INVALID_CHARACTER -> getString(R.string.nickname_error_character)
    NicknameUiState.Problem.ACCESS_MISSING -> getString(R.string.nickname_error_access)
    NicknameUiState.Problem.SAVE_FAILED -> getString(R.string.error_save)
}
