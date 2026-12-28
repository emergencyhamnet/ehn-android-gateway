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

class SmsMeshtasticRelayTest {
    private val source = Contact("s", "Sender", ehnHandle = "sender", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.SMS, "+15555550100", "Sender")
    private val destination = Contact("d", "Mesh", ehnHandle = "mesh", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
    private var target = destination
    private val receipts = mutableListOf<SmsMeshRelayReceipt>()
    private val sends = mutableListOf<String>()
    private var sendResult: Result<Unit> = Result.success(Unit)
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "findContactsByName" -> if (args?.get(0) == "mesh") listOf(target) else emptyList<Contact>()
                "reserveSmsMeshRelay" -> {
                    val receipt = requireNotNull(SmsMeshRelayReceipt::class.java.cast(args?.get(0)))
                    val since = args?.get(1) as Long
                    if (receipts.any { it.eventKey == receipt.eventKey ||
                        (it.contactId == receipt.contactId && it.bodyHash == receipt.bodyHash && it.receivedAt >= since) }) {
                        false
                    } else {
                        receipts.add(receipt)
                        true
                    }
                }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val relay = SmsMeshtasticRelay(dao) { _, _, text ->
        sends.add(text)
        sendResult
    }

    private suspend fun attempt(
        source: Contact,
        body: String,
        gateway: String,
        timestamp: Long?,
        now: Long,
        eventKey: String = "$now|$body",
    ) = relay.relay(source, body, gateway, timestamp, false, now, eventKey)

    @Test
    fun approvedDirectMessageSendsOnceAndSuppressesRepeatedIdenticalInput() = runBlocking {
        assertEquals(SmsMeshRelayResult.UsbWritten, attempt(source, "@mesh hello", "MESHTASTIC", null, 100_000))
        assertEquals(listOf("@sender: hello"), sends)
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", 100_001, 100_001) is SmsMeshRelayResult.Blocked)
        assertEquals(1, sends.size)
        assertEquals(SmsMeshRelayResult.UsbWritten, attempt(source, "@mesh hello", "MESHTASTIC", null, 160_001))
        assertEquals(2, sends.size)
    }

    @Test
    fun unapprovedStaleAndOversizedMessagesNeverSubmit() = runBlocking {
        assertTrue(attempt(source.copy(verified = false), "@mesh hello", "MESHTASTIC", null, 100_000) is SmsMeshRelayResult.Blocked)
        target = destination.copy(reviewStatus = "PENDING_REVIEW")
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", null, 100_000) is SmsMeshRelayResult.Blocked)
        target = destination
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", 39_999, 100_000) is SmsMeshRelayResult.Blocked)
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", 100_001, 100_000) is SmsMeshRelayResult.Blocked)
        assertTrue(attempt(source, "@mesh ${"é".repeat(115)}", "MESHTASTIC", null, 100_000) is SmsMeshRelayResult.Blocked)
        assertTrue(relay.relay(source, "@mesh hello", "MESHTASTIC", 100_000, true, 100_000, "existing") is SmsMeshRelayResult.Blocked)
        assertTrue(sends.isEmpty())
        assertTrue(receipts.isEmpty())
    }

    @Test
    fun existingNotificationStatusExplainsItWasSkippedWithoutMaskingOtherFailures() {
        val existing = requireNotNull(smsMeshSourceProblem(source, null, true, 100_000))
        val detail = relayBlockedDetail("Group", existing)
        assertEquals("Existing SMS notification skipped on reconnect to avoid replay; original relay status unknown.", detail)
        val status = SmsState(lastEvent = "SMS permissions enabled")
        assertEquals(status, status.withRelayStatus(detail, existing))
        val unapproved = requireNotNull(smsMeshSourceProblem(source.copy(verified = false), null, false, 100_000))
        val failure = relayBlockedDetail("Group", unapproved)
        assertTrue(failure.startsWith("Group relay blocked:"))
        assertEquals(failure, status.withRelayStatus(failure, unapproved).lastEvent)
        assertEquals("SMS relay USB write completed.", status.withRelayStatus("SMS relay USB write completed.", null).lastEvent)
    }

    @Test
    fun groupsOtherGatewaysAndSmsDestinationsDoNotUseMeshRelay() = runBlocking {
        assertEquals(SmsMeshRelayResult.NotApplicable, attempt(source, "& hello", "MESHTASTIC", null, 100_000))
        assertEquals(SmsMeshRelayResult.NotApplicable, attempt(source, "@mesh hello", "APRS", null, 100_000))
        target = source
        assertEquals(SmsMeshRelayResult.NotApplicable, attempt(source, "@mesh hello", "MESHTASTIC", null, 100_000))
        assertTrue(sends.isEmpty())
    }

    @Test
    fun failedSubmissionIsUncertainAndNotRetried() = runBlocking {
        sendResult = Result.failure(IllegalStateException("USB write failed"))
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", null, 100_000) is SmsMeshRelayResult.Uncertain)
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", null, 100_001) is SmsMeshRelayResult.Blocked)
        assertEquals(1, sends.size)
    }

    @Test
    fun repeatedSameEventDoesNotReplayAfterDuplicateWindow() = runBlocking {
        assertEquals(SmsMeshRelayResult.UsbWritten, attempt(source, "@mesh hello", "MESHTASTIC", null, 100_000, "same-event"))
        assertTrue(attempt(source, "@mesh hello", "MESHTASTIC", null, 200_000, "same-event") is SmsMeshRelayResult.Blocked)
        assertEquals(1, sends.size)
    }
}
