package io.github.efrul.ozersheli.platform

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs

/** Which way the phone faces: in degrees from the north, clockwise. */
fun interface HeadingSource {
    /** The heading now, 0 until 360, or null when the phone has no compass or it did not answer. */
    suspend fun current(): Float?
}

/**
 * The heading from the phone's rotation sensor, which joins the compass to the other ones. A phone that lies flat faces
 * where its top points, and one that is held up faces where its back looks, as whoever holds it does.
 */
class PhoneHeading(private val context: Context) : HeadingSource {
    override suspend fun current(): Float? {
        val manager = context.getSystemService(SensorManager::class.java) ?: return null
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return null
        return withTimeoutOrNull(WAIT_MS) {
            suspendCancellableCoroutine { waiting ->
                val listener = object : SensorEventListener {
                    private var seen = 0

                    override fun onSensorChanged(event: SensorEvent) {
                        // The first ones are from before the sensor settled.
                        if (++seen < SETTLED || !waiting.isActive) return
                        manager.unregisterListener(this)
                        waiting.resume(headingOf(event.values))
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                waiting.invokeOnCancellation { manager.unregisterListener(listener) }
                if (!manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) && waiting.isActive) {
                    waiting.resume(null)
                }
            }
        }
    }

    companion object {
        private const val WAIT_MS = 3_000L
        private const val SETTLED = 4

        /** Below this much of its face toward the sky, the phone is held up. */
        private const val FLAT = 0.7f

        /** The heading of a rotation vector ([SensorEvent.values]). */
        fun headingOf(vector: FloatArray): Float {
            val rotation = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(rotation, vector)
            val held = if (abs(rotation[8]) >= FLAT) {
                rotation
            } else {
                FloatArray(9).also {
                    SensorManager.remapCoordinateSystem(rotation, SensorManager.AXIS_X, SensorManager.AXIS_Z, it)
                }
            }
            val turned = Math.toDegrees(SensorManager.getOrientation(held, FloatArray(3))[0].toDouble()).toFloat()
            return (turned + 360) % 360
        }
    }
}
