package org.emergencyham.androidgateway.gateways.meshcore

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.emergencyham.androidgateway.messaging.formatManualEhnMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshCoreDirectoryTest {
    private val key = "ab".repeat(32)
    private val contact = Contact(
        id = "contact", displayName = "Field", ehnHandle = "field", verified = true,
        createdAt = 0, updatedAt = 0,
    ).withTransportEndpoint(ContactTransport.MESHCORE, key)
    private val request = MeshCoreTransmit.Direct("contact", key, "Field", "field", "hello")

    @Test
    fun onlyApprovedVerifiedEnabledDirectContactsAreEligible() {
        assertTrue(contact.isEligibleMeshCoreDirect())
        listOf(
            contact.copy(verified = false), contact.copy(enabled = false),
            contact.copy(reviewStatus = "PENDING"), contact.copy(gatewayEnabled = false),
            contact.copy(messagingMode = "GROUP"),
            contact.withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd"),
        ).forEach { assertFalse(it.isEligibleMeshCoreDirect()) }
    }

    @Test
    fun submissionRejectsDeletedChangedOrDuplicateDirectoryContact() {
        validateMeshCoreDirectoryContact(contact, request, 1)
        for (changed in listOf(
            null, contact.copy(enabled = false), contact.copy(meshCorePublicKey = "cd".repeat(32)),
            contact.copy(ehnHandle = "other"), contact.copy(displayName = "Other"),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                validateMeshCoreDirectoryContact(changed, request, 1)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateMeshCoreDirectoryContact(contact, request, 2)
        }
    }

    @Test
    fun inboxSendRequiresUniqueApprovedContactAndCompleteCurrentInventory() = runBlocking {
        val state = MeshCoreState(
            phase = "VERIFIED", verificationId = "session", nodePublicKey = "cd".repeat(32),
            contactsComplete = true, contacts = listOf(MeshCoreContact(key, "Node")),
        )
        val text = formatManualEhnMessage("gateway", "hello").getOrThrow()
        val prepared = prepareMeshCoreInboxSend(dao(contact), state, "@field", text).getOrThrow()
        assertEquals(request.copy(text = text), prepared)
        for (invalid in listOf(
            contact.copy(enabled = false), contact.copy(verified = false),
            contact.copy(reviewStatus = "PENDING_REVIEW"), contact.copy(messagingMode = "GROUP"),
            contact.copy(gatewayEnabled = false),
        )) {
            assertTrue(prepareMeshCoreInboxSend(dao(invalid), state, "@field", text).isFailure)
        }
        assertTrue(prepareMeshCoreInboxSend(
            dao(contact, contact.copy(id = "other", ehnHandle = "other")), state, "@field", text,
        ).isFailure)
        assertTrue(prepareMeshCoreInboxSend(dao(contact), state.copy(contactsComplete = false), "@field", text).isFailure)
        assertTrue(prepareMeshCoreInboxSend(dao(contact), state.copy(nodePublicKey = key), "@field", text).isFailure)
        assertTrue(prepareMeshCoreInboxSend(dao(contact), state.copy(
            contacts = state.contacts + MeshCoreContact(key.take(12) + "ef".repeat(26), "Other"),
        ), "@field", text).isFailure)
    }

    @Test
    fun inboxTextIncludesAttributionInAsciiLengthLimit() = runBlocking {
        val state = MeshCoreState(
            phase = "VERIFIED", verificationId = "session", nodePublicKey = "cd".repeat(32),
            contactsComplete = true, contacts = listOf(MeshCoreContact(key, "Node")),
        )
        val exact = formatManualEhnMessage("gateway", "x".repeat(123)).getOrThrow()
        assertEquals(133, exact.length)
        assertTrue(prepareMeshCoreInboxSend(dao(contact), state, "@field", exact).isSuccess)
        assertTrue(prepareMeshCoreInboxSend(dao(contact), state, "@field", "$exact!").isFailure)
        assertTrue(prepareMeshCoreInboxSend(dao(contact), state, "@field", "@gateway: caf\u00e9").isFailure)
    }

    @Test
    fun inboxAndStatusSendsUseTheirExpectedPersistentRecords() {
        val (conversation, message) = meshCoreOutboundRecord(request, fromInbox = true, now = 42)
        assertEquals("meshcore:contact", conversation.id)
        assertEquals(conversation.id, message.conversationId)
        assertEquals(key, message.destinationAddress)
        assertEquals("SUBMITTING", message.state)
        assertTrue(message.isEhnTraffic)
        val (log, statusMessage) = meshCoreOutboundRecord(request, fromInbox = false, now = 42)
        assertEquals("log-meshcore", log.id)
        assertFalse(statusMessage.isEhnTraffic)
        assertThrows(IllegalArgumentException::class.java) {
            meshCoreOutboundRecord(MeshCoreTransmit.ZeroHopAdvert, fromInbox = true, now = 42)
        }
    }

    private fun dao(vararg records: Contact): GatewayDao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "findContactsByName" -> records.filter { it.ehnHandle.equals(args!![0] as String, ignoreCase = true) }
                "countMeshCoreContactsForKey" -> records.count { it.meshCorePublicKey == args!![0] }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
}
