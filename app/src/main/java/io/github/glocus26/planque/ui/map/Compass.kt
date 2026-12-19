package io.github.glocus26.planque.ui.map

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.facing
import io.github.glocus26.planque.domain.turnBetween
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Direction du regard, en degrés depuis le nord magnétique. Muet sur un téléphone sans boussole.
 * Les capteurs s'arrêtent avec la collecte, et un téléphone immobile n'émet rien : la carte ne se redessine pas.
 */
fun Context.facings(): Flow<Float> = callbackFlow {
    val sensors = getSystemService<SensorManager>()
    val listener = object : SensorEventListener {
        private val rotation = FloatArray(9)

        override fun onSensorChanged(event: SensorEvent) {
            SensorManager.getRotationMatrixFromVector(rotation, event.values)
            facing(rotation, ContextCompat.getDisplayOrDefault(this@facings).rotation)?.let { trySend(it) }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }
    sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
        sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
    }
    awaitClose { sensors?.unregisterListener(listener) }
}.distinctUntilChanged { old, new -> turnBetween(old, new) < MIN_TURN }

/** Écart entre le nord de la boussole et celui de la carte : 1 ou 2° en France, près de 20° ailleurs. */
fun declinationAt(point: GeoPoint): Float =
    GeomagneticField(point.latitude.toFloat(), point.longitude.toFloat(), 0f, System.currentTimeMillis()).declination

private const val MIN_TURN = 4f
