package io.github.glocus26.planque.ui.plus

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.content.getSystemService

/** Ce que la main sent pendant le paiement et le déblocage. */
class PlusHaptics(context: Context) {

    private val vibrator = context.getSystemService<Vibrator>()

    /** De plus en plus fort pendant [millis]. Sans réglage de force, des coups de plus en plus longs. */
    fun rise(millis: Long) {
        val step = millis / STEPS
        val effect = if (vibrator?.hasAmplitudeControl() == true) {
            VibrationEffect.createWaveform(LongArray(STEPS) { step }, IntArray(STEPS) { 8 + it * it }, -1)
        } else {
            val beats = LongArray(STEPS * 2) { index ->
                val on = step * (index / 2 + 1) / (STEPS * 2)
                if (index % 2 == 0) step - on else on
            }
            VibrationEffect.createWaveform(beats, -1)
        }
        vibrator?.vibrate(effect)
    }

    fun stop() = vibrator?.cancel()

    fun accepted() = play(0, 40, 70, 160)

    fun tick() = play(0, 25)

    private fun play(vararg timings: Long) {
        vibrator?.vibrate(VibrationEffect.createWaveform(timings, -1))
    }

    private companion object {
        const val STEPS = 14
    }
}
