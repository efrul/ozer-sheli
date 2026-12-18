package io.github.efrul.ozersheli.platform

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors

/** A position, and how old and how precise it is. */
data class Fix(val latitude: Double, val longitude: Double, val accuracyMeters: Float?, val ageMillis: Long)

/** Why there is no position. */
enum class NoFix { PERMISSION, OFF, TIMEOUT }

/** Where `location.here` gets the position from: the phone, or a fake in tests. */
interface PositionSource {
    /** A position now, or why there is none. */
    suspend fun current(): Result

    sealed interface Result {
        data class Found(val fix: Fix) : Result

        data class Missing(val why: NoFix) : Result
    }
}

/**
 * The phone's position from GPS, which works without internet, or from the network provider when only approximate
 * location is allowed. A position from the last [FRESH_MS] is used at once; otherwise a new one is awaited for up to
 * [WAIT_MS], and failing that the last known one, however old, says where the phone was.
 */
class LocationReader(private val context: Context) : PositionSource {
    private val manager get() = context.getSystemService(LocationManager::class.java)

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    // Each call checks the permission first; lint cannot follow that through granted().
    @SuppressLint("MissingPermission")
    override suspend fun current(): PositionSource.Result {
        val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            return PositionSource.Result.Missing(NoFix.PERMISSION)
        }
        val manager = manager ?: return PositionSource.Result.Missing(NoFix.OFF)
        if (!LocationManagerCompat.isLocationEnabled(manager)) return PositionSource.Result.Missing(NoFix.OFF)
        val providers = buildList {
            if (fine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        val last = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
        if (last != null && ageMillis(last) <= FRESH_MS) return PositionSource.Result.Found(last.toFix())
        val provider = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER }
        val fresh = provider?.let { request(manager, it) }
        return when {
            fresh != null -> PositionSource.Result.Found(fresh.toFix())
            last != null -> PositionSource.Result.Found(last.toFix())
            else -> PositionSource.Result.Missing(NoFix.TIMEOUT)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun request(manager: LocationManager, provider: String): Location? {
        val answer = CompletableDeferred<Location?>()
        val cancel = CancellationSignal()
        val executor = Executors.newSingleThreadExecutor()
        return try {
            LocationManagerCompat.getCurrentLocation(manager, provider, cancel, executor) { answer.complete(it) }
            withTimeoutOrNull(WAIT_MS) { answer.await() }
        } catch (_: SecurityException) {
            null
        } finally {
            cancel.cancel()
            executor.shutdown()
        }
    }

    private fun ageMillis(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    private fun Location.toFix() = Fix(latitude, longitude, if (hasAccuracy()) accuracy else null, ageMillis(this))

    private companion object {
        const val FRESH_MS = 2 * 60 * 1000L
        const val WAIT_MS = 20_000L
    }
}
