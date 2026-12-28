package org.emergencyham.androidgateway.gateways.meshcore

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.transport
import org.junit.Assert.*
import org.junit.Test

class MeshCoreRegistrationTest {
    private val contacts = mutableListOf<Contact>()
    private val messages = mutableListOf<Message>()
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "insertConversation" -> 0L
                "insertContact" -> { contacts.add(args!![0] as Contact); Unit }
                "insertMessage" -> { messages.add(args!![0] as Message); Unit }
                "updateMessage" -> {
                    val message = args!![0] as Message
                    messages[messages.indexOfFirst { it.id == message.id }] = message
                    Unit
                }
                "countMeshCoreContactsForKey" -> contacts.count { it.meshCorePublicKey == args!![0] }
                "pendingMeshCoreRegistrations" -> messages.filter {
                    it.state == "REGISTRATION_WAITING" && it.destinationAddress == args!![0]
                }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val repository = MeshCoreRegistration(dao)
    private val prefix = "010203040506"
    private val key = prefix + "12".repeat(26)
    private val nodeKey = "34".repeat(32)
    private val inventory = MeshCoreState(
        phase = "VERIFIED", nodePublicKey = nodeKey, contactsComplete = true,
        contacts = listOf(MeshCoreContact(key, "Untrusted node name")),
    )

    private fun direct(text: String): MeshCoreInbound {
        val bytes = byteArrayOf(16, 0, 0, 0, 1, 2, 3, 4, 5, 6, 0, 0, 42, 0, 0, 0) +
            text.toByteArray()
        return decodeMeshCoreInbound(bytes)
    }

    @Test
    fun queuedDirectRegisterWaitsForInventoryThenCreatesOnePendingContact() = runBlocking {
        repository.record(direct(" ReGiStEr "), nodeKey, 10)
        assertEquals("REGISTRATION_WAITING", messages.single().state)
        repository.resolvePending(inventory.copy(contactsComplete = false), 11)
        assertTrue(contacts.isEmpty())
        repository.resolvePending(inventory, 12)
        val contact = contacts.single()
        assertEquals(key, contact.meshCorePublicKey)
        assertEquals(ContactTransport.MESHCORE, contact.transport)
        assertEquals("PENDING_REVIEW", contact.reviewStatus)
        assertFalse(contact.enabled)
        assertFalse(contact.verified)
        assertEquals("REGISTRATION_PENDING", messages.single().state)

        repository.record(direct("REGISTER"), nodeKey, 13)
        repository.resolvePending(inventory, 14)
        assertEquals(listOf(contact), contacts)
        assertEquals("REGISTRATION_KNOWN", messages.last().state)
        val approved = contact.copy(displayName = "Approved", ehnHandle = "field", verified = true, enabled = true, reviewStatus = "APPROVED")
        contacts[0] = approved
        repository.record(direct("REGISTER"), nodeKey, 15)
        repository.resolvePending(inventory, 16)
        assertEquals(listOf(approved), contacts)
    }

    @Test
    fun unknownAmbiguousSelfAndDifferentLocalNodeNeverCreateContacts() = runBlocking {
        repository.record(direct("REGISTER"), nodeKey, 10)
        repository.resolvePending(inventory.copy(contacts = emptyList()), 11)
        repository.resolvePending(inventory.copy(
            contacts = listOf(MeshCoreContact(key, "A"), MeshCoreContact(prefix + "56".repeat(26), "B")),
        ), 12)
        repository.resolvePending(inventory.copy(nodePublicKey = "78".repeat(32)), 13)
        repository.resolvePending(inventory.copy(
            nodePublicKey = key, contacts = listOf(MeshCoreContact(key, "Self")),
        ), 14)
        assertTrue(contacts.isEmpty())
        assertEquals("REGISTRATION_WAITING", messages.single().state)
        repository.record(direct("REGISTER"), key, 15)
        repository.resolvePending(inventory.copy(nodePublicKey = key), 16)
        assertTrue(contacts.isEmpty())
        assertEquals("REGISTRATION_WAITING", messages.last().state)
    }

    @Test
    fun channelAndNonExactMessagesAreLoggedButNeverRegister() = runBlocking {
        val channel = decodeMeshCoreInbound(
            byteArrayOf(8, 1, 0, 0, 42, 0, 0, 0) + "REGISTER".toByteArray(),
        )
        repository.record(channel, nodeKey, 10)
        repository.record(direct("register me"), nodeKey, 11)
        repository.record(decodeMeshCoreInbound(byteArrayOf(16, 0)), nodeKey, 12)
        repository.resolvePending(inventory, 13)
        assertTrue(contacts.isEmpty())
        assertEquals("REGISTRATION_IGNORED", messages[0].state)
        assertEquals("RECEIVED", messages[1].state)
        assertEquals("RECEIVED", messages[2].state)
    }

    @Test
    fun changedInventoryStopsResolutionBeforeCreatingAContact() = runBlocking {
        repository.record(direct("REGISTER"), nodeKey, 10)
        var checks = 0
        try {
            repository.resolvePending(inventory, 11) { ++checks < 3 }
            fail("Expected the changed inventory to stop registration.")
        } catch (_: MeshCoreInventoryChanged) {
            assertTrue(contacts.isEmpty())
            assertEquals("REGISTRATION_WAITING", messages.single().state)
        }
    }
}
