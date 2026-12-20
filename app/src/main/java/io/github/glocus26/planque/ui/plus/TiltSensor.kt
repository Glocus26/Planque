package io.github.glocus26.planque.ui.plus

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.getSystemService
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.abs

/**
 * Inclinaison du téléphone par rapport à sa tenue au départ, de -1 à 1 sur chaque axe. N'écoute que
 * si l'écran est visible et si [wanted] le demande. Sans capteur, la carte reste simplement immobile.
 */
class TiltSensor(
    context: Context,
    private val onTilt: (sideways: Float, forward: Float) -> Unit,
) : SensorEventListener, DefaultLifecycleObserver {

    private val sensors = context.getSystemService<SensorManager>()
    private val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var visible = false
    private var listening = false
    private var start: Float? = null
    private var sideways = 0f
    private var forward = 0f
    private var shownSideways = 0f
    private var shownForward = 0f

    var wanted = false
        set(value) {
            field = value
            update()
        }

    override fun onStart(owner: LifecycleOwner) {
        visible = true
        update()
    }

    override fun onStop(owner: LifecycleOwner) {
        visible = false
        update()
    }

    private fun update() {
        val listen = visible && wanted && sensor != null
        if (listen == listening) return
        listening = listen
        if (listen) {
            start = null
            sensors?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            sensors?.unregisterListener(this)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val upright = event.values[1] / SensorManager.GRAVITY_EARTH
        val level = start ?: upright.also { start = it }
        // Lissé : la main tremble toujours un peu.
        sideways += (event.values[0] / SensorManager.GRAVITY_EARTH - sideways) * SMOOTHING
        forward += (upright - level - forward) * SMOOTHING
        // Téléphone posé : rien à redessiner.
        if (abs(sideways - shownSideways) < STEP && abs(forward - shownForward) < STEP) return
        shownSideways = sideways
        shownForward = forward
        onTilt(sideways.coerceIn(-1f, 1f), forward.coerceIn(-1f, 1f))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val SMOOTHING = 0.15f
        const val STEP = 0.006f
    }
}
