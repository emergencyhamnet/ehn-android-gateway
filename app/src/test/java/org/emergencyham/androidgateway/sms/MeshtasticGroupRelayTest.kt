package org.emergencyham.androidgateway.sms

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.SmsMeshRelayReceipt
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.emergencyham.androidgateway.gateways.meshtastic.MeshLogEvent
import org.junit.Assert.*
import org.junit.Test

class MeshtasticGroupRelayTest {
    private val smsSource = sms("sender", "+15555550100")
    private val smsRecipient = sms("recipient", "+15555550101")
    private val meshSource = Contact("mesh", "Mesh", ehnHandle = "mesh", verified = true, createdAt = 0, updatedAt = 0)
        .withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
    private val contacts = mutableListOf(smsSource, smsRecipient, meshSource)
    private val receipts = mutableListOf<SmsMeshRelayReceipt>()
    private val smsSent = mutableListOf<Pair<String, String>>()
    private val meshSent = mutableListOf<String>()
    private var meshResult: Result<Unit> = Result.success(Unit)
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "listDefaultGroupMembers" -> contacts.toList()
                "getContact" -> contacts.firstOrNull { it.id == args?.get(0) }
                "findRegistrationCandidate" -> contacts.filter { it.meshtasticNodeId == args?.get(3) }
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
    private val fanout = GroupSmsFanout(dao) { number, text, _ ->
        smsSent.add(number to text)
        if (number.endsWith("103")) Result.failure(IllegalStateException("SMS failed")) else Result.success(Unit)
    }
    private val smsGroup = SmsMeshGroupRelay(
        dao,
        broadcast = { _, text -> meshSent.add(text); meshResult },
        fanout = { text, group, source -> fanout.send(text, group, source) },
    )
    private val meshGroup = MeshtasticGroupSmsRelay(dao) { text, group, source ->
        fanout.send(text, group, source)
    }
    private val event = MeshLogEvent(
        kind = "TEXT_RX", detail = "", source = "!1234abcd", destination = "broadcast",
        packetId = "42", text = "hello", channelIndex = 1, isFromRemoteNode = true,
    )
    private val inbound = Message(
        id = "m", conversationId = "group", direction = "INBOUND", sourceTransport = "MESHTASTIC",
        sourceAddress = "!1234abcd", destinationTransport = "LOCAL", destinationAddress = "broadcast",
        body = "hello", protocolMessageId = "42", state = "RECEIVED", createdAt = 0, updatedAt = 0,
        conversationScope = "GROUP", groupKey = "&",
    )

    @Test
    fun smsGroupBroadcastsOnceAndFansOutToOtherEligibleSmsMembers() = runBlocking {
        contacts.add(sms("same-source", "+15555550100"))
        contacts.add(sms("duplicate", "+15555550101"))
        contacts.add(sms("direct-only", "+15555550102").copy(messagingMode = "DIRECT"))
        contacts.add(sms("unverified", "+15555550104").copy(verified = false))
        contacts.add(sms("disabled", "+15555550105").copy(enabled = false))
        val result = smsGroup.relay(smsSource, "& hello", "MESHTASTIC", "", null, false, 100_000, "event")
        assertEquals(SmsMeshGroupResult.Submitted(true, 1, emptyList()), result)
        assertEquals(listOf("@sender: hello"), meshSent)
        assertEquals(listOf("+15555550101" to "@sender: hello"), smsSent)
        assertTrue(smsGroup.relay(smsSource, "& hello", "MESHTASTIC", "", null, false, 100_001, "event") is SmsMeshGroupResult.Blocked)
        assertEquals(1, meshSent.size)
        assertEquals(1, smsSent.size)
    }

    @Test
    fun smsGroupAttemptsSmsEvenIfMeshFailsAndRejectsUnsupportedGroups() = runBlocking {
        meshResult = Result.failure(IllegalStateException("not connected"))
        val result = smsGroup.relay(smsSource, "&field hello", "MESHTASTIC", "FIELD", null, false, 100_000, "event")
        assertTrue(result is SmsMeshGroupResult.Submitted && !result.meshWritten && result.smsSubmitted == 1)
        assertEquals(1, smsSent.size)
        assertTrue(smsGroup.relay(smsSource, "&other hello", "MESHTASTIC", "FIELD", null, false, 101_000, "other") is SmsMeshGroupResult.Blocked)
        assertEquals(1, meshSent.size)
    }

    @Test
    fun smsGroupRejectsStaleAndUnapprovedSourcesWithoutSending() = runBlocking {
        assertTrue(smsGroup.relay(smsSource, "& hello", "MESHTASTIC", "", 0, false, 100_000, "stale") is SmsMeshGroupResult.Blocked)
        assertTrue(smsGroup.relay(smsSource.copy(verified = false), "& hello", "MESHTASTIC", "", null, false, 100_000, "unverified") is SmsMeshGroupResult.Blocked)
        assertTrue(meshSent.isEmpty())
        assertTrue(smsSent.isEmpty())
    }

    @Test
    fun smsGroupCanRelayToMeshCoreAndDoesNotRepeatDuplicateEvents() = runBlocking {
        val relay = SmsMeshGroupRelay(
            dao,
            broadcast = { _, text -> meshSent.add(text); Result.success(Unit) },
            fanout = { text, group, source -> fanout.send(text, group, source) },
            gateway = "MESHCORE",
        )
        assertEquals(
            SmsMeshGroupResult.Submitted(true, 1, emptyList()),
            relay.relay(smsSource, "&field hello", "MESHCORE", "FIELD", null, false, 100_000, "event"),
        )
        assertEquals(listOf("@sender: hello"), meshSent)
        assertEquals(listOf("+15555550101" to "@sender: hello"), smsSent)
        assertTrue(relay.relay(smsSource, "&field hello", "MESHCORE", "FIELD", null, false, 100_001, "event") is SmsMeshGroupResult.Blocked)
        assertEquals(1, meshSent.size)
        assertEquals(1, smsSent.size)
    }

    @Test
    fun disabledMeshCoreGroupDoesNotBroadcastOrSendSms() = runBlocking {
        val relay = SmsMeshGroupRelay(
            dao,
            broadcast = { _, text -> meshSent.add(text); Result.success(Unit) },
            fanout = { text, group, source -> fanout.send(text, group, source) },
            gateway = "MESHCORE",
            disabledReason = "Select a MeshCore group channel.",
        )
        assertTrue(relay.relay(smsSource, "& hello", "MESHCORE", "", null, false, 100_000, "event") is SmsMeshGroupResult.Blocked)
        assertTrue(meshSent.isEmpty())
        assertTrue(smsSent.isEmpty())
        assertTrue(receipts.isEmpty())
    }

    @Test
    fun meshGroupFansOutToSmsWithoutRebroadcastAndBlocksOtherChannelsAndGroups() = runBlocking {
        val result = meshGroup.relay(event, inbound, 1, "")
        assertTrue(result is MeshGroupSmsResult.Submitted && result.outcome.submitted == 2)
        assertEquals(listOf(
            "+15555550100" to "@mesh: hello",
            "+15555550101" to "@mesh: hello",
        ), smsSent)
        assertTrue(meshSent.isEmpty())
        assertEquals(MeshGroupSmsResult.NotApplicable, meshGroup.relay(event.copy(channelIndex = 2), inbound, 1, ""))
        assertEquals(MeshGroupSmsResult.NotApplicable, meshGroup.relay(event, inbound.copy(conversationScope = "DIRECT"), 1, ""))
        assertTrue(meshGroup.relay(event, inbound.copy(groupKey = "OTHER"), 1, "FIELD") is MeshGroupSmsResult.Blocked)
        assertTrue(meshGroup.relay(event, inbound.copy(protocolMessageId = null), 1, "") is MeshGroupSmsResult.Blocked)
    }

    @Test
    fun meshGroupRequiresApprovedSenderAndAcceptsConfiguredAlias() = runBlocking {
        contacts.remove(meshSource)
        contacts.add(meshSource.copy(enabled = false))
        assertTrue(meshGroup.relay(event, inbound.copy(groupKey = "FIELD"), 1, "field") is MeshGroupSmsResult.Blocked)
        assertTrue(smsSent.isEmpty())
        contacts.removeAt(contacts.lastIndex)
        contacts.add(meshSource)
        assertTrue(meshGroup.relay(event, inbound.copy(groupKey = "FIELD"), 1, "field") is MeshGroupSmsResult.Submitted)
    }

    @Test
    fun groupFanoutKeepsOtherRecipientsWhenOneSmsFails() = runBlocking {
        contacts.add(sms("failure", "+15555550103"))
        val result = meshGroup.relay(event, inbound, 1, "")
        assertTrue(result is MeshGroupSmsResult.Submitted && result.outcome.submitted == 2)
        assertEquals(3, smsSent.size)
        assertEquals(1, (result as MeshGroupSmsResult.Submitted).outcome.failures.size)
    }

    private fun sms(id: String, number: String) =
        Contact(id, id, ehnHandle = id, verified = true, createdAt = 0, updatedAt = 0)
            .withTransportEndpoint(ContactTransport.SMS, number)
}
