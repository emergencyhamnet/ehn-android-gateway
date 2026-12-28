package org.emergencyham.androidgateway.messaging

import android.util.Log
import kotlinx.coroutines.CancellationException
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.DeliveryAttempt
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery
import org.emergencyham.androidgateway.data.newId

internal class ProximityAprsSubmission(
    private val dao: GatewayDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun submit(
        action: ProximityAction,
        delivery: ProximityDelivery,
        message: Message,
        mayWrite: suspend () -> Boolean,
        write: suspend () -> ProximitySubmission,
    ): ProximitySubmission {
        val conversation = Conversation(
            id = message.conversationId, title = delivery.address,
            createdAt = message.createdAt, updatedAt = message.createdAt,
        )
        if (!dao.stageProximityMessage(action.id, delivery.targetKey, conversation, message, clock())) {
            return if (clock() >= action.expiresAt) {
                ProximitySubmission.Expired("Expired before APRS staging.")
            } else {
                ProximitySubmission.Failed("Rule or destination changed before APRS staging.")
            }
        }
        fun blocked(): ProximitySubmission = if (clock() >= action.expiresAt) {
            ProximitySubmission.Expired("Expired before APRS submission.")
        } else {
            ProximitySubmission.Failed("Rule, destination or settings changed before APRS submission.")
        }
        val outcome = if (!mayWrite()) {
            blocked()
        } else {
            dao.setMessageState(message.id, "SUBMITTING", clock())
            if (!mayWrite()) blocked() else try {
                write()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("ProximityAprs", "APRS submission outcome unknown for ${message.id}", error)
                ProximitySubmission.Uncertain("APRS write outcome unknown: ${error.message}")
            }
        }
        val messageState = when (outcome) {
            is ProximitySubmission.Submitted -> "SUBMITTED_TO_TNC"
            is ProximitySubmission.Failed, is ProximitySubmission.Expired -> "FAILED"
            is ProximitySubmission.Uncertain -> "UNCERTAIN"
            is ProximitySubmission.Retryable -> error("A staged APRS message cannot be retried automatically.")
        }
        val now = clock()
        dao.setMessageState(message.id, messageState, now)
        dao.insertDeliveryAttempt(
            DeliveryAttempt(
                id = newId("attempt"), messageId = message.id, transport = "APRS", attemptNumber = 1,
                outcome = messageState, transportReference = message.protocolMessageId,
                errorDetail = outcome.detail.takeIf { messageState != "SUBMITTED_TO_TNC" }, attemptedAt = now,
            ),
        )
        return when (outcome) {
            is ProximitySubmission.Submitted -> ProximitySubmission.Submitted("${outcome.detail} Message: ${message.id}")
            is ProximitySubmission.Failed -> ProximitySubmission.Failed("${outcome.detail} Message: ${message.id}")
            is ProximitySubmission.Uncertain -> ProximitySubmission.Uncertain("${outcome.detail} Message: ${message.id}")
            is ProximitySubmission.Expired -> ProximitySubmission.Expired("${outcome.detail} Message: ${message.id}")
            is ProximitySubmission.Retryable -> error("A staged APRS message cannot be retried automatically.")
        }
    }
}
