package org.emergencyham.androidgateway.sms

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.DeliveryAttempt
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.emergencyham.androidgateway.gateways.meshtastic.MeshLogEvent
import org.junit.Assert.*
import org.junit.Test

class MeshtasticSmsRelayTest {
    private val source = Contact("mesh", "Mesh", ehnHandle = "lilygo", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
    private val destination = Contact("sms", "SMS", ehnHandle = "burner", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.SMS, "+15555550100")
    private var sender = source
    private var target = destination
    private val submitted = mutableListOf<Pair<String, String>>()
    private var sendResult: Result<Unit> = Result.success(Unit)
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "findContactsByName" -> if (args?.get(0) == "burner") listOf(target) else emptyList<Contact>()
                "findRegistrationCandidate" -> if (args?.get(3) == sender.meshtasticNodeId) listOf(sender) else emptyList<Contact>()
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val relay = MeshtasticSmsRelay(dao) { number, text ->
        submitted.add(number to text)
        sendResult
    }
    private val event = MeshLogEvent(
        kind = "TEXT_RX", detail = "", source = "!1234abcd", destination = "!abcd1234",
        packetId = "42", text = "@burner hello", isDirectToLocalNode = true, isFromRemoteNode = true,
    )
    private val inbound = Message(
        id = "m", conversationId = "c", direction = "INBOUND", sourceTransport = "MESHTASTIC",
        sourceAddress = "!1234abcd", destinationTransport = "LOCAL", destinationAddress = "@burner",
        body = "hello", protocolMessageId = "42", state = "RECEIVED", createdAt = 0, updatedAt = 0,
    )

    @Test
    fun relaysEligibleDirectTextWithSenderIdentity() = runBlocking {
        assertEquals(MeshSmsRelayResult.Submitted, relay.relay(event, inbound))
        assertEquals(listOf("+15555550100" to "@lilygo: hello"), submitted)
    }

    @Test
    fun unapprovedContactsAndMissingPacketIdDoNotSend() = runBlocking {
        sender = source.copy(verified = false)
        assertTrue(relay.relay(event, inbound) is MeshSmsRelayResult.Blocked)
        sender = source
        target = destination.copy(reviewStatus = "PENDING_REVIEW")
        assertTrue(relay.relay(event, inbound) is MeshSmsRelayResult.Blocked)
        target = destination
        assertTrue(relay.relay(event, inbound.copy(protocolMessageId = null)) is MeshSmsRelayResult.Blocked)
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun broadcastGroupAndSenderLabelAreNotForwarded() = runBlocking {
        assertEquals(MeshSmsRelayResult.NotApplicable, relay.relay(event.copy(isDirectToLocalNode = false), inbound))
        assertEquals(MeshSmsRelayResult.NotApplicable, relay.relay(event.copy(text = "& hello"), inbound))
        assertEquals(MeshSmsRelayResult.NotApplicable, relay.relay(event.copy(text = "@burner: hello"), inbound))
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun failedSmsSubmissionDoesNotClaimDelivery() = runBlocking {
        sendResult = Result.failure(IllegalStateException("unknown"))
        assertTrue(relay.relay(event, inbound) is MeshSmsRelayResult.Uncertain)
        assertEquals(1, submitted.size)
    }

    @Test
    fun multipartStatusRequiresEveryPartAndDoesNotRegressOnLateSentCallback() {
        fun attempt(part: Int, outcome: String) = DeliveryAttempt(
            id = "$part-$outcome", messageId = "m", transport = "SMS",
            attemptNumber = part, outcome = outcome, attemptedAt = 0,
        )
        val firstDelivered = listOf(attempt(1, "DELIVERED"))
        assertEquals("SUBMITTING", aggregateSmsStatus(2, firstDelivered))
        assertEquals("SUBMITTED", aggregateSmsStatus(2, firstDelivered + attempt(2, "SUBMITTED")))
        val bothDelivered = firstDelivered + attempt(2, "DELIVERED")
        assertEquals("DELIVERED", aggregateSmsStatus(2, bothDelivered + attempt(1, "SUBMITTED")))
        assertEquals("FAILED", aggregateSmsStatus(2, firstDelivered + attempt(2, "FAILED")))
        assertEquals("UNCERTAIN", aggregateSmsStatus(2, firstDelivered + attempt(2, "UNCERTAIN")))
    }
}
