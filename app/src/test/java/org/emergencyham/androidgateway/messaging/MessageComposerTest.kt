package org.emergencyham.androidgateway.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.withTransportEndpoint

class MessageComposerTest {
    @Test
    fun manualInboxTextIdentifiesTheGatewayAndPreservesTheBody() {
        assertEquals("@burner: hello", formatManualEhnMessage("burner", "hello").getOrThrow())
        assertEquals("@lilygo: @steve hello", formatManualEhnMessage("lilygo", "@steve hello").getOrThrow())
        assertTrue(formatManualEhnMessage("", "hello").exceptionOrNull()?.message.orEmpty().contains("Settings"))
        assertTrue(formatManualEhnMessage("@burner", "hello").isFailure)
        assertTrue(formatManualEhnMessage("bad name", "hello").isFailure)
    }

    @Test
    fun manualGroupSmsUsesGroupSenderMarkerWithoutChangingTheBody() {
        val radioText = formatManualEhnMessage("ehn", "test from basestation").getOrThrow()
        assertEquals("&ehn: test from basestation", formatManualGroupSms(radioText).getOrThrow())
        assertEquals("@ehn: test from basestation", radioText)
        assertEquals("&N0CALL-5: @other: hello\nagain", formatManualGroupSms("@N0CALL-5: @other: hello\nagain").getOrThrow())
        assertTrue(formatManualGroupSms("missing sender").isFailure)
    }

    @Test
    fun manualMeshPrefixCountsTowardTheUtf8LimitWithoutTruncation() = runBlocking {
        val composer = composer()
        val exact = formatManualEhnMessage("burner", "\u00e9".repeat(112)).getOrThrow()
        val send = composer.resolveMeshInboxSend("&", exact, 1, "", 0, listOf(0, 1)).getOrThrow()
        assertEquals(233, send.text.toByteArray(Charsets.UTF_8).size)
        assertEquals(exact, send.text)
        val oversize = formatManualEhnMessage("burner", "\u00e9".repeat(113)).getOrThrow()
        assertTrue(composer.resolveMeshInboxSend("&", oversize, 1, "", 0, listOf(0, 1)).isFailure)
    }

    @Test
    fun receiveOnlyMeshtasticBlocksGatewayRoutesButPreservesSmsRoutes() = runBlocking {
        val contact = Contact(
            id = "test-contact",
            displayName = "Test",
            ehnHandle = "test",
            aprsAddress = "N0CALL",
            createdAt = 0,
            updatedAt = 0,
        )
        val inactiveAprs = composer(contact).resolveRoute("@test", "MESHTASTIC")
        assertTrue(inactiveAprs.isFailure)
        assertTrue(inactiveAprs.exceptionOrNull()?.message.orEmpty().contains("unavailable"))
        val meshContact = contact.withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
        val meshResult = composer(meshContact).resolveRoute("@test", "MESHTASTIC")
        assertTrue(meshResult.exceptionOrNull()?.message.orEmpty().contains("Gateway > Status > Send"))
        assertTrue(composer(meshContact).resolveRoute("@test", "APRS").isFailure)
        val smsResult = composer(contact.withTransportEndpoint(ContactTransport.SMS, "+15555550100"))
            .resolveRoute("@test", "MESHTASTIC").getOrThrow()
        assertEquals("SMS", smsResult.route)
        assertEquals("+15555550100", smsResult.endpointAddress)
        assertEquals("APRS", composer(contact).resolveRoute("@test", "APRS").getOrThrow().route)
    }

    @Test
    fun groupRoutingSkipsInactiveGatewayContactsWithoutBlockingSms() = runBlocking {
        val base = Contact("member", "Member", ehnHandle = "member", createdAt = 0, updatedAt = 0)
        val sms = base.withTransportEndpoint(ContactTransport.SMS, "+15555550100")
        val aprs = base.copy(id = "aprs").withTransportEndpoint(ContactTransport.APRS, "N0CALL")
        val mesh = base.copy(id = "mesh").withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
        val composer = composer(sms, aprs, mesh)
        val aprsRoutes = composer.resolveGroupRoutes("&", "APRS").getOrThrow()
        assertEquals(listOf("SMS", "APRS"), aprsRoutes.map { it.route })
        val smsOnly = composer(sms, aprs).resolveGroupRoutes("&", "MESHTASTIC").getOrThrow()
        assertEquals(listOf("SMS"), smsOnly.map { it.route })
        val meshGroup = composer.resolveGroupRoutes("&", "MESHTASTIC")
        assertTrue(meshGroup.exceptionOrNull()?.message.orEmpty().contains("Gateway > Status > Send"))
    }

    private fun composer(vararg records: Contact): MessageComposer {
        val dao = GatewayDao::class.java.cast(
            Proxy.newProxyInstance(
                GatewayDao::class.java.classLoader,
                arrayOf(GatewayDao::class.java),
            ) { _, method, _ ->
                check(method.name in setOf("findContactsByName", "listDefaultGroupMembers")) {
                    "Unexpected DAO call ${method.name}"
                }
                records.toList()
            },
        )
        return MessageComposer(requireNotNull(dao))
    }

    @Test
    fun bareAmpersandSelectsDefaultGroup() {
        val parsed = parseEhnMessage("& arrived safely").getOrThrow()

        assertEquals("&", parsed.recipientToken)
        assertEquals(MessageScope.GROUP, parsed.scope)
        assertEquals("arrived safely", parsed.body)
    }

    @Test
    fun namedGroupsAndSinksRetainTheirIdentifier() {
        assertEquals("&field1", parseEhnMessage("&field1 ready").getOrThrow().recipientToken)
        assertEquals("#weather", parseEhnMessage("#weather 24C").getOrThrow().recipientToken)
        assertEquals(MessageScope.SINK, parseEhnMessage("#weather 24C").getOrThrow().scope)
    }

    @Test
    fun directAndBareNonGroupTargetsRequireIdentifiers() {
        assertTrue(parseEhnMessage("@ hello").isFailure)
        assertTrue(parseEhnMessage("# hello").isFailure)
        assertTrue(parseEhnMessage("@bad/name hello").isFailure)
        assertTrue(parseEhnMessage("hello").isFailure)
    }

    @Test
    fun manualMeshDirectUsesPrimaryWithoutEnablingAutomaticRelayRoutes() = runBlocking {
        val contact = Contact("mesh", "Field", ehnHandle = "field", verified = true,
            createdAt = 0, updatedAt = 0)
            .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
        val composer = composer(contact)
        val send = composer.resolveMeshInboxSend("@field", "hello", 1, "", 0, listOf(0, 1)).getOrThrow()
        assertTrue(send is MeshInboxSend.Direct)
        assertEquals(0, send.channel)
        assertEquals("hello", send.text)
        assertTrue(composer.resolveRoute("@field", "MESHTASTIC").isFailure)
        assertTrue(composer.resolveGroupRoutes("&", "MESHTASTIC").isFailure)
        assertTrue(composer.resolveMeshInboxSend("@field", "hello", 1, "", null, listOf(1)).isFailure)
        assertTrue(composer.resolveMeshInboxSend("@field", "hello", 1, "", 0, listOf(0), "!1234abcd").isFailure)
    }

    @Test
    fun manualLocalMeshGroupNeedsNoContactsAndUsesOnlyConfiguredChannel() = runBlocking {
        val composer = composer()
        val send = composer.resolveMeshInboxSend("&", "hello", 1, "FIELD", 0, listOf(0, 1)).getOrThrow()
        assertTrue(send is MeshInboxSend.Group)
        assertEquals(1, send.channel)
        assertTrue(composer.resolveMeshInboxSend("&FIELD", "hello", 1, "FIELD", 0, listOf(0, 1)).isSuccess)
        assertTrue(composer.resolveMeshInboxSend("&other", "hello", 1, "FIELD", 0, listOf(0, 1)).isFailure)
        assertTrue(composer.resolveMeshInboxSend("&", "hello", 2, "", 0, listOf(0, 1)).isFailure)
        assertTrue(composer.resolveMeshInboxSend("&", "\u00e9".repeat(117), 1, "", 0, listOf(0, 1)).isFailure)
    }

    @Test
    fun manualMeshDirectRejectsPendingDisabledAndGroupOnlyContacts() = runBlocking {
        val contact = Contact("mesh", "Field", ehnHandle = "field", verified = true,
            createdAt = 0, updatedAt = 0)
            .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
        for (record in listOf(contact.copy(enabled = false), contact.copy(verified = false),
            contact.copy(reviewStatus = "PENDING_REVIEW"), contact.copy(messagingMode = "GROUP"))) {
            assertTrue(composer(record).resolveMeshInboxSend("@field", "hello", 1, "", 0, listOf(0, 1)).isFailure)
        }
    }
}

