package org.emergencyham.androidgateway.gateways.meshtastic

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.DeliveryAttempt
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.MeshtasticInboxRepository
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend
import kotlin.random.Random

class MeshtasticTextSender(
    private val dao: GatewayDao,
    private val session: MeshtasticSession,
) {
    suspend fun sendDirect(
        contactId: String, expectedNodeId: String, channel: Int, text: String,
        maySubmit: suspend () -> Boolean = { true },
    ): Result<Unit> {
        val contact = dao.getContact(contactId)
            ?: return Result.failure(IllegalArgumentException("The selected contact no longer exists."))
        if (
            contact.transport != ContactTransport.MESHTASTIC || !contact.gatewayEnabled ||
            !contact.canSend(MessageScope.DIRECT) || contact.reviewStatus != "APPROVED" || !contact.verified
        ) {
            return Result.failure(IllegalStateException("Select an approved, verified, enabled Meshtastic direct contact."))
        }
        val destination = requireNotNull(contact.meshtasticNodeId)
        if (destination != expectedNodeId) {
            return Result.failure(IllegalStateException("Contact endpoint changed. Review and confirm again."))
        }
        session.validateDirectText(destination, channel, text).getOrElse { return Result.failure(it) }
        return submit(contact, channel, text, maySubmit)
    }

    suspend fun sendChannel(channel: Int, text: String, maySubmit: suspend () -> Boolean = { true }): Result<Unit> {
        session.validateChannelText(channel, text).getOrElse { return Result.failure(it) }
        return submit(null, channel, text, maySubmit)
    }

    private suspend fun submit(
        contact: Contact?, channel: Int, text: String, maySubmit: suspend () -> Boolean,
    ): Result<Unit> {
        val destination = if (contact == null) "broadcast" else requireNotNull(contact.meshtasticNodeId)
        val now = System.currentTimeMillis()
        val packetId = Random.nextInt(1, Int.MAX_VALUE)
        val message = Message(
            id = newId("mesh-out"),
            conversationId = if (contact == null) "mesh-channel:$channel" else "mesh:${contact.id}",
            direction = "OUTBOUND",
            sourceTransport = "MESHTASTIC",
            sourceAddress = null,
            destinationTransport = "MESHTASTIC",
            destinationAddress = destination,
            body = text,
            protocolMessageId = packetId.toUInt().toString(),
            state = "SUBMITTING",
            createdAt = now,
            updatedAt = now,
            isEhnTraffic = true,
            conversationScope = if (contact == null) "CHANNEL" else "DIRECT",
            groupKey = if (contact == null) channel.toString() else null,
        )
        dao.insertConversation(
            Conversation(
                message.conversationId, contact?.displayName ?: "Meshtastic channel $channel",
                contactId = contact?.id, createdAt = now, updatedAt = now,
            ),
        )
        dao.insertMessage(message)
        val completion = CompletableDeferred<Result<Unit>>()
        val queued = if (!maySubmit()) {
            Result.failure(IllegalStateException("Message is no longer eligible for submission."))
        } else if (contact == null) {
            session.sendChannelText(channel, text, packetId) { completion.complete(it) }
        } else {
            session.sendDirectText(destination, channel, text, packetId) { completion.complete(it) }
        }
        val written = if (queued.isSuccess) withTimeoutOrNull(10_000L) { completion.await() } else null
        val outcome = when {
            queued.isFailure -> "FAILED"
            written?.isSuccess == true -> "USB_WRITTEN"
            else -> "UNCERTAIN"
        }
        val detail = when (outcome) {
            "USB_WRITTEN" -> "USB write completed; RF delivery is not confirmed."
            "FAILED" -> "Not submitted: ${queued.exceptionOrNull()?.message}"
            else -> "Delivery is unknown; inspect the gateway before retrying. " +
                (written?.exceptionOrNull()?.message ?: "USB write completion timed out.")
        }
        val completedAt = System.currentTimeMillis()
        dao.updateMessage(message.copy(state = outcome, updatedAt = completedAt))
        dao.insertDeliveryAttempt(
            DeliveryAttempt(
                id = newId("attempt"),
                messageId = message.id,
                transport = "MESHTASTIC",
                attemptNumber = 1,
                outcome = outcome,
                transportReference = message.protocolMessageId,
                errorDetail = detail.takeUnless { outcome == "USB_WRITTEN" },
                attemptedAt = completedAt,
            ),
        )
        MeshtasticInboxRepository(dao).record(
            MeshLogEvent(
                kind = "TX_$outcome",
                detail = "ch=$channel | $text\n$detail",
                destination = destination,
                packetId = message.protocolMessageId,
                direction = "OUTBOUND",
            ),
        )
        return if (outcome == "USB_WRITTEN") Result.success(Unit) else Result.failure(IllegalStateException(detail))
    }
}
