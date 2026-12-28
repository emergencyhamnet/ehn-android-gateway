package org.emergencyham.androidgateway.data

import org.emergencyham.androidgateway.aprs.AprsDisposition
import org.emergencyham.androidgateway.aprs.Ax25UiFrame
import org.emergencyham.androidgateway.aprs.AprsControlType
import org.emergencyham.androidgateway.aprs.classifyAprsMessage
import org.emergencyham.androidgateway.aprs.normalizeAprsAddress
import org.emergencyham.androidgateway.messaging.MessageComposer
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.parseEhnMessage
import org.emergencyham.androidgateway.messaging.InboundMessageRouter
import org.emergencyham.androidgateway.sms.SmsGateway
import org.emergencyham.androidgateway.usb.Kv4pService
import android.content.Context
import java.security.MessageDigest

class AprsInboxRepository(
    private val context: Context,
    private val dao: GatewayDao,
) {
    suspend fun record(frame: Ax25UiFrame, stationAddress: String): RecordResult {
        val classified = classifyAprsMessage(frame.information, stationAddress)
        val receivedAt = System.currentTimeMillis()
        val deduplicationKey = packetKey(frame)
        if (classified.disposition == AprsDisposition.CONTROL) {
            val protocolMessageId = classified.messageId ?: return RecordResult(filtered = true)
            val awaiting = dao.findAwaitingAprsMessage(frame.source, protocolMessageId)
                ?: return RecordResult(filtered = true)
            dao.updateMessage(
                awaiting.copy(
                    state = if (classified.controlType == AprsControlType.ACK) {
                        "ACKNOWLEDGED"
                    } else {
                        "REJECTED"
                    },
                    updatedAt = receivedAt,
                ),
            )
            awaiting.groupKey?.let { groupKey ->
                dao.groupDeliveryIdsForKey(groupKey).forEach {
                    dao.refreshGroupDelivery(it, System.currentTimeMillis())
                }
            }
            return RecordResult(inserted = true)
        }
        if (classified.disposition != AprsDisposition.DIRECTED) {
            return RecordResult(filtered = true)
        }

        val packet = ReceivedPacket(
            id = newId("packet"),
            deduplicationKey = deduplicationKey,
            sourceAddress = frame.source,
            destinationAddress = classified.addressee.orEmpty(),
            protocolMessageId = classified.messageId,
            information = frame.information,
            receivedAt = receivedAt,
        )
        if (dao.insertReceivedPacket(packet) == -1L) {
            return RecordResult(duplicate = true)
        }

        val matches = dao.findByAprsAddress(frame.source)
        if (
            classified.text.equals("register", ignoreCase = true) &&
            matches.isEmpty() &&
            dao.findRegistrationCandidate(aprs = frame.source).isEmpty()
        ) {
            dao.insertContact(
                Contact(
                    id = newId("contact"),
                    displayName = "Pending: ${frame.source}",
                    ehnHandle = "pending-${newId("id").takeLast(8)}",
                    aprsAddress = frame.source,
                    preferredRoute = "ACTIVE_GATEWAY",
                    reviewStatus = "PENDING_REVIEW",
                    verified = false,
                    enabled = false,
                    smsEnabled = false,
                    gatewayEnabled = true,
                    createdAt = receivedAt,
                    updatedAt = receivedAt,
                ),
            )
        }
        val contactId = matches.singleOrNull()?.id
        val validEhnSyntax = classified.text?.let { parseEhnMessage(it).isSuccess } == true
        val conversationId = "aprs:${contactId ?: frame.source}"
        dao.insertConversation(
            Conversation(
                id = conversationId,
                title = matches.singleOrNull()?.displayName ?: frame.source,
                contactId = contactId,
                createdAt = receivedAt,
                updatedAt = receivedAt,
            ),
        )
        dao.insertMessage(
            Message(
                id = newId("message"),
                conversationId = conversationId,
                direction = "INBOUND",
                sourceTransport = "APRS",
                sourceAddress = frame.source,
                destinationTransport = "LOCAL",
                destinationAddress = classified.addressee,
                body = classified.text.orEmpty(),
                protocolMessageId = classified.messageId,
                state = if (matches.size == 1) "RECEIVED" else "UNVERIFIED_SENDER",
                createdAt = receivedAt,
                updatedAt = receivedAt,
                isEhnTraffic = matches.size == 1 && validEhnSyntax,
            ),
        )
        if (matches.size == 1 && classified.text != null) {
            if (validEhnSyntax) {
                routeInboundToSms(classified.text, matches.single())
            } else {
                routeReplyToSms(frame.source, classified.text)
            }
        }
        return RecordResult(inserted = true)
    }

    private suspend fun routeInboundToSms(text: String, source: Contact) {
        val plans = InboundMessageRouter(dao).plan(
            text = text,
            sourceContact = source,
            sourceTransport = "APRS",
            activeGateway = "APRS",
        ).getOrElse { return }
        plans.forEach { plan ->
            when (plan.route.route) {
                "SMS" -> SmsGateway(context).send(plan.route.endpointAddress, plan.body)
                "APRS" -> Kv4pService.transmitOnce(
                    plan.route.endpointAddress,
                    plan.body,
                )
            }

        }
    }

    private suspend fun routeReplyToSms(aprsAddress: String, text: String) {
        val reply = dao.getReplyContext(
            normalizeAprsAddress(aprsAddress),
            System.currentTimeMillis(),
        ) ?: return
        val contact = dao.getEnabledContact(reply.contactId) ?: return
        val smsNumber = contact.smsNumber ?: return
        if (!contact.smsEnabled) return
        SmsGateway(context).send(smsNumber, text)
    }

    private fun packetKey(frame: Ax25UiFrame): String {
        val bytes = "${frame.source}|${frame.destination}|${frame.path.joinToString(",")}|${frame.information}"
            .toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

data class RecordResult(
    val inserted: Boolean = false,
    val duplicate: Boolean = false,
    val filtered: Boolean = false,
)

