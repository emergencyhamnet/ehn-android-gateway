package org.emergencyham.androidgateway.gateways.meshtastic

import java.lang.reflect.Proxy
import com.google.protobuf.ByteString
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.*
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive as Proto
import org.emergencyham.androidgateway.transport.*
import org.junit.Assert.*
import org.junit.Test

class MeshtasticTextSenderTest {
    private val approved = Contact(
        "contact", "Field operator", ehnHandle = "field", verified = true, createdAt = 0, updatedAt = 0,
    ).withTransportEndpoint(ContactTransport.MESHTASTIC, "!1234abcd")
    private var contact: Contact? = approved
    private val messages = mutableListOf<Message>()
    private val attempts = mutableListOf<DeliveryAttempt>()
    private var failPersistence = false
    private var contactLookups = 0
    private val dao = requireNotNull(
        GatewayDao::class.java.cast(
            Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
                when (method.name) {
                    "getContact" -> {
                        contactLookups++
                        contact
                    }
                    "insertConversation" -> 0L
                    "insertMessage" -> {
                        check(!failPersistence) { "Synthetic persistence failure" }
                        messages.add(requireNotNull(Message::class.java.cast(args?.firstOrNull())))
                        Unit
                    }
                    "updateMessage" -> {
                        val updated = requireNotNull(Message::class.java.cast(args?.firstOrNull()))
                        messages[messages.indexOfFirst { it.id == updated.id }] = updated
                        Unit
                    }
                    "insertDeliveryAttempt" -> {
                        attempts.add(requireNotNull(DeliveryAttempt::class.java.cast(args?.firstOrNull())))
                        Unit
                    }
                    else -> error("Unexpected DAO call ${method.name}")
                }
            },
        ),
    )
    private val transport = FakeTransport()
    private var now = 0L
    private val key = ByteString.copyFromUtf8("0123456789abcdef")
    private val profile = IntendedMeshtasticConfiguration(
        "Gateway", "EHN", IntendedLoRa(true, 0, 0, 0, 0, 0f, 1, 0, 0f), "EHN", 0, "EHN", key,
    )
    private val session = MeshtasticSession(transport, {}, {}, { now }, profile, 0)
    private val sender = MeshtasticTextSender(dao, session)

    @Test
    fun persistsBeforeUsbAndRecordsOnlyUsbSuccessNotRfDelivery() = runBlocking {
        ready()
        val before = transport.writes.size
        transport.beforeWrite = {
            assertEquals("SUBMITTING", messages.single { it.isEhnTraffic }.state)
        }
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "hello").isSuccess)
        assertEquals(before + 1, transport.writes.size)
        assertEquals("USB_WRITTEN", messages.single { it.isEhnTraffic }.state)
        assertEquals("OUTBOUND", messages.single { !it.isEhnTraffic }.direction)
        assertEquals("TX_USB_WRITTEN", messages.single { !it.isEhnTraffic }.state)
        assertEquals("USB_WRITTEN", attempts.single().outcome)
        assertTrue(messages.last().body.contains("RF delivery is not confirmed"))
    }

    @Test
    fun rejectsPendingDisabledUnverifiedGroupOnlyAndChangedEndpointsWithoutWriting() = runBlocking {
        ready()
        val before = transport.writes.size
        for (record in listOf(
            approved.copy(enabled = false), approved.copy(verified = false),
            approved.copy(reviewStatus = "PENDING_REVIEW"), approved.copy(messagingMode = "GROUP"),
            approved.copy(gatewayEnabled = false), approved.withTransportEndpoint(ContactTransport.SMS, "+15555550100"),
            null,
        )) {
            contact = record
            assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "hello").isFailure)
        }
        contact = approved.copy(meshtasticNodeId = "!1234abce")
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "hello").isFailure)
        assertEquals(before, transport.writes.size)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun immediateRejectionRecordsFailedWithoutRetry() = runBlocking {
        ready()
        val before = transport.writes.size
        transport.reject = true
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "hello").isFailure)
        assertEquals("FAILED", messages.single { it.isEhnTraffic }.state)
        assertEquals(before, transport.writes.size)
        assertEquals(1, attempts.size)
    }

    @Test
    fun revokedSubmissionEligibilityStopsBeforeUsbWrite() = runBlocking {
        ready()
        val before = transport.writes.size
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "hello") { false }.isFailure)
        assertEquals(before, transport.writes.size)
        assertEquals("FAILED", messages.single { it.isEhnTraffic }.state)
    }

    @Test
    fun physicalWriteFailureIsUncertainAndNeverAutomaticallyRetried() = runBlocking {
        ready()
        val before = transport.writes.size
        transport.writeFailure = true
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "hello").isFailure)
        assertEquals("UNCERTAIN", messages.single { it.isEhnTraffic }.state)
        assertEquals(before + 1, transport.writes.size)
        assertEquals("UNCERTAIN", attempts.single().outcome)
    }

    @Test
    fun persistenceFailurePreventsAnyRadioSubmission() = runBlocking {
        ready()
        val before = transport.writes.size
        failPersistence = true
        try {
            sender.sendDirect("contact", "!1234abcd", 0, "hello")
            fail("Expected the persistence failure to propagate")
        } catch (error: IllegalStateException) {
            assertEquals("Synthetic persistence failure", error.message)
        }
        assertEquals(before, transport.writes.size)
    }

    @Test
    fun channelBroadcastNeedsNoContactsAndPersistsOnePacketWithChannelScope() = runBlocking {
        ready()
        contact = null
        val before = transport.writes.size
        transport.beforeWrite = {
            assertEquals("SUBMITTING", messages.single { it.isEhnTraffic }.state)
        }
        assertTrue(sender.sendChannel(0, "channel test").isSuccess)
        assertEquals(0, contactLookups)
        assertEquals(before + 1, transport.writes.size)
        val packet = Proto.ToRadio.parseFrom(transport.writes.last().drop(4).toByteArray()).packet
        assertEquals(-1, packet.to)
        assertEquals(0, packet.channel)
        assertEquals("channel test", packet.decoded.payload.toStringUtf8())
        val sent = messages.single { it.isEhnTraffic }
        assertEquals("CHANNEL", sent.conversationScope)
        assertEquals("0", sent.groupKey)
        assertEquals("broadcast", sent.destinationAddress)
        assertEquals("USB_WRITTEN", sent.state)
        assertEquals(1, attempts.size)
        assertEquals("broadcast", messages.single { !it.isEhnTraffic }.destinationAddress)
    }

    @Test
    fun invalidChannelBroadcastDoesNotCreateMessagesOrWrite() = runBlocking {
        ready()
        val before = transport.writes.size
        assertTrue(sender.sendChannel(7, "hello").isFailure)
        assertTrue(sender.sendChannel(0, "x".repeat(234)).isFailure)
        assertEquals(before, transport.writes.size)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun consecutiveManualDirectAndChannelSendsPersistWithoutWaiting() = runBlocking {
        ready()
        val before = transport.writes.size
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "first").isSuccess)
        assertTrue(sender.sendChannel(0, "second").isSuccess)
        assertTrue(sender.sendDirect("contact", "!1234abcd", 0, "third").isSuccess)
        assertEquals(before + 3, transport.writes.size)
        assertEquals(3, messages.count { it.isEhnTraffic && it.state == "USB_WRITTEN" })
        assertEquals(3, attempts.count { it.outcome == "USB_WRITTEN" })
    }

    private fun ready() {
        session.connect()
        now += 100
        session.tick()
        val config = Proto.ToRadio.parseFrom(transport.writes.last().drop(4).toByteArray()).wantConfigId
        fun receive(message: Proto.FromRadio) {
            session.onBytesReceived(MeshtasticSerialFraming.encode(message.toByteArray()))
        }
        receive(Proto.FromRadio.newBuilder().setMyInfo(Proto.MyNodeInfo.newBuilder().setMyNodeNum(123)).build())
        receive(Proto.FromRadio.newBuilder().setMetadata(Proto.DeviceMetadata.newBuilder().setFirmwareVersion("test")).build())
        receive(Proto.FromRadio.newBuilder().setChannel(Proto.Channel.newBuilder().setIndex(0).setRole(1)).build())
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(config).build())
        fun respond(response: Proto.AdminMessage) {
            val id = Proto.ToRadio.parseFrom(transport.writes.last().drop(4).toByteArray()).packet.id
            receive(
                Proto.FromRadio.newBuilder().setPacket(
                    Proto.MeshPacket.newBuilder().setFrom(123).setDecoded(
                        Proto.Data.newBuilder().setPortnum(6).setRequestId(id).setPayload(response.toByteString()),
                    ),
                ).build(),
            )
        }
        respond(Proto.AdminMessage.newBuilder()
            .setGetOwnerResponse(Proto.User.newBuilder().setLongName("Gateway").setShortName("EHN")).build())
        respond(Proto.AdminMessage.newBuilder().setGetConfigResponse(
            Proto.Config.newBuilder().setLora(Proto.LoRaConfig.newBuilder().setRegion(1).setUsePreset(true)),
        ).build())
        respond(Proto.AdminMessage.newBuilder().setGetChannelResponse(
            Proto.Channel.newBuilder().setIndex(0).setRole(1)
                .setSettings(Proto.ChannelSettings.newBuilder().setName("EHN").setPsk(key)),
        ).build())
        respond(Proto.AdminMessage.newBuilder().setGetConfigResponse(
            Proto.Config.newBuilder().setPosition(Proto.PositionConfig.getDefaultInstance()),
        ).build())
        respond(Proto.AdminMessage.newBuilder().setGetConfigResponse(
            Proto.Config.newBuilder().setDevice(Proto.DeviceConfig.getDefaultInstance()),
        ).build())
        respond(Proto.AdminMessage.newBuilder().setGetConfigResponse(
            Proto.Config.newBuilder().setLora(Proto.LoRaConfig.newBuilder().setRegion(1).setUsePreset(true)),
        ).build())
        for (index in 0..7) {
            val channel = Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else 0)
            if (index == 0) channel.setSettings(Proto.ChannelSettings.newBuilder().setName("EHN").setPsk(key))
            respond(Proto.AdminMessage.newBuilder().setGetChannelResponse(channel).build())
        }
    }

    private class FakeTransport : ByteStreamTransport {
        override val kind = ByteStreamTransportKind.USB_SERIAL
        val writes = mutableListOf<ByteArray>()
        var reject = false
        var writeFailure = false
        var beforeWrite: () -> Unit = {}
        override fun connect(listener: ByteStreamListener) {
            listener.onConnectionStateChanged(ByteStreamConnectionState(phase = ByteStreamConnectionPhase.CONNECTED))
        }
        override fun write(bytes: ByteArray, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
            beforeWrite()
            if (reject) return Result.failure(java.io.IOException("queue rejected"))
            writes.add(bytes)
            onComplete(if (writeFailure) Result.failure(java.io.IOException("write interrupted")) else Result.success(Unit))
            return Result.success(Unit)
        }
        override fun close() {}
    }
}
