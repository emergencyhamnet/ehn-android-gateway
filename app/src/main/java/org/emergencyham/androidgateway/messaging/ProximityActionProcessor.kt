package org.emergencyham.androidgateway.messaging

import android.util.Log
import kotlinx.coroutines.CancellationException
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery

internal sealed interface ProximityPlan {
    data class Waiting(val detail: String) : ProximityPlan
    data class Rejected(val detail: String) : ProximityPlan
    data class Ready(val deliveries: List<ProximityDelivery>) : ProximityPlan
}

internal sealed interface ProximityPreparation {
    data class Waiting(val detail: String) : ProximityPreparation
    data class Rejected(val detail: String) : ProximityPreparation
    data class Ready(val submit: suspend () -> ProximitySubmission) : ProximityPreparation
}

internal sealed interface ProximitySubmission {
    val detail: String
    data class Submitted(override val detail: String) : ProximitySubmission
    data class Failed(override val detail: String) : ProximitySubmission
    data class Uncertain(override val detail: String) : ProximitySubmission
    data class Retryable(override val detail: String) : ProximitySubmission
    data class Expired(override val detail: String) : ProximitySubmission
}

internal class ProximityActionProcessor(
    private val dao: GatewayDao,
    private val plan: suspend (ProximityAction) -> ProximityPlan,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun processPending() {
        dao.expirePendingProximityActions(clock())
        for (action in dao.getUnplannedProximityActions()) process(action)
    }

    private suspend fun process(action: ProximityAction) {
        val preparation = try {
            plan(action)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("ProximityAction", "Could not prepare action ${action.id}", error)
            val now = clock()
            dao.expirePendingProximityActions(now)
            dao.failPendingProximityAction(action.id, now, "Could not prepare message: ${error.message}")
            return
        }
        when (preparation) {
            is ProximityPlan.Waiting -> {
                val now = clock()
                dao.expirePendingProximityActions(now)
                dao.setPendingProximityActionDetail(action.id, now, preparation.detail)
            }
            is ProximityPlan.Rejected -> {
                val now = clock()
                dao.expirePendingProximityActions(now)
                dao.failPendingProximityAction(action.id, now, preparation.detail)
            }
            is ProximityPlan.Ready -> {
                try {
                    dao.createProximityDeliveryPlan(action.id, preparation.deliveries, clock())
                } catch (error: IllegalArgumentException) {
                    Log.e("ProximityAction", "Invalid delivery plan for action ${action.id}", error)
                    val now = clock()
                    dao.expirePendingProximityActions(now)
                    dao.failPendingProximityAction(action.id, now, "Invalid delivery plan: ${error.message}")
                }
            }
        }
    }
}
