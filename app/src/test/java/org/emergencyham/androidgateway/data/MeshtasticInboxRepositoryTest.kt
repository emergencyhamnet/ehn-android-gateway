package org.emergencyham.androidgateway.data

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.gateways.meshtastic.MeshLogEvent
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticDirectRelay
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticDirectRelayResult
import org.junit.Assert.*
import org.junit.Test

class MeshtasticInboxRepositoryTest {
    private val contacts = mutableListOf<Contact>()
    private val messages = mutableListOf<Message>()
    private val dao = requireNotNull(
        GatewayDao::class.java.cast(
            Proxy.newProxyInstance(
                GatewayDao::class.java.classLoader,
                arrayOf(GatewayDao::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "findRegistrationCandidate" ->
                        contacts.filter { it.meshtasticNodeId == args?.get(3) }
                    "findContactsByRawHandle" -> contacts.filter { it.ehnHandle == args?.get(0) }
                    "insertContact" -> {
                        contacts.add(requireNotNull(Contact::class.java.cast(args?.firstOrNull())))
                        Unit
                    }
                    "insertConversation" -> 0L
                    "insertMessage" -> {
                        messages.add(requireNotNull(Message::class.java.cast(args?.firstOrNull())))
                        Unit
                    }
                    "findMeshtasticInboxPacket" -> messages.firstOrNull {
                        it.isEhnTraffic && it.sourceAddress == args?.get(0) &&
                            it.protocolMessageId == args?.get(1)
                    }
                    else -> error("Unexpected DAO call ${method.name}")
                }
            },
        ),
    )
    private val repository = MeshtasticInboxRepository(dao)
    private val registration = MeshLogEvent(
        kind = "TEXT_RX",
        detail = "ch=1 | ReGiStEr",
        source = "!1234abcd",
        destination = "!a1b2c3d4",
        packetId = "123",
        text = " \nReGiStEr \n",
        isDirectToLocalNode = true,
    )

    @Test
    fun directedRegisterCreatesDisabledUnverifiedMeshContactAndDiagnosticLog() = runBlocking {
        repository.record(registration)
        val contact = contacts.single()
        assertEquals("!1234abcd", contact.meshtasticNodeId)
        assertEquals(ContactTransport.MESHTASTIC, contact.transport)
        assertEquals("PENDING_REVIEW", contact.reviewStatus)
        assertFalse(contact.enabled)
        assertFalse(contact.verified)
        assertNull(contact.aprsAddress)
        assertNull(contact.smsNumber)
        assertNull(contact.rcsName)
        assertFalse(contact.smsEnabled)
        assertTrue(contact.gatewayEnabled)
        contact.validateSingleTransport()
        val log = messages.single()
        assertEquals("REGISTRATION_PENDING", log.state)
        assertEquals("123", log.protocolMessageId)
        assertTrue(log.body.contains("manual approval"))
        assertFalse(log.isEhnTraffic)
    }

    @Test
    fun repeatedRegistersNeverDuplicateResetOrReenableExistingContacts() = runBlocking {
        repository.record(registration)
        val pending = contacts.single()
        repository.record(registration.copy(packetId = "124"))
        assertEquals(listOf(pending), contacts)
        val approved = pending.copy(
            displayName = "Operator supplied name",
            ehnHandle = "field-operator",
            reviewStatus = "APPROVED",
            enabled = true,
            verified = true,
        )
        contacts[0] = approved
        repository.record(registration)
        assertEquals(listOf(approved), contacts)
        contacts[0] = approved.copy(enabled = false)
        repository.record(registration)
        assertEquals(listOf(approved.copy(enabled = false)), contacts)
        assertTrue(messages.last().body.contains("existing contact unchanged"))
    }

    @Test
    fun broadcastRegisterIsLoggedWithDirectMessageInstructionsButCreatesNoContact() = runBlocking {
        repository.record(registration.copy(destination = "broadcast", isDirectToLocalNode = false))
        assertTrue(contacts.isEmpty())
        assertEquals("REGISTRATION_IGNORED", messages.single().state)
        assertTrue(messages.single().body.contains("send a direct message"))
    }

    @Test
    fun onlyExactDecodedTextCommandRegistersAndOtherTrafficRemainsLogged() = runBlocking {
        for (text in listOf<String?>("register me", "@operator register", "hello", "", null)) {
            repository.record(registration.copy(text = text))
        }
        repository.record(registration.copy(kind = "PORT_6_RX", text = "register"))
        assertTrue(contacts.isEmpty())
        assertEquals(6, messages.size)
        assertFalse(messages.any { it.state == "REGISTRATION_PENDING" })
    }

    private fun approveSender() {
        contacts.add(
            Contact("sender", "Field operator", ehnHandle = "field", verified = true,
                createdAt = 0, updatedAt = 0)
                .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd"),
        )
    }

    private fun textEvent(text: String, packetId: String = "200") = registration.copy(
        text = text, detail = "ch=1 | $text", packetId = packetId,
        channelIndex = 1, isFromRemoteNode = true,
    )

    @Test
    fun approvedDirectTextAppearsInInboxOnceAndKeepsDiagnosticLog() = runBlocking {
        approveSender()
        val event = textEvent("hello")
        assertNotNull(repository.record(event))
        assertNull(repository.record(event))
        assertTrue(messages.joinToString { it.body }, messages.any { it.isEhnTraffic })
        val inbox = messages.single { it.isEhnTraffic }
        assertEquals("hello", inbox.body)
        assertEquals("DIRECT", inbox.conversationScope)
        assertEquals("mesh:sender", inbox.conversationId)
        assertEquals("RECEIVED", inbox.state)
        assertEquals(2, messages.count { !it.isEhnTraffic })
        assertTrue(messages.last().body.contains("Duplicate packet"))
    }

    @Test
    fun receivedMeshRelayIsOnlySubmittedOnceForRepeatedPacket() = runBlocking {
        approveSender()
        contacts.add(
            Contact("nas", "Nas", ehnHandle = "nas", verified = true, createdAt = 0, updatedAt = 0)
                .withTransportEndpoint(ContactTransport.MESHTASTIC, "!87654321"),
        )
        val sent = mutableListOf<String>()
        val relay = MeshtasticDirectRelay(dao) { _, _, _, _, _, text ->
            sent.add(text)
            Result.success(Unit)
        }
        val event = textEvent("@nas hello")
        val inbound = requireNotNull(repository.record(event))
        assertEquals(MeshtasticDirectRelayResult.Written, relay.relay(event, inbound))
        assertNull(repository.record(event))
        assertEquals(listOf("@field: hello"), sent)
    }

    @Test
    fun plainAndAmpersandTextOnConfiguredChannelShareLocalGroup() = runBlocking {
        approveSender()
        for ((index, text) in listOf("plain group text", "& explicit group text", "&field named group text").withIndex()) {
            repository.record(
                textEvent(text, (200 + index).toString()).copy(
                    destination = "broadcast", isDirectToLocalNode = false,
                ),
                defaultGroup = "FIELD",
            )
        }
        val inbox = messages.filter { it.isEhnTraffic }
        assertEquals(listOf("plain group text", "explicit group text", "named group text"), inbox.map { it.body })
        assertTrue(inbox.all { it.conversationScope == "GROUP" && it.groupKey == "FIELD" })
    }

    @Test
    fun explicitUserOverridesGroupAndInvalidTargetsNeverBecomeGroupTraffic() = runBlocking {
        approveSender()
        for ((index, text) in listOf("@other direct text", "@ malformed", "#weather 20C").withIndex()) {
            repository.record(textEvent(text, (300 + index).toString()).copy(
                destination = "broadcast", isDirectToLocalNode = false,
            ))
        }
        val inbox = messages.single { it.isEhnTraffic }
        assertEquals("DIRECT", inbox.conversationScope)
        assertEquals("@other", inbox.destinationAddress)
        assertEquals("direct text", inbox.body)
        assertTrue(messages.last().body.contains("Sink handling"))
    }

    @Test
    fun senderLabelsRemainTextAndDoNotOverrideNodeIdentityOrChannelScope() = runBlocking {
        approveSender()
        repository.record(textEvent("@field: hello", "400"))
        repository.record(textEvent("@field: group hello", "401").copy(
            destination = "broadcast", isDirectToLocalNode = false,
        ))
        val inbox = messages.filter { it.isEhnTraffic }
        assertEquals(listOf("DIRECT", "GROUP"), inbox.map { it.conversationScope })
        assertEquals(listOf("@field: hello", "@field: group hello"), inbox.map { it.body })
        assertTrue(inbox.all { it.sourceAddress == "!1234abcd" })
        repository.record(textEvent("@field: unknown sender", "402").copy(source = "!87654321"))
        repository.record(textEvent("@field: ", "403"))
        assertEquals(2, messages.count { it.isEhnTraffic })
    }

    @Test
    fun otherChannelsSelfTrafficAndUnapprovedSendersRemainLogOnly() = runBlocking {
        approveSender()
        val group = textEvent("group text").copy(destination = "broadcast", isDirectToLocalNode = false)
        repository.record(group.copy(channelIndex = 2))
        repository.record(group.copy(isFromRemoteNode = false))
        repository.record(group.copy(kind = "TELEMETRY_RX", text = null))
        contacts[0] = contacts[0].copy(enabled = false)
        repository.record(group)
        contacts[0] = contacts[0].copy(enabled = true, reviewStatus = "PENDING_REVIEW")
        repository.record(group)
        assertFalse(messages.any { it.isEhnTraffic })
    }
}
