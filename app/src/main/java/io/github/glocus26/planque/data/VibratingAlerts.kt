package io.github.glocus26.planque.data

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import io.github.glocus26.planque.domain.GameAlerts

/** Un rythme par événement, reconnaissable dans la poche. */
class VibratingAlerts @Inject constructor(@param:ApplicationContext private val context: Context) : GameAlerts {

    override fun huntersReleased() = vibrate(0, 600)
    override fun revealed() = vibrate(0, 200, 150, 200)
    override fun leftZone() = vibrate(0, 120, 80, 120, 80, 120, 80, 120)
    override fun itemPicked() = vibrate(0, 80, 60, 80)
    override fun missionNearby() = vibrate(0, 60)
    override fun locationLost() = leftZone()
    override fun stageReached() = vibrate(0, 150, 100, 60)
    override fun contact() = vibrate(0, 100, 60, 100, 60, 400)
    override fun alarm() = vibrate(0, 80, 80, 80, 80, 80, 80, 400)
    override fun spotted() = vibrate(0, 300, 100, 300)
    override fun captured() = vibrate(0, 1000)
    override fun gameOver() = vibrate(0, 500, 200, 500, 200, 800)

    private fun vibrate(vararg timings: Long) {
        val vibrator = context.getSystemService<Vibrator>() ?: return
        val effect = VibrationEffect.createWaveform(timings, -1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Sans cet usage, Android ignore les vibrations d'une app en arrière-plan.
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, ALARM)
        }
    }

    private companion object {
        val ALARM: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .build()
    }
}
