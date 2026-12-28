package org.emergencyham.androidgateway.position

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class PhonePosition(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestamp: Long,
    val provider: String,
) {
    fun ageMinutes(now: Long = System.currentTimeMillis()): Long =
        (now - timestamp).coerceAtLeast(0) / 60_000
}

class PhonePositionProvider(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun refreshPosition(): Result<PhonePosition> {
        if (!hasPermission()) return Result.failure(IllegalStateException("Precise location permission is required."))
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { LocationManagerCompat.hasProvider(manager, it) && manager.isProviderEnabled(it) }
            ?: return Result.failure(IllegalStateException("Phone location is disabled or no location provider is available."))
        return try {
            val location = withTimeoutOrNull(30_000L) {
                suspendCancellableCoroutine<Location?> { continuation ->
                    val cancellation = CancellationSignal()
                    continuation.invokeOnCancellation { cancellation.cancel() }
                    LocationManagerCompat.getCurrentLocation(
                        manager, provider, cancellation, ContextCompat.getMainExecutor(context),
                    ) { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                }
            }
            if (location == null) {
                Result.failure(IllegalStateException("No current location fix was available. Try again with a clear view of the sky."))
            } else {
                Result.success(location.toPhonePosition())
            }
        } catch (error: SecurityException) {
            Result.failure(IllegalStateException("Location permission is unavailable.", error))
        } catch (error: IllegalArgumentException) {
            Result.failure(IllegalStateException("Location provider is unavailable.", error))
        }
    }
}

private fun Location.toPhonePosition() = PhonePosition(
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
    timestamp = time,
    provider = provider.orEmpty(),
)
