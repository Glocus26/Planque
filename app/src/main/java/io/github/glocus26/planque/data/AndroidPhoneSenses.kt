package io.github.glocus26.planque.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Vibrator
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.glocus26.planque.domain.PhoneSenses
import javax.inject.Inject

class AndroidPhoneSenses @Inject constructor(@ApplicationContext context: Context) : PhoneSenses {

    private val sensors = context.getSystemService<SensorManager>()
    override val motion = has(Sensor.TYPE_ACCELEROMETER)
    override val heading = has(Sensor.TYPE_ROTATION_VECTOR)
    override val vibration = context.getSystemService<Vibrator>()?.hasVibrator() == true

    private fun has(sensor: Int): Boolean = sensors?.getDefaultSensor(sensor) != null
}
