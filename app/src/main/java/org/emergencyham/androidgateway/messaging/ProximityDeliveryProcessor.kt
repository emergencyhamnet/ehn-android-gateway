package org.emergencyham.androidgateway.messaging

import android.util.Log
import kotlinx.coroutines.CancellationException
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery

internal class ProximityDeliveryProcessor(
    private val dao: GatewayDao,
    private val prepare: suspend (ProximityAction, ProximityDelivery) -> ProximityPreparation,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun processPending() {
        dao.expirePendingProximityActions(clock())
        for (action in dao.getPendingProximityActions()) {
            for (delivery in dao.getProximityDeliveries(action.id).filter { it.state == "PENDING" }) {
                process(action, delivery)
            }
        }
    }

    private suspend fun process(action: ProximityAction, delivery: ProximityDelivery) {
        val preparation = try {
            prepare(action, delivery)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("ProximityDelivery", "Could not prepare delivery ${delivery.targetKey}", error)
            dao.failPendingProximityDelivery(action.id, delivery.targetKey, clock(), "Could not prepare message: ${error.message}")
            return
        }
        when (preparation) {
            is ProximityPreparation.Waiting -> {
                val now = clock()
                dao.expirePendingProximityActions(now)
                dao.setPendingProximityDeliveryDetail(action.id, delivery.targetKey, now, preparation.detail)
            }
            is ProximityPreparation.Rejected ->
                dao.failPendingProximityDelivery(action.id, delivery.targetKey, clock(), preparation.detail)
            is ProximityPreparation.Ready -> {
                if (!dao.claimProximityDelivery(action.id, delivery.targetKey, clock())) return
                val result = try {
                    preparation.submit()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e("ProximityDelivery", "Submission outcome unknown for ${delivery.targetKey}", error)
                    ProximitySubmission.Uncertain("Submission outcome unknown: ${error.message}")
                }
                if (result is ProximitySubmission.Retryable) {
                    check(dao.releaseProximityDelivery(action.id, delivery.targetKey, clock(), result.detail)) {
                        "Could not return proximity delivery to the queue."
                    }
                    return
                }
                val state = when (result) {
                    is ProximitySubmission.Submitted -> "SUBMITTED"
                    is ProximitySubmission.Failed -> "FAILED"
                    is ProximitySubmission.Uncertain -> "UNCERTAIN"
                    is ProximitySubmission.Expired -> "EXPIRED"
                    is ProximitySubmission.Retryable -> error("Retryable delivery was not released.")
                }
                check(dao.finishProximityDelivery(action.id, delivery.targetKey, state, clock(), result.detail)) {
                    "Could not record proximity delivery outcome."
                }
            }
        }
    }
}
