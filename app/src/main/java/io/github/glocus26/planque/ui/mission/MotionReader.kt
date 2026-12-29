package io.github.glocus26.planque.ui.mission

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.glocus26.planque.domain.facing
import kotlin.math.sqrt

/**
 * Les mouvements du téléphone, pour les mini-jeux qui se jouent avec lui. Les capteurs ne tournent que pendant
 * un de ces jeux, écran visible ; les vues lisent la dernière mesure à chaque image.
 */
class MotionReader(private val context: Context) : SensorEventListener, DefaultLifecycleObserver {

    enum class Need { MOTION, HEADING }

    /** Pente vers la droite et vers le bas de l'écran, de -1 à 1. */
    var right = 0f
        private set
    var down = 0f
        private set

    /** Force de la secousse, en g. */
    var shake = 0f
        private set

    /** null tant que la boussole n'a rien dit. */
    var heading: Float? = null
        private set

    var need: Need? = null
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    private val sensors = context.getSystemService<SensorManager>()
    private var visible = false
    private val gravity = FloatArray(3)
    private val rotation = FloatArray(9)

    override fun onStart(owner: LifecycleOwner) {
        visible = true
        update()
    }

    override fun onStop(owner: LifecycleOwner) {
        visible = false
        update()
    }

    private fun update() {
        sensors?.unregisterListener(this)
        gravity.fill(0f)
        shake = 0f
        heading = null
        val type = when (need.takeIf { visible }) {
            Need.MOTION -> Sensor.TYPE_ACCELEROMETER
            Need.HEADING -> Sensor.TYPE_ROTATION_VECTOR
            null -> return
        }
        sensors?.getDefaultSensor(type)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val turned = ContextCompat.getDisplayOrDefault(context).rotation
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotation, event.values)
            facing(rotation, turned)?.let { heading = it }
            return
        }
        val first = gravity.all { it == 0f }
        var moved = 0f
        for (axis in gravity.indices) {
            gravity[axis] = if (first) event.values[axis] else gravity[axis] + (event.values[axis] - gravity[axis]) * STEADY
            moved += (event.values[axis] - gravity[axis]).let { it * it }
        }
        shake += (sqrt(moved) / SensorManager.GRAVITY_EARTH - shake) * SMOOTH
        val x = gravity[0] / SensorManager.GRAVITY_EARTH
        val y = gravity[1] / SensorManager.GRAVITY_EARTH
        // Du téléphone vers l'écran, qui peut être tourné.
        val (across, up) = when (turned) {
            Surface.ROTATION_90 -> y to -x
            Surface.ROTATION_180 -> -x to -y
            Surface.ROTATION_270 -> -y to x
            else -> x to y
        }
        right = -across.coerceIn(-1f, 1f)
        down = up.coerceIn(-1f, 1f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        /** Assez lent pour ignorer la main qui tremble, assez vif pour suivre un geste. */
        const val STEADY = 0.2f
        const val SMOOTH = 0.15f
    }
}
