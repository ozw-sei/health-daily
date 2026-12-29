package jp.healthsync.daily.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import java.time.Instant
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

class LocationFix(context: Context) {
    private val appContext = context.applicationContext

    @SuppressLint("MissingPermission")
    suspend fun current(): LocationPoint? {
        if (!LocationPermissions.hasForeground(appContext)) return null
        val location = fused() ?: platform()
        return location?.toPoint()
    }

    @SuppressLint("MissingPermission")
    private suspend fun fused(): Location? {
        if (!playServicesAvailable()) return null
        return try {
            val client = LocationServices.getFusedLocationProviderClient(appContext)
            val token = CancellationTokenSource()
            withTimeoutOrNull(25_000L) {
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, token.token).await()
            } ?: client.lastLocation.await()
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun platform(): Location? {
        val manager = appContext.getSystemService(LocationManager::class.java) ?: return null
        val provider = when {
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> return manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return withTimeoutOrNull(25_000L) {
                suspendCancellableCoroutine { continuation ->
                    val signal = CancellationSignal()
                    continuation.invokeOnCancellation { signal.cancel() }
                    manager.getCurrentLocation(provider, signal, appContext.mainExecutor) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                }
            } ?: manager.getLastKnownLocation(provider)
        }
        return manager.getLastKnownLocation(provider)
            ?: manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
    }

    private fun playServicesAvailable(): Boolean {
        return GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
    }
}

internal fun Location.toPoint(): LocationPoint {
    val time = if (time > 0L) Instant.ofEpochMilli(time) else Instant.now()
    return LocationPoint(
        recordedAt = time,
        latitude = latitude,
        longitude = longitude,
        accuracyM = if (hasAccuracy()) accuracy.toDouble() else null,
        provider = provider,
        speedMps = if (hasSpeed()) speed.toDouble() else null,
    )
}
