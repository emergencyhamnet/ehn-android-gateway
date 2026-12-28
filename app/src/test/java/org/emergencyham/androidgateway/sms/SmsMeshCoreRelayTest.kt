package org.emergencyham.androidgateway.sms

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.SmsMeshRelayReceipt
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.junit.Assert.*
import org.junit.Test

class SmsMeshCoreRelayTest {
    private val source = Contact("s", "Sender", ehnHandle = "sender", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.SMS, "+15555550100", "Sender")
    private val destination = Contact("d", "MeshCore", ehnHandle = "mesh", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.MESHCORE, "ab".repeat(32))
    private var target = destination
    private val receipts = mutableListOf<SmsMeshRelayReceipt>()
    private val sent = mutableListOf<String>()
    private var sendResult: Result<Unit> = Result.success(Unit)
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "findContactsByName" -> if (args!![0] == "mesh") listOf(target) else emptyList<Contact>()
                "reserveSmsMeshRelay" -> {
                    val receipt = args!![0] as SmsMeshRelayReceipt
                    val since = args[1] as Long
                    if (receipts.any {
                        it.eventKey == receipt.eventKey ||
                            (it.contactId == receipt.contactId && it.bodyHash == receipt.bodyHash && it.receivedAt >= since)
                    }) false else { receipts.add(receipt); true }
                }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val relay = SmsMeshDirectRelay(dao, ContactTransport.MESHCORE) { _, _, text ->
        sent.add(text)
        sendResult
    }

    private suspend fun send(
        body: String = "@mesh hello",
        sender: Contact = source,
        gateway: String = "MESHCORE",
        timestamp: Long? = null,
        existing: Boolean = false,
        now: Long = 100_000,
        eventKey: String = "$now|$body",
    ) = relay.relay(sender, body, gateway, timestamp, existing, now, eventKey)

    @Test
    fun relaysApprovedDirectOnceAndReportsOnlyLocalAcceptance() = runBlocking {
        assertEquals(SmsMeshRelayResult.NodeAccepted, send(eventKey = "event"))
        assertEquals(listOf("@sender: hello"), sent)
        assertTrue(send(now = 100_001) is SmsMeshRelayResult.Blocked)
        assertTrue(send(now = 200_000, eventKey = "event") is SmsMeshRelayResult.Blocked)
        assertEquals(1, sent.size)
    }

    @Test
    fun rejectsUnapprovedContactsStaleReplayAndInvalidText() = runBlocking {
        assertTrue(send(sender = source.copy(verified = false)) is SmsMeshRelayResult.Blocked)
        target = destination.copy(reviewStatus = "PENDING_REVIEW")
        assertTrue(send() is SmsMeshRelayResult.Blocked)
        target = destination
        assertTrue(send(timestamp = 39_999) is SmsMeshRelayResult.Blocked)
        assertTrue(send(timestamp = 100_001) is SmsMeshRelayResult.Blocked)
        assertTrue(send(existing = true) is SmsMeshRelayResult.Blocked)
        assertTrue(send(body = "@mesh caf\u00e9") is SmsMeshRelayResult.Blocked)
        assertTrue(send(body = "@mesh ${"x".repeat(125)}") is SmsMeshRelayResult.Blocked)
        assertTrue(sent.isEmpty())
        assertTrue(receipts.isEmpty())
        assertEquals(SmsMeshRelayResult.NodeAccepted, send(body = "@mesh ${"x".repeat(124)}"))
        assertEquals(133, sent.single().length)
    }

    @Test
    fun groupOtherGatewayAndOtherTransportsAreNotMeshCoreRelay() = runBlocking {
        assertEquals(SmsMeshRelayResult.NotApplicable, send(body = "& hello"))
        assertEquals(SmsMeshRelayResult.NotApplicable, send(gateway = "MESHTASTIC"))
        target = source
        assertEquals(SmsMeshRelayResult.NotApplicable, send())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun failedSubmissionIsUncertainAndNeverAutomaticallyRetried() = runBlocking {
        sendResult = Result.failure(IllegalStateException("Disconnected"))
        assertTrue(send() is SmsMeshRelayResult.Uncertain)
        assertTrue(send(now = 100_001) is SmsMeshRelayResult.Blocked)
        assertEquals(1, sent.size)
    }

    @Test
    fun sourceIsRecheckedBeforeSubmission() {
        validateSmsMeshRelaySource(source, "s", "+15555550100", "sender")
        validateSmsMeshRelaySource(source, "s", "sender", "sender")
        for (invalid in listOf(
            null, source.copy(enabled = false), source.copy(verified = false),
            source.copy(reviewStatus = "PENDING_REVIEW"), source.copy(smsEnabled = false),
            source.copy(ehnHandle = "changed"), source.copy(smsNumber = "+15555550101"),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                validateSmsMeshRelaySource(invalid, "s", "+15555550100", "sender")
            }
        }
    }
}
