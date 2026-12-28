package io.github.efrul.ozersheli.platform

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Where the phone points, in degrees from the magnetic north, clockwise. */
data class Heading(
    val degrees: Double,
    /** Whether the phone trusts its own compass: near metal it does not, until it is waved in a figure of eight. */
    val sure: Boolean,
)

/** The phone's compass, or a fake in tests. Null when the phone has none. */
fun interface Compass {
    suspend fun heading(): Heading?

    companion object {
        /**
         * Where the phone points by [matrix], the nine numbers of `SensorManager.getRotationMatrixFromVector`: the way of
         * its top edge when it lies flat, of its back when it is held up, and in between of both, which are one way then.
         */
        fun degrees(matrix: FloatArray): Double {
            val east = (matrix[1] - matrix[2]).toDouble()
            val north = (matrix[4] - matrix[5]).toDouble()
            return (Math.toDegrees(atan2(east, north)) + 360) % 360
        }
    }
}

/** From the sensors, with no permission and no network. It listens for a moment only, when it is asked. */
class SensorCompass(private val context: Context) : Compass {
    override suspend fun heading(): Heading? {
        val sensors = context.getSystemService(SensorManager::class.java) ?: return null
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return null
        val answer = CompletableDeferred<Heading>()
        val listener = object : SensorEventListener {
            private var count = 0
            private var east = 0.0
            private var north = 0.0
            private val matrix = FloatArray(9)

            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val radians = Math.toRadians(Compass.degrees(matrix))
                if (++count <= SKIPPED) return
                // As directions and not as numbers: the middle of 359 and 1 is 0.
                east += sin(radians)
                north += cos(radians)
                if (count == SKIPPED + SAMPLES) {
                    val degrees = (Math.toDegrees(atan2(east, north)) + 360) % 360
                    answer.complete(Heading(degrees, event.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM))
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        return try {
            if (!sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)) return null
            withTimeoutOrNull(WAIT_MS) { answer.await() }
        } finally {
            sensors.unregisterListener(listener)
        }
    }

    private companion object {
        /** The first readings are of a sensor that is still waking up. */
        const val SKIPPED = 10
        const val SAMPLES = 20
        const val WAIT_MS = 3_000L
    }
}
