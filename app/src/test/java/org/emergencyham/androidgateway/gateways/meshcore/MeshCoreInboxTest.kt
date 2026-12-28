package org.emergencyham.androidgateway.gateways.meshcore

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.PendingMeshCoreInbox
import org.emergencyham.androidgateway.data.ReceivedPacket
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.junit.Assert.*
import org.junit.Test

class MeshCoreInboxTest {
    private val contacts = mutableListOf<Contact>()
    private val messages = mutableListOf<Message>()
    private val pending = mutableListOf<PendingMeshCoreInbox>()
    private val receipts = mutableListOf<ReceivedPacket>()
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "insertConversation" -> 0L
                "insertMessage" -> { messages.add(args!![0] as Message); Unit }
                "updateMessage" -> {
                    val message = args!![0] as Message
                    messages[messages.indexOfFirst { it.id == message.id }] = message
                    Unit
                }
                "getMessage" -> messages.firstOrNull { it.id == args!![0] }
                "getContact" -> contacts.firstOrNull { it.id == args!![0] }
                "findContactsByRawHandle" -> contacts.filter { it.ehnHandle.equals(args!![0] as String, true) }.take(2)
                "insertReceivedPacket" -> {
                    val packet = args!![0] as ReceivedPacket
                    if (receipts.any { it.deduplicationKey == packet.deduplicationKey }) -1L
                    else { receipts.add(packet); receipts.size.toLong() }
                }
                "insertPendingMeshCoreInbox" -> { pending.add(args!![0] as PendingMeshCoreInbox); Unit }
                "pendingMeshCoreInbox" -> pending.filter { it.localNodeKey == args!![0] }
                "deletePendingMeshCoreInbox" -> { pending.removeAll { it.logMessageId == args!![0] }; Unit }
                "findMeshCoreContactsForKey" -> contacts.filter { it.meshCorePublicKey == args!![0] }.take(2)
                "countMeshCoreContactsForKey" -> contacts.count { it.meshCorePublicKey == args!![0] }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val inbox = MeshCoreInbox(dao)
    private val logger = MeshCoreRegistration(dao)
    private val prefix = "010203040506"
    private val key = prefix + "12".repeat(26)
    private val localKey = "34".repeat(32)
    private val inventory = MeshCoreState(
        phase = "VERIFIED", nodePublicKey = localKey, contactsComplete = true, verificationId = "session",
        contacts = listOf(MeshCoreContact(key, "Untrusted node name")),
    )

    private fun direct(text: String): MeshCoreInbound = decodeMeshCoreInbound(
        byteArrayOf(16, 0, 0, 0, 1, 2, 3, 4, 5, 6, 0, 0, 42, 0, 0, 0) + text.toByteArray(),
    )

    private fun approved(): Contact =
        Contact("sender", "Field operator", ehnHandle = "field", verified = true, createdAt = 1, updatedAt = 1)
            .withTransportEndpoint(ContactTransport.MESHCORE, key)

    private suspend fun record(event: MeshCoreInbound, local: String = localKey) {
        val log = logger.record(event, local, 10)
        inbox.stage(event, log, local)
    }

    @Test
    fun queuedDirectWaitsForInventoryThenAppearsOnceWithApprovedIdentity() = runBlocking {
        contacts.add(approved())
        record(direct("hello"))
        inbox.resolvePending(inventory.copy(contactsComplete = false), 11)
        inbox.resolvePending(inventory.copy(nodePublicKey = "56".repeat(32)), 12)
        assertEquals(1, pending.size)
        assertFalse(messages.any { it.isEhnTraffic })
        inbox.resolvePending(inventory, 13)
        inbox.resolvePending(inventory, 14)
        assertTrue(pending.isEmpty())
        val message = messages.single { it.isEhnTraffic }
        assertEquals("hello", message.body)
        assertEquals(key, message.sourceAddress)
        assertEquals("meshcore:sender", message.conversationId)
        assertEquals("DIRECT", message.conversationScope)
        assertTrue(messages.single { !it.isEhnTraffic }.body.contains("approved contact"))

        record(direct("hello"))
        inbox.resolvePending(inventory, 15)
        assertEquals(2, messages.count { it.isEhnTraffic })
    }

    @Test
    fun unapprovedDisabledUnknownAndAmbiguousSendersRemainLogOnly() = runBlocking {
        val approved = approved()
        val disallowed = listOf(
            approved.copy(enabled = false), approved.copy(gatewayEnabled = false),
            approved.copy(verified = false), approved.copy(reviewStatus = "PENDING_REVIEW"),
        )
        for (contact in disallowed) {
            contacts.clear()
            contacts.add(contact)
            record(direct("not approved"))
            inbox.resolvePending(inventory, 11)
        }
        contacts.clear()
        contacts.add(approved)
        record(direct("unknown"))
        inbox.resolvePending(inventory.copy(contacts = emptyList()), 12)
        record(direct("ambiguous prefix"))
        inbox.resolvePending(inventory.copy(contacts = listOf(
            MeshCoreContact(key, "a"), MeshCoreContact(prefix + "ab".repeat(26), "b"),
        )), 13)
        contacts.add(approved.copy(id = "duplicate"))
        record(direct("ambiguous directory"))
        inbox.resolvePending(inventory, 14)
        contacts.clear()
        contacts.add(approved)
        record(direct("self"), key)
        inbox.resolvePending(inventory.copy(nodePublicKey = key), 15)
        assertTrue(pending.isEmpty())
        assertFalse(messages.any { it.isEhnTraffic })
        assertTrue(messages.all { it.body.contains("Inbox: sender is unknown") })
    }

    @Test
    fun registrationChannelAndEmptyMessagesAreNeverStagedForInbox() = runBlocking {
        contacts.add(approved())
        record(direct(" Register "))
        record(direct(" "))
        record(decodeMeshCoreInbound(byteArrayOf(8, 1, 0, 0, 42, 0, 0, 0) + "hello".toByteArray()))
        assertTrue(pending.isEmpty())
        assertFalse(messages.any { it.isEhnTraffic })
    }

    @Test
    fun changedInventoryAbortsBeforePromotion() = runBlocking {
        contacts.add(approved())
        record(direct("hello"))
        try {
            inbox.resolvePending(inventory, 11) { false }
            fail("Expected inventory change")
        } catch (_: MeshCoreInventoryChanged) {
            assertEquals(1, pending.size)
            assertFalse(messages.any { it.isEhnTraffic })
        }
    }

    @Test
    fun directedSmsRequestIsReservedOnceUsingSenderTimestampAndText() = runBlocking {
        contacts.add(approved())
        contacts.add(smsContact())
        record(direct("@sms hello"))
        val candidate = inbox.resolvePending(inventory, 11).single() as MeshCoreSmsCandidate
        assertEquals("+15555550100", candidate.destinationNumber)
        assertEquals("@field: hello", candidate.text)
        assertEquals("RELAY_PENDING", messages.single { it.isEhnTraffic }.state)
        validateMeshCoreSmsRelay(dao, inventory, candidate)
        record(direct("@sms hello"))
        assertTrue(inbox.resolvePending(inventory, 12).isEmpty())
        assertEquals("RELAY_BLOCKED", messages.last { it.isEhnTraffic }.state)
        assertEquals(1, receipts.size)
        record(direct("@sms another"))
        assertEquals(1, inbox.resolvePending(inventory, 13).size)
        record(direct("@sms hello").copy(senderTimestamp = 43))
        assertEquals(1, inbox.resolvePending(inventory, 14).size)
    }

    @Test
    fun missingTimestampUnapprovedDestinationAndSenderLabelsNeverRelay() = runBlocking {
        contacts.add(approved())
        val sms = smsContact()
        contacts.add(sms.copy(verified = false))
        record(direct("@sms hello"))
        assertTrue(inbox.resolvePending(inventory, 11).isEmpty())
        assertEquals("RELAY_BLOCKED", messages.single { it.isEhnTraffic }.state)
        contacts[1] = sms.copy(enabled = false)
        record(direct("@sms hello"))
        assertTrue(inbox.resolvePending(inventory, 11).isEmpty())
        contacts[1] = sms
        record(direct("@sms hello").copy(senderTimestamp = null))
        record(direct("@sms hello").copy(senderTimestamp = 0))
        record(direct("@sms: not a routing command"))
        assertTrue(inbox.resolvePending(inventory, 12).isEmpty())
        assertEquals(4, messages.count { it.isEhnTraffic && it.state == "RELAY_BLOCKED" })
        assertTrue(receipts.isEmpty())
    }

    @Test
    fun relayRechecksCompanionSourceAndSmsDestination() = runBlocking {
        contacts.add(approved())
        contacts.add(smsContact())
        record(direct("@sms hello"))
        val candidate = inbox.resolvePending(inventory, 11).single() as MeshCoreSmsCandidate
        val badStates = listOf(
            inventory.copy(contactsComplete = false), inventory.copy(verificationId = "new"),
            inventory.copy(contacts = inventory.contacts + MeshCoreContact(prefix + "ab".repeat(26), "Other")),
        )
        for (state in badStates) {
            try {
                validateMeshCoreSmsRelay(dao, state, candidate)
                fail("Changed inventory must be rejected")
            } catch (_: IllegalArgumentException) { }
        }
        contacts[0] = approved().copy(verified = false)
        try {
            validateMeshCoreSmsRelay(dao, inventory, candidate)
            fail("Revoked sender must be rejected")
        } catch (_: IllegalArgumentException) { }
        contacts[0] = approved()
        contacts[1] = smsContact().copy(smsNumber = "+15555550101")
        try {
            validateMeshCoreSmsRelay(dao, inventory, candidate)
            fail("Changed recipient must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    private fun smsContact(): Contact =
        Contact("sms", "SMS contact", ehnHandle = "sms", verified = true, createdAt = 1, updatedAt = 1)
            .withTransportEndpoint(ContactTransport.SMS, "+15555550100")

    @Test
    fun meshDirectRelayReservesAndValidatesSenderAndRecipient() = runBlocking {
        val targetKey = "abcdef123456" + "78".repeat(26)
        val target = Contact("target", "Target", ehnHandle = "target", verified = true, createdAt = 1, updatedAt = 1)
            .withTransportEndpoint(ContactTransport.MESHCORE, targetKey)
        contacts.addAll(listOf(approved(), target))
        val state = inventory.copy(contacts = inventory.contacts + MeshCoreContact(targetKey, "Target"))
        record(direct("@target hello"))
        val candidate = inbox.resolvePending(state, 11).single() as MeshCoreDirectCandidate
        assertEquals("@field: hello", candidate.request.text)
        assertEquals(targetKey, candidate.request.publicKey)
        assertEquals("RELAY_PENDING", messages.single { it.isEhnTraffic }.state)
        validateMeshCoreDirectRelay(dao, state, candidate)
        record(direct("@target hello"))
        assertTrue(inbox.resolvePending(state, 12).isEmpty())
        assertEquals("RELAY_BLOCKED", messages.last { it.isEhnTraffic }.state)
        contacts[1] = target.copy(verified = false)
        try {
            validateMeshCoreDirectRelay(dao, state, candidate)
            fail("Revoked recipient must be rejected")
        } catch (_: IllegalArgumentException) { }
        contacts[1] = target
        try {
            validateMeshCoreDirectRelay(dao, state.copy(verificationId = "new"), candidate)
            fail("Changed inventory must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun meshDirectRelayBlocksSelfMissingTimestampAmbiguousAndOversizedMessages() = runBlocking {
        val targetKey = "abcdef123456" + "78".repeat(26)
        val target = Contact("target", "Target", ehnHandle = "target", verified = true, createdAt = 1, updatedAt = 1)
            .withTransportEndpoint(ContactTransport.MESHCORE, targetKey)
        contacts.addAll(listOf(approved(), target))
        val state = inventory.copy(contacts = inventory.contacts + MeshCoreContact(targetKey, "Target"))
        record(direct("@field hello"))
        record(direct("@target hello").copy(senderTimestamp = null))
        record(direct("@target ${"x".repeat(133)}"))
        assertTrue(inbox.resolvePending(state, 11).isEmpty())
        assertEquals(3, messages.count { it.isEhnTraffic && it.state == "RELAY_BLOCKED" })
        record(direct("@target hello"))
        val ambiguous = state.copy(contacts = state.contacts + MeshCoreContact("abcdef123456" + "aa".repeat(26), "Other"))
        assertTrue(inbox.resolvePending(ambiguous, 12).isEmpty())
        assertEquals("RELAY_BLOCKED", messages.last { it.isEhnTraffic }.state)
        assertTrue(receipts.isEmpty())
    }
}
