package org.emergencyham.androidgateway.data

import org.emergencyham.androidgateway.gateways.meshtastic.MeshLogEvent
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.ParsedEhnMessage
import org.emergencyham.androidgateway.messaging.parseEhnMessage

class MeshtasticInboxRepository(private val dao: GatewayDao) {
    suspend fun record(event: MeshLogEvent, groupChannelIndex: Int = 1, defaultGroup: String = ""): Message? {
        val now = System.currentTimeMillis()
        var inbound: Message? = null
        var kind = event.kind
        var detail = event.detail
        if (event.kind == "TEXT_RX" && event.text?.trim().equals("register", ignoreCase = true)) {
            if (!event.isDirectToLocalNode) {
                kind = "REGISTRATION_IGNORED"
                detail += "\nRegistration ignored: send a direct message to this gateway node from another node."
            } else {
                val nodeId = normalizeMeshtasticNodeId(requireNotNull(event.source))
                if (dao.findRegistrationCandidate(mesh = nodeId).isEmpty()) {
                    dao.insertContact(
                        Contact(
                            id = newId("contact"),
                            displayName = "Pending: $nodeId",
                            ehnHandle = "pending-${newId("id").takeLast(8)}",
                            reviewStatus = "PENDING_REVIEW",
                            verified = false,
                            enabled = false,
                            createdAt = now,
                            updatedAt = now,
                        ).withTransportEndpoint(ContactTransport.MESHTASTIC, nodeId),
                    )
                    kind = "REGISTRATION_PENDING"
                    detail += "\nPending Meshtastic contact created; manual approval required."
                } else {
                    detail += "\nRegistration already known; existing contact unchanged."
                }
            }
        }
        if (event.kind == "TEXT_RX" && !event.text?.trim().equals("register", ignoreCase = true)) {
            val promoted = promoteToInbox(event, groupChannelIndex, defaultGroup, now)
            inbound = promoted.getOrNull()
            promoted.exceptionOrNull()?.let { detail += "\nInbox: ${it.message}" }
        }
        dao.insertConversation(
            Conversation("log-meshtastic", "Meshtastic diagnostics", createdAt = now, updatedAt = now),
        )
        dao.insertMessage(
            Message(
                id = newId("mesh-log"),
                conversationId = "log-meshtastic",
                direction = event.direction,
                sourceTransport = "MESHTASTIC",
                sourceAddress = event.source,
                destinationTransport = "MESHTASTIC",
                destinationAddress = event.destination,
                body = detail,
                protocolMessageId = event.packetId,
                state = kind,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return inbound
    }

    private suspend fun promoteToInbox(
        event: MeshLogEvent,
        groupChannelIndex: Int,
        defaultGroup: String,
        now: Long,
    ): Result<Message> {
        val text = event.text?.trim().orEmpty()
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("No valid text to display."))
        val groupBroadcast = event.destination == "broadcast" && event.channelIndex == groupChannelIndex
        if (!(event.isDirectToLocalNode || (groupBroadcast && event.isFromRemoteNode))) {
            return Result.failure(IllegalArgumentException("Not a local direct message or configured EHN group broadcast."))
        }
        // A sender label is message text, not an explicit routing target.
        val hasSenderLabel = Regex("^@[A-Za-z0-9_.-]+:\\s+\\S").containsMatchIn(text)
        val parsed = if (!hasSenderLabel && text.first() in setOf('@', '&', '#')) {
            parseEhnMessage(text).getOrElse { return Result.failure(it) }
        } else {
            ParsedEhnMessage(
                recipientToken = if (groupBroadcast) "&" else "",
                body = text,
                scope = if (groupBroadcast) MessageScope.GROUP else MessageScope.DIRECT,
            )
        }
        if (parsed.scope == MessageScope.SINK) {
            return Result.failure(IllegalArgumentException("Sink handling is not implemented."))
        }
        val sender = event.source
            ?: return Result.failure(IllegalArgumentException("Missing sender node ID."))
        val contact = dao.findRegistrationCandidate(mesh = sender).singleOrNull()
        if (contact == null || contact.transport != ContactTransport.MESHTASTIC ||
            !contact.enabled || !contact.verified ||
            contact.reviewStatus != "APPROVED" || !contact.gatewayEnabled) {
            return Result.failure(IllegalArgumentException("Sender needs an approved, enabled Meshtastic contact."))
        }
        val packetId = event.packetId?.takeUnless { it == "0" }
        if (packetId != null && dao.findMeshtasticInboxPacket(sender, packetId) != null) {
            return Result.failure(IllegalArgumentException("Duplicate packet; already in Inbox."))
        }
        val group = if (parsed.scope == MessageScope.GROUP) {
            parsed.recipientToken.removePrefix("&").uppercase()
                .ifBlank { defaultGroup.uppercase().ifBlank { "&" } }
        } else null
        val conversationId = group?.let { "mesh-group:$it" } ?: "mesh:${contact.id}"
        dao.insertConversation(
            Conversation(
                conversationId, group?.let { "Meshtastic group $it" } ?: contact.displayName,
                contactId = contact.id.takeIf { group == null }, groupKey = group,
                createdAt = now, updatedAt = now,
            ),
        )
        val message = Message(
                id = newId("mesh-in"), conversationId = conversationId, direction = "INBOUND",
                sourceTransport = "MESHTASTIC", sourceAddress = sender,
                destinationTransport = "LOCAL",
                destinationAddress = parsed.recipientToken.ifBlank { event.destination },
                body = parsed.body, protocolMessageId = packetId, state = "RECEIVED",
                createdAt = now, updatedAt = now, conversationScope = parsed.scope.name,
                groupKey = group, isEhnTraffic = true,
            )
        dao.insertMessage(message)
        return Result.success(message)
    }
}
