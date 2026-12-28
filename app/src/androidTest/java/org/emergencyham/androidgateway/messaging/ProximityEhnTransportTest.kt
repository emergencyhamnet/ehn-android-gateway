package org.emergencyham.androidgateway.messaging

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.emergencyham.androidgateway.aprs.encodeKissDataFrame
import org.emergencyham.androidgateway.aprs.AprsReceivedPosition
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityRule
import org.emergencyham.androidgateway.data.ProximityObservation
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreChannel
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreState
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreTransmit
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pAprsSession
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticState
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import org.emergencyham.androidgateway.transport.ByteStreamTransportKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProximityEhnTransportTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, GatewayDatabase::class.java,
    ).build()
    private val dao = db.gatewayDao()
    private val gateway = FakeGateway()

    @After
    fun closeDatabase() = db.close()

    private suspend fun plan(message: String): Pair<ProximityAction, Long> {
        dao.insertContact(Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        ))
        dao.insertContact(Contact(
            id = "sms", displayName = "SMS", ehnHandle = "sms", preferredRoute = "SMS",
            smsNumber = "15550000001", verified = true, createdAt = 0, updatedAt = 0,
        ))
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = message, exitMessage = "",
            enabled = true, allowUnknownFixTime = false, configuredAt = 0, entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        val now = configured.configuredAt + 1
        val action = ProximityAction(
            id = "action", ruleId = rule.id, ruleConfiguredAt = configured.configuredAt,
            event = "ENTERED", message = message, eventAt = now, expiresAt = now + 600_000,
            state = "PENDING", updatedAt = now,
        )
        dao.insertProximityAction(action)
        val deliveries = ProximityDeliveryPlanner(dao).plan(action, gateway.currentSettings, now).getOrThrow()
        assertTrue(dao.createProximityDeliveryPlan(action.id, deliveries, now))
        return action to now
    }

    @Test
    fun groupRetriesUnavailableRoutesAndSubmitsEachOnlyOnce() = runBlocking {
        val (action, now) = plan("& Arrived")
        val transport = ProximityEhnTransport(dao, gateway) { now }
        val processor = ProximityDeliveryProcessor(dao, transport::prepare) { now }
        gateway.aprsBlocked = true
        gateway.smsPermission = false
        processor.processPending()
        assertTrue(gateway.sent.isEmpty())
        assertEquals("PENDING", requireNotNull(dao.getProximityAction(action.id)).state)

        gateway.smsPermission = true
        processor.processPending()
        assertEquals(listOf("SMS:15550000001:&N0CALL-5: Arrived:&"), gateway.sent)
        gateway.aprsBlocked = false
        processor.processPending()
        processor.processPending()
        assertEquals(
            listOf("SMS:15550000001:&N0CALL-5: Arrived:&", "APRS:N0CALL-1:@N0CALL-5: Arrived:&"),
            gateway.sent,
        )
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun readinessChangesAfterClaimAreRetriedButRevokedLocationIsNotSent() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val transport = ProximityEhnTransport(dao, gateway) { now }
        val processor = ProximityDeliveryProcessor(dao, transport::prepare) { now }
        gateway.onAprsCheck = { count ->
            if (count == 1) gateway.aprsBlocked = true
        }
        processor.processPending()
        assertEquals("PENDING", dao.getProximityDeliveries(action.id).single().state)
        assertTrue(gateway.sent.isEmpty())

        gateway.aprsBlocked = false
        gateway.onAprsCheck = { gateway.locationPermission = false }
        processor.processPending()
        assertEquals("FAILED", dao.getProximityDeliveries(action.id).single().state)
        assertTrue(gateway.sent.isEmpty())
    }

    @Test
    fun uncertainSmsIsNotRetriedAndExpiredActionIsNotSent() = runBlocking {
        val (action, now) = plan("@sms Arrived")
        var currentTime = now
        val transport = ProximityEhnTransport(dao, gateway) { currentTime }
        val processor = ProximityDeliveryProcessor(dao, transport::prepare) { currentTime }
        gateway.smsResult = Result.failure(IllegalStateException("unknown outcome"))
        processor.processPending()
        processor.processPending()
        assertEquals(listOf("SMS:15550000001:@N0CALL-5: Arrived:null"), gateway.sent)
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityAction(action.id)).state)

        val expired = action.copy(id = "expired")
        dao.insertProximityAction(expired)
        val deliveries = ProximityDeliveryPlanner(dao).plan(expired, gateway.currentSettings, now).getOrThrow()
        assertTrue(dao.createProximityDeliveryPlan(expired.id, deliveries, now))
        currentTime = expired.expiresAt
        processor.processPending()
        assertEquals("EXPIRED", requireNotNull(dao.getProximityAction(expired.id)).state)
        assertEquals(1, gateway.sent.size)
    }

    @Test
    fun smsPermissionIsRecheckedImmediatelyBeforeSubmission() = runBlocking {
        val (action, now) = plan("@sms Arrived")
        val transport = ProximityEhnTransport(dao, gateway) { now }
        val processor = ProximityDeliveryProcessor(dao, transport::prepare) { now }
        gateway.beforeSms = { gateway.smsPermission = false }
        processor.processPending()
        assertTrue(gateway.sent.isEmpty())
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun meshCoreGroupWaitsForOriginalSettingsAndDoesNotDuplicateSms() = runBlocking {
        gateway.currentSettings = StationSettings(
            activeGateway = "MESHCORE", defaultGroup = "TEAM", meshCoreGroupChannelIndex = 2,
            gatewayEhnHandles = mapOf("MESHCORE" to "base"),
        )
        gateway.meshCore = MeshCoreState(
            phase = "VERIFIED", verificationId = "verified", channelsComplete = true,
            channels = listOf(MeshCoreChannel(2, "TEAM", groupEligible = true)),
        )
        val (action, now) = plan("&TEAM Arrived")
        val transport = ProximityEhnTransport(dao, gateway) { now }
        val processor = ProximityDeliveryProcessor(dao, transport::prepare) { now }
        gateway.currentSettings = gateway.currentSettings.copy(defaultGroup = "OTHER")
        processor.processPending()
        assertTrue(gateway.sent.isEmpty())
        assertEquals("PENDING", requireNotNull(dao.getProximityAction(action.id)).state)

        gateway.currentSettings = gateway.currentSettings.copy(defaultGroup = "TEAM")
        processor.processPending()
        processor.processPending()
        assertEquals(
            setOf("SMS:15550000001:&base: Arrived:&", "MESHCORE:2:@base: Arrived:TEAM"),
            gateway.sent.toSet(),
        )
        assertEquals(2, gateway.sent.size)
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun queueRunnerProcessesPositionTransitionAfterGatewayBecomesReady() = runBlocking {
        dao.insertContact(Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        ))
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "",
            enabled = true, allowUnknownFixTime = false, configuredAt = 0, entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val now = requireNotNull(dao.getProximityRule(rule.id)).configuredAt + 1
        dao.evaluateProximityRules(null, ProximityObservation(0.002, 0.0, now, now, 1.0), now)
        dao.evaluateProximityRules(null, ProximityObservation(0.0, 0.0, now + 1, now + 1, 1.0), now + 1)
        val action = dao.getProximityActions(rule.id).single()
        gateway.aprsBlocked = true
        val transport = ProximityEhnTransport(dao, gateway) { now + 1 }
        val runner = ProximityQueueRunner(dao, gateway::settings, transport::prepare) { now + 1 }
        assertTrue(runner.process())
        assertEquals("PENDING", requireNotNull(dao.getProximityAction(action.id)).state)
        assertTrue(gateway.sent.isEmpty())
        gateway.aprsBlocked = false
        assertEquals(false, runner.process())
        assertEquals(false, runner.process())
        assertEquals(listOf("APRS:N0CALL-1:@N0CALL-5: Arrived:null"), gateway.sent)
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun concurrentQueueWakeupsCannotSubmitTheSameDeliveryTwice() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var sends = 0
        val runner = ProximityQueueRunner(dao, gateway::settings, { _, _ ->
            ProximityPreparation.Ready {
                sends++
                entered.complete(Unit)
                release.await()
                ProximitySubmission.Submitted("Simulated")
            }
        }) { now }
        val first = async { runner.process() }
        entered.await()
        val second = async { runner.process() }
        release.complete(Unit)
        assertEquals(false, first.await())
        assertEquals(false, second.await())
        assertEquals(1, sends)
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun movementQueuesAndSendsThroughExistingTransportWithoutPhonePermission() = runBlocking {
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        dao.configureMovementRule(contact.id, true, 100, true, true, null, "@aprs On the move")
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        assertNull(dao.observeLatestMovementAction(contact.id).first())
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        val action = requireNotNull(dao.observeLatestMovementAction(contact.id).first())
        assertEquals("MOVED", action.event)
        assertEquals(600_000L, action.expiresAt - action.eventAt)
        gateway.locationPermission = false
        gateway.aprsBlocked = true
        val transport = ProximityEhnTransport(dao, gateway)
        val runner = ProximityQueueRunner(dao, gateway::settings, transport::prepare)
        assertTrue(runner.process())
        assertEquals("PENDING", requireNotNull(dao.getProximityAction(action.id)).state)
        gateway.aprsBlocked = false
        assertEquals(false, runner.process())
        assertEquals(listOf("APRS:N0CALL-1:@N0CALL-5: On the move:null"), gateway.sent)
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun editingMovementRuleCancelsWaitingMessage() = runBlocking {
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        dao.configureMovementRule(contact.id, true, 100, true, true, null, "@aprs On the move")
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        val action = requireNotNull(dao.observeLatestMovementAction(contact.id).first())
        gateway.aprsBlocked = true
        val transport = ProximityEhnTransport(dao, gateway)
        val runner = ProximityQueueRunner(dao, gateway::settings, transport::prepare)
        assertTrue(runner.process())
        val rule = requireNotNull(dao.getMovementRule(contact.id))
        dao.configureMovementRule(contact.id, true, 100, true, true, rule.configuredAt, "@aprs Changed")
        assertEquals("CANCELLED", requireNotNull(dao.getProximityAction(action.id)).state)
        gateway.aprsBlocked = false
        assertEquals(false, runner.process())
        assertTrue(gateway.sent.isEmpty())
    }

    @Test
    fun startupRecoveryDoesNotMarkNewTrafficAsInterrupted() = runBlocking {
        dao.insertConversation(Conversation("recovery", "Recovery", createdAt = 0, updatedAt = 0))
        for (direction in listOf("INBOUND", "OUTBOUND")) {
            for (createdAt in listOf(99L, 100L, 101L)) {
                dao.insertMessage(Message(
                    id = "$direction-$createdAt", conversationId = "recovery", direction = direction,
                    sourceTransport = "SMS", sourceAddress = null, destinationTransport = null,
                    destinationAddress = null, body = "Test",
                    state = if (direction == "INBOUND") "RELAY_SUBMITTING" else "SUBMITTING",
                    createdAt = createdAt, updatedAt = createdAt,
                ))
            }
        }
        val runner = ProximityQueueRunner(dao, gateway::settings, { _, _ ->
            error("No proximity deliveries expected")
        }) { 100L }
        runner.process()
        for (direction in listOf("INBOUND", "OUTBOUND")) {
            assertEquals("UNCERTAIN", requireNotNull(dao.getMessage("$direction-99")).state)
            val active = if (direction == "INBOUND") "RELAY_SUBMITTING" else "SUBMITTING"
            assertEquals(active, requireNotNull(dao.getMessage("$direction-100")).state)
            assertEquals(active, requireNotNull(dao.getMessage("$direction-101")).state)
        }
    }

    @Test
    fun cancelledQueueRunMarksInFlightDeliveryUncertainWithoutRetrying() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val entered = CompletableDeferred<Unit>()
        var sends = 0
        val runner = ProximityQueueRunner(dao, gateway::settings, { _, _ ->
            ProximityPreparation.Ready {
                sends++
                entered.complete(Unit)
                awaitCancellation()
            }
        }) { now }
        val run = launch { runner.process() }
        entered.await()
        run.cancelAndJoin()
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityAction(action.id)).state)
        assertEquals(false, runner.process())
        assertEquals(1, sends)
    }

    @Test
    fun aprsStagesMessageBeforeWriteAndWaitsForTheTransportOutcome() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val delivery = dao.getProximityDeliveries(action.id).single()
        assertTrue(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        val message = Message(
            id = "aprs-message", conversationId = "aprs-out:N0CALL-1", direction = "OUTBOUND",
            sourceTransport = "APRS", sourceAddress = "N0CALL-5", destinationTransport = "APRS",
            destinationAddress = delivery.address, body = "@N0CALL-5: Arrived",
            state = "QUEUED", createdAt = now, updatedAt = now,
        )
        val enteredWrite = CompletableDeferred<Unit>()
        val result = CompletableDeferred<ProximitySubmission>()
        val pending = async {
            ProximityAprsSubmission(dao) { now }.submit(action, delivery, message, { true }) {
                enteredWrite.complete(Unit)
                result.await()
            }
        }
        enteredWrite.await()
        assertEquals(message.id, requireNotNull(dao.getProximityDelivery(action.id, delivery.targetKey)).transportMessageId)
        assertEquals("SUBMITTING", requireNotNull(dao.getMessage(message.id)).state)
        assertEquals("SUBMITTING", requireNotNull(dao.getProximityDelivery(action.id, delivery.targetKey)).state)
        result.complete(ProximitySubmission.Uncertain("Link write outcome unknown"))
        assertTrue(pending.await() is ProximitySubmission.Uncertain)
        assertEquals("UNCERTAIN", requireNotNull(dao.getMessage(message.id)).state)
    }

    @Test
    fun aprsDoesNotWriteWhenEligibilityChangesAfterStaging() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val delivery = dao.getProximityDeliveries(action.id).single()
        assertTrue(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        val message = Message(
            id = "aprs-message", conversationId = "aprs-out:N0CALL-1", direction = "OUTBOUND",
            sourceTransport = "APRS", sourceAddress = "N0CALL-5", destinationTransport = "APRS",
            destinationAddress = delivery.address, body = "@N0CALL-5: Arrived",
            state = "QUEUED", createdAt = now, updatedAt = now,
        )
        var wrote = false
        var checks = 0
        val outcome = ProximityAprsSubmission(dao) { now }.submit(action, delivery, message, { ++checks == 1 }) {
            wrote = true
            ProximitySubmission.Submitted("Unexpected")
        }
        assertTrue(outcome is ProximitySubmission.Failed)
        assertEquals(false, wrote)
        assertEquals("FAILED", requireNotNull(dao.getMessage(message.id)).state)
    }

    @Test
    fun aprsDoesNotWriteWhenActionExpiresAfterStaging() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val delivery = dao.getProximityDeliveries(action.id).single()
        assertTrue(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        val message = Message(
            id = "aprs-message", conversationId = "aprs-out:N0CALL-1", direction = "OUTBOUND",
            sourceTransport = "APRS", sourceAddress = "N0CALL-5", destinationTransport = "APRS",
            destinationAddress = delivery.address, body = "@N0CALL-5: Arrived",
            state = "QUEUED", createdAt = now, updatedAt = now,
        )
        var current = now
        var checks = 0
        var wrote = false
        val outcome = ProximityAprsSubmission(dao) { current }.submit(action, delivery, message, {
            if (++checks == 2) current = action.expiresAt
            current < action.expiresAt
        }) {
            wrote = true
            ProximitySubmission.Submitted("Unexpected")
        }
        assertTrue(outcome is ProximitySubmission.Expired)
        assertEquals(false, wrote)
        assertEquals("FAILED", requireNotNull(dao.getMessage(message.id)).state)
    }

    @Test
    fun aprsDoesNotStageAnExpiredClaim() = runBlocking {
        val (action, now) = plan("@aprs Arrived")
        val delivery = dao.getProximityDeliveries(action.id).single()
        assertTrue(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        val message = Message(
            id = "aprs-message", conversationId = "aprs-out:N0CALL-1", direction = "OUTBOUND",
            sourceTransport = "APRS", sourceAddress = "N0CALL-5", destinationTransport = "APRS",
            destinationAddress = delivery.address, body = "@N0CALL-5: Arrived",
            state = "QUEUED", createdAt = now, updatedAt = now,
        )
        val outcome = ProximityAprsSubmission(dao) { action.expiresAt }
            .submit(action, delivery, message, { true }) { error("Expired message must not be written") }
        assertTrue(outcome is ProximitySubmission.Expired)
        assertEquals(null, dao.getMessage(message.id))
    }

    @Test
    fun aprsSessionLinksAndWaitsForSuccessfulFakeTncWrite() = runBlocking {
        exerciseAprsSessionWrite(Result.success(Unit), "SUBMITTED_TO_TNC", true)
    }

    @Test
    fun aprsSessionRecordsUncertainFakeTncWrite() = runBlocking {
        exerciseAprsSessionWrite(Result.failure(IllegalStateException("link lost")), "UNCERTAIN", false)
    }

    private suspend fun exerciseAprsSessionWrite(result: Result<Unit>, expectedState: String, success: Boolean) = coroutineScope {
        val (action, now) = plan("@aprs Arrived")
        val delivery = dao.getProximityDeliveries(action.id).single()
        assertTrue(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        val byteTransport = FakeAprsTransport()
        val session = Kv4pAprsSession(
            InstrumentationRegistry.getInstrumentation().targetContext, byteTransport, dao = dao,
        ) {}
        try {
            session.setStationAddress("N0CALL-5")
            session.setTransmitEnabled(true)
            session.connect()
            val payload = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(42).putInt(-1).putShort((1 or (1 shl 3) or (1 shl 11) or (1 shl 12)).toShort())
                .put(1).putFloat(144.39f).putFloat(144.39f)
                .put(0).put(0).put(0).put(0).put(1).put(0).put(90).array()
            val frame = encodeKissDataFrame("KV4P".encodeToByteArray() + byteArrayOf(1, 0x0B) + payload)
            frame[1] = 6
            byteTransport.listener.onBytesReceived(frame)
            assertEquals(null, session.messageTransmitBlockReason())
            delay(10)
            val pending = async {
                session.transmitProximity(action, delivery, "@N0CALL-5: Arrived") {
                    dao.claimedProximityDeliveryMaySubmit(action.id, delivery.targetKey, System.currentTimeMillis())
                }
            }
            val callback = withTimeout(5_000) { byteTransport.write.await() }
            val messageId = requireNotNull(dao.getProximityDelivery(action.id, delivery.targetKey)?.transportMessageId)
            assertEquals("SUBMITTING", requireNotNull(dao.getMessage(messageId)).state)
            assertTrue(!pending.isCompleted)
            callback(result)
            val outcome = withTimeout(5_000) { pending.await() }
            assertEquals(success, outcome is ProximitySubmission.Submitted)
            if (!success) assertTrue(outcome is ProximitySubmission.Uncertain)
            assertEquals(expectedState, requireNotNull(dao.getMessage(messageId)).state)
        } finally {
            session.close()
        }
    }

    private class FakeAprsTransport : ByteStreamTransport {
        override val kind = ByteStreamTransportKind.USB_SERIAL
        lateinit var listener: ByteStreamListener
        val write = CompletableDeferred<(Result<Unit>) -> Unit>()
        override fun connect(listener: ByteStreamListener) {
            this.listener = listener
            listener.onConnectionStateChanged(ByteStreamConnectionState(phase = ByteStreamConnectionPhase.CONNECTED))
        }
        override fun write(bytes: ByteArray, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
            check(write.complete(onComplete))
            return Result.success(Unit)
        }
        override fun close() = Unit
    }

    private class FakeGateway : ProximityGateway {
        var currentSettings = StationSettings(activeGateway = "APRS", stationAddress = "N0CALL-5")
        var locationPermission = true
        var smsPermission = true
        var aprsBlocked = false
        var onAprsCheck: (Int) -> Unit = {}
        var aprsChecks = 0
        var smsResult: Result<Unit> = Result.success(Unit)
        var beforeSms: () -> Unit = {}
        var meshCore = MeshCoreState()
        val sent = mutableListOf<String>()

        override suspend fun settings() = currentSettings
        override fun phonePositionAllowed() = locationPermission
        override fun smsAllowed() = smsPermission
        override fun aprsBlockReason(): String? {
            val blocked = aprsBlocked
            onAprsCheck(++aprsChecks)
            return if (blocked) "Radio unavailable" else null
        }
        override fun meshtasticState() = MeshtasticState()
        override fun meshCoreState() = meshCore
        override suspend fun sendSms(
            address: String, text: String, group: String?, mayWrite: suspend () -> Boolean,
        ): Result<Unit> {
            beforeSms()
            if (!mayWrite()) return Result.failure(IllegalStateException("No longer eligible"))
            sent.add("SMS:$address:$text:$group")
            return smsResult
        }
        override suspend fun sendAprs(
            action: ProximityAction, delivery: org.emergencyham.androidgateway.data.ProximityDelivery,
            text: String, mayWrite: suspend () -> Boolean,
        ): ProximitySubmission {
            if (!mayWrite()) return ProximitySubmission.Failed("No longer eligible")
            sent.add("APRS:${delivery.address}:$text:${delivery.groupKey}")
            return ProximitySubmission.Submitted("Simulated write")
        }
        override suspend fun sendMeshtastic(send: MeshInboxSend, mayWrite: suspend () -> Boolean): Result<Unit> =
            error("Unexpected Meshtastic submission")
        override suspend fun sendMeshCore(
            send: MeshCoreTransmit, verificationId: String, sender: String, group: String, mayWrite: suspend () -> Boolean,
        ): Result<String> {
            check(verificationId == "verified" && sender == "base")
            check(send is MeshCoreTransmit.Channel)
            check(mayWrite())
            sent.add("MESHCORE:${send.index}:${send.text}:$group")
            return Result.success("queued")
        }
    }
}
