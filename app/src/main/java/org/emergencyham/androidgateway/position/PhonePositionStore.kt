package org.emergencyham.androidgateway.position

import android.content.Context
import android.database.SQLException
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.settings.StationSettings

data class PhonePositionState(
    val position: PhonePosition? = null,
    val status: String = "Press Refresh GPS to request a phone location.",
    val refreshing: Boolean = false,
    val monitoring: Boolean = false,
)

internal fun phonePositionNeeded(settings: StationSettings, phoneRuleEnabled: Boolean): Boolean =
    phoneRuleEnabled || when (settings.activeGateway) {
        "APRS" -> settings.positionBeaconEnabled && settings.positionSharingConfirmed
        "MESHTASTIC" -> settings.meshtasticPhonePositionEnabled
        "MESHCORE" -> settings.meshCorePhonePositionEnabled
        else -> false
    }

internal class PhonePositionSingleFlight {
    private val mutex = Mutex()
    @Volatile private var generation = 0L
    private var lastResult: Result<PhonePosition>? = null

    suspend fun run(acquire: suspend () -> Result<PhonePosition>): Result<PhonePosition> {
        val observedGeneration = generation
        return mutex.withLock {
            if (generation != observedGeneration) return@withLock requireNotNull(lastResult)
            val result = acquire()
            lastResult = result
            generation++
            result
        }
    }
}

object PhonePositionStore {
    private val mutableState = MutableStateFlow(PhonePositionState())
    val state: StateFlow<PhonePositionState> = mutableState
    private val acquisition = PhonePositionSingleFlight()

    fun current(context: Context): PhonePosition? =
        if (PhonePositionProvider(context).hasPermission()) state.value.position else null

    fun permissionMissing() {
        mutableState.update {
            it.copy(position = null, status = "Precise location permission is required in General Settings.")
        }
    }

    internal fun setMonitoring(monitoring: Boolean) {
        mutableState.update { it.copy(monitoring = monitoring) }
    }

    internal fun reportError(message: String) {
        mutableState.update { it.copy(status = message) }
    }

    suspend fun refresh(context: Context): Result<PhonePosition> =
        acquisition.run {
            mutableState.update { it.copy(refreshing = true, status = "Getting a phone location...") }
            try {
                val appContext = context.applicationContext
                val provider = PhonePositionProvider(appContext)
                val result = provider.refreshPosition()
                if (result.isSuccess && provider.hasPermission()) {
                    val position = result.getOrThrow()
                    val proximityError = try {
                        withContext(Dispatchers.IO) {
                            GatewayDatabase.get(appContext).gatewayDao()
                                .recordPhonePositionForProximity(appContext, position, System.currentTimeMillis())
                        }
                        null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: SQLException) {
                        Log.e("EhnPosition", "Proximity evaluation failed", error)
                        error.message ?: "database error"
                    } catch (error: IllegalStateException) {
                        Log.e("EhnPosition", "Proximity evaluation failed", error)
                        error.message ?: "unknown error"
                    }
                    if (!provider.hasPermission()) {
                        permissionMissing()
                        Result.failure(IllegalStateException("Location permission was revoked."))
                    } else {
                        mutableState.update {
                            it.copy(
                                position = position,
                                status = if (proximityError == null) "Phone location updated."
                                else "Phone location updated; proximity evaluation failed: $proximityError",
                            )
                        }
                        result
                    }
                } else {
                    val failure = result.exceptionOrNull()
                        ?: IllegalStateException("Location permission was revoked.")
                    if (!provider.hasPermission()) permissionMissing()
                    else mutableState.update { it.copy(status = "Location refresh failed: ${failure.message}") }
                    Result.failure(failure)
                }
            } finally {
                mutableState.update { it.copy(refreshing = false) }
            }
        }
}
