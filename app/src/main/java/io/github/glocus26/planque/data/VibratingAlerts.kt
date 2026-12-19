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
import io.github.glocus26.planque.data.AlertSounds.Companion.ATTENTION
import io.github.glocus26.planque.data.AlertSounds.Companion.DANGER
import io.github.glocus26.planque.data.AlertSounds.Companion.INFO
import io.github.glocus26.planque.domain.GameAlerts

/** Un rythme par événement, reconnaissable dans la poche. */
class VibratingAlerts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val sounds: AlertSounds,
) : GameAlerts {

    override fun huntersReleased() = alert(ATTENTION, 0, 600)
    override fun revealed() = alert(ATTENTION, 0, 200, 150, 200)
    override fun leftZone() = alert(DANGER, 0, 120, 80, 120, 80, 120, 80, 120)
    override fun itemPicked() = alert(INFO, 0, 80, 60, 80)
    override fun missionNearby() = alert(INFO, 0, 60)
    override fun locationLost() = leftZone()
    override fun stageReached() = alert(INFO, 0, 150, 100, 60)
    override fun pactOffered() = alert(ATTENTION, 0, 60, 60, 60, 60, 60, 200, 500)
    override fun contact() = alert(DANGER, 0, 100, 60, 100, 60, 400)

    /** De loin la plus longue : elle doit arrêter quelqu'un qui court, téléphone en poche. */
    override fun mustWalk() = alert(DANGER, 0, 1000, 250, 1000, 250, 1000, 250, 1000)
    override fun alarm() = alert(DANGER, 0, 80, 80, 80, 80, 80, 80, 400)
    override fun spotted() = alert(DANGER, 0, 300, 100, 300)
    override fun captured() = alert(ATTENTION, 0, 1000)
    override fun gameOver() = alert(ATTENTION, 0, 500, 200, 500, 200, 800)

    override fun paused() = alert(DANGER, 0, 800, 200, 800)
    override fun resumed() = huntersReleased()

    private fun alert(sound: Int, vararg timings: Long) {
        vibrate(*timings)
        sounds.play(sound)
    }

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
