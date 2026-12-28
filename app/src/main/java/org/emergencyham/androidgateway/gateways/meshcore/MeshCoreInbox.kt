package org.emergencyham.androidgateway.gateways.meshcore

import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.PendingMeshCoreInbox
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.data.transport

internal class MeshCoreInbox(private val dao: GatewayDao) {
    suspend fun stage(event: MeshCoreInbound, log: Message, localNodeKey: String) {
        val text = event.text?.trim() ?: return
        if (!event.isDirect || text.isEmpty() || text.equals("register", ignoreCase = true)) return
        require(localNodeKey.matches(Regex("[0-9a-f]{64}"))) { "Missing MeshCore local node identity." }
        val prefix = requireNotNull(event.source)
        require(prefix.matches(Regex("[0-9a-f]{12}"))) { "Invalid MeshCore sender prefix." }
        dao.insertPendingMeshCoreInbox(PendingMeshCoreInbox(log.id, localNodeKey, prefix, text, event.senderTimestamp))
        dao.updateMessage(log.copy(body = log.body + "\nInbox: waiting for a complete companion inventory."))
    }

    suspend fun resolvePending(
        state: MeshCoreState, now: Long, inventoryCurrent: () -> Boolean = { true },
    ): List<MeshCoreRelayCandidate> {
        if (state.phase != "VERIFIED" || !state.contactsComplete || state.nodePublicKey.isBlank()) return emptyList()
        val relays = mutableListOf<MeshCoreRelayCandidate>()
        fun checkInventory() {
            if (!inventoryCurrent()) throw MeshCoreInventoryChanged()
        }
        checkInventory()
        for (pending in dao.pendingMeshCoreInbox(state.nodePublicKey)) {
            checkInventory()
            val log = requireNotNull(dao.getMessage(pending.logMessageId))
            val key = state.contacts.filter { it.publicKey.startsWith(pending.senderPrefix) }
                .singleOrNull()?.publicKey
            val contact = if (key != null && key != state.nodePublicKey) {
                dao.findMeshCoreContactsForKey(key).singleOrNull()
            } else null
            checkInventory()
            if (contact != null && contact.transport == ContactTransport.MESHCORE &&
                contact.enabled && contact.gatewayEnabled && contact.verified && contact.reviewStatus == "APPROVED"
            ) {
                val conversationId = "meshcore:${contact.id}"
                dao.insertConversation(
                    Conversation(conversationId, contact.displayName, contactId = contact.id, createdAt = log.createdAt, updatedAt = now),
                )
                val message = Message(
                        id = newId("meshcore-in"), conversationId = conversationId, direction = "INBOUND",
                        sourceTransport = "MESHCORE", sourceAddress = key, destinationTransport = "LOCAL",
                        destinationAddress = "local", body = pending.text, state = "RECEIVED",
                        protocolMessageId = pending.senderTimestamp?.toString(),
                        createdAt = log.createdAt, updatedAt = now, isEhnTraffic = true,
                    )
                val preparation = prepareMeshCoreSmsRelay(
                    dao, state, contact, message.id, pending.senderTimestamp, pending.text, now,
                )
                val directPreparation = if (preparation == MeshCoreSmsPreparation.NotApplicable) {
                    prepareMeshCoreDirectRelay(dao, state, contact, message.id, pending.senderTimestamp, pending.text, now)
                } else MeshCoreDirectPreparation.NotApplicable
                val relayDetail = when (preparation) {
                    MeshCoreSmsPreparation.NotApplicable -> when (directPreparation) {
                        MeshCoreDirectPreparation.NotApplicable -> ""
                        is MeshCoreDirectPreparation.Blocked -> "\nMesh relay blocked: ${directPreparation.reason}"
                        is MeshCoreDirectPreparation.Ready -> {
                            relays.add(directPreparation.candidate)
                            "\nMesh relay pending."
                        }
                    }
                    is MeshCoreSmsPreparation.Blocked -> "\nSMS relay blocked: ${preparation.reason}"
                    is MeshCoreSmsPreparation.Ready -> {
                        relays.add(preparation.candidate)
                        "\nSMS relay pending."
                    }
                }
                dao.insertMessage(message.copy(
                    state = when (preparation) {
                        MeshCoreSmsPreparation.NotApplicable -> when (directPreparation) {
                            MeshCoreDirectPreparation.NotApplicable -> "RECEIVED"
                            is MeshCoreDirectPreparation.Blocked -> "RELAY_BLOCKED"
                            is MeshCoreDirectPreparation.Ready -> "RELAY_PENDING"
                        }
                        is MeshCoreSmsPreparation.Blocked -> "RELAY_BLOCKED"
                        is MeshCoreSmsPreparation.Ready -> "RELAY_PENDING"
                    },
                ))
                dao.updateMessage(log.copy(
                    body = log.body + "\nInbox: received from approved contact." + relayDetail,
                    updatedAt = now,
                ))
            } else {
                dao.updateMessage(log.copy(
                    body = log.body + "\nInbox: sender is unknown, ambiguous, or not an approved enabled contact.",
                    updatedAt = now,
                ))
            }
            dao.deletePendingMeshCoreInbox(pending.logMessageId)
            checkInventory()
        }
        checkInventory()
        return relays
    }
}
