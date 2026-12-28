package org.emergencyham.androidgateway.gateways.meshtastic

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.junit.Assert.*
import org.junit.Test

class MeshtasticDirectRelayTest {
    private val source = Contact("mary", "Mary", ehnHandle = "mary", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
    private val destination = Contact("nas", "Nas", ehnHandle = "nas", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.MESHTASTIC, "!abcd1234")
    private var contacts = listOf(source, destination)
    private val sent = mutableListOf<List<String>>()
    private var result: Result<Unit> = Result.success(Unit)
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "findContactsByRawHandle" -> contacts.filter { it.ehnHandle == args!![0] }
                "findRegistrationCandidate" -> contacts.filter { it.meshtasticNodeId == args!![3] }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val relay = MeshtasticDirectRelay(dao) { sourceId, sourceNode, handle, id, node, text ->
        sent.add(listOf(sourceId, sourceNode, handle, id, node, text))
        result
    }
    private val event = MeshLogEvent(
        kind = "TEXT_RX", detail = "", source = "!1234abcd", destination = "!fedcba98",
        packetId = "42", text = "@nas hello", isDirectToLocalNode = true, isFromRemoteNode = true,
    )
    private val inbound = Message(
        id = "m", conversationId = "c", direction = "INBOUND", sourceTransport = "MESHTASTIC",
        sourceAddress = "!1234abcd", destinationTransport = "LOCAL", destinationAddress = "@nas",
        body = "hello", protocolMessageId = "42", state = "RECEIVED", createdAt = 0, updatedAt = 0,
    )

    @Test
    fun relaysAddressedTextWithVerifiedSender() = runBlocking {
        assertEquals(MeshtasticDirectRelayResult.Written, relay.relay(event, inbound))
        assertEquals(listOf(listOf("mary", "!1234abcd", "mary", "nas", "!abcd1234", "@mary: hello")), sent)
    }

    @Test
    fun rejectsUnsafeRecipientsSourcesAndPackets() = runBlocking {
        for (target in listOf(
            destination.copy(verified = false), destination.copy(enabled = false),
            destination.copy(gatewayEnabled = false), destination.copy(reviewStatus = "PENDING_REVIEW"),
        )) {
            contacts = listOf(source, target)
            assertTrue(relay.relay(event, inbound) is MeshtasticDirectRelayResult.Blocked)
        }
        contacts = listOf(source.copy(verified = false), destination)
        assertTrue(relay.relay(event, inbound) is MeshtasticDirectRelayResult.Blocked)
        contacts = listOf(source, destination, destination.copy(id = "duplicate", ehnHandle = "other"))
        assertTrue(relay.relay(event, inbound) is MeshtasticDirectRelayResult.Blocked)
        contacts = listOf(source, destination)
        assertTrue(relay.relay(event, inbound.copy(protocolMessageId = null)) is MeshtasticDirectRelayResult.Blocked)
        assertTrue(relay.relay(event.copy(text = "@mary hello"), inbound) is MeshtasticDirectRelayResult.Blocked)
        assertTrue(relay.relay(event.copy(text = "@nas ${"x".repeat(233)}"), inbound) is MeshtasticDirectRelayResult.Blocked)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun doesNotForwardBroadcastsSenderLabelsOrFailedWritesAsSuccess() = runBlocking {
        assertEquals(MeshtasticDirectRelayResult.NotApplicable, relay.relay(event.copy(isDirectToLocalNode = false), inbound))
        assertEquals(MeshtasticDirectRelayResult.NotApplicable, relay.relay(event.copy(text = "@nas: hello"), inbound))
        result = Result.failure(IllegalStateException("unknown"))
        assertTrue(relay.relay(event, inbound) is MeshtasticDirectRelayResult.Uncertain)
        assertEquals(1, sent.size)
    }
}
