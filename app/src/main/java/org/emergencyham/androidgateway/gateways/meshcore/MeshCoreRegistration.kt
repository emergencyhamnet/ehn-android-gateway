package org.emergencyham.androidgateway.gateways.meshcore

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.data.withTransportEndpoint

internal class MeshCoreInventoryChanged : IllegalStateException()

internal class MeshCoreRegistration(private val dao: GatewayDao) {
    suspend fun record(event: MeshCoreInbound, localNodeKey: String, now: Long): Message {
        val register = event.text?.trim().equals("register", ignoreCase = true)
        val waiting = register && event.isDirect
        if (waiting) {
            require(localNodeKey.matches(Regex("[0-9a-f]{64}"))) { "Missing MeshCore local node identity." }
        }
        val detail = when {
            waiting -> event.detail + "\nRegistration waiting for a complete, unique companion-node key match."
            register -> event.detail + "\nRegistration ignored: send a direct message to this gateway node."
            else -> event.detail
        }
        dao.insertConversation(Conversation("log-meshcore", "MeshCore diagnostics", createdAt = now, updatedAt = now))
        val message = Message(
                id = newId("meshcore-log"), conversationId = "log-meshcore", direction = "INBOUND",
                sourceTransport = "MESHCORE", sourceAddress = event.source, destinationTransport = "MESHCORE",
                destinationAddress = if (waiting) localNodeKey else event.destination, body = detail,
                state = when {
                    waiting -> "REGISTRATION_WAITING"
                    register -> "REGISTRATION_IGNORED"
                    else -> "RECEIVED"
                },
                createdAt = now, updatedAt = now,
            )
        dao.insertMessage(message)
        return message
    }

    suspend fun resolvePending(state: MeshCoreState, now: Long, inventoryCurrent: () -> Boolean = { true }) {
        if (state.phase != "VERIFIED" || !state.contactsComplete || state.nodePublicKey.isBlank()) return
        fun checkInventory() {
            if (!inventoryCurrent()) throw MeshCoreInventoryChanged()
        }
        checkInventory()
        val pending = dao.pendingMeshCoreRegistrations(state.nodePublicKey)
        checkInventory()
        for (message in pending) {
            val prefix = message.sourceAddress
            if (prefix == null || !prefix.matches(Regex("[0-9a-f]{12}"))) continue
            val matches = state.contacts.filter { it.publicKey.startsWith(prefix) }
            val key = matches.singleOrNull()?.publicKey ?: continue
            if (key == state.nodePublicKey) continue
            val known = dao.countMeshCoreContactsForKey(key) > 0
            checkInventory()
            if (!known) {
                dao.insertContact(
                    Contact(
                        id = newId("contact"), displayName = "Pending: $prefix",
                        ehnHandle = "pending-${newId("id").takeLast(8)}",
                        reviewStatus = "PENDING_REVIEW", verified = false, enabled = false,
                        createdAt = now, updatedAt = now,
                    ).withTransportEndpoint(ContactTransport.MESHCORE, key),
                )
                checkInventory()
            }
            dao.updateMessage(message.copy(
                state = if (known) "REGISTRATION_KNOWN" else "REGISTRATION_PENDING",
                body = message.body + if (known) {
                    "\nRegistration already known; existing contact unchanged."
                } else {
                    "\nPending MeshCore contact created; manual identity verification and approval required."
                },
                updatedAt = now,
            ))
            checkInventory()
        }
        checkInventory()
    }
}
