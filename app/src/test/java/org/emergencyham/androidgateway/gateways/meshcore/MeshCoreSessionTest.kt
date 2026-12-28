package org.emergencyham.androidgateway.gateways.meshcore

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.util.Base64
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import org.emergencyham.androidgateway.transport.ByteStreamTransportKind
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.settings.StationSettings
import org.junit.Assert.*
import org.junit.Test

class MeshCoreSessionTest {
    private class FakeTransport : ByteStreamTransport {
        override val kind = ByteStreamTransportKind.USB_SERIAL
        lateinit var listener: ByteStreamListener
        val writes = mutableListOf<ByteArray>()
        var rejectWrites = false
        var deferWriteCompletion = false
        val writeCompletions = mutableListOf<(Result<Unit>) -> Unit>()
        override fun connect(listener: ByteStreamListener) {
            this.listener = listener
            setConnection(ByteStreamConnectionPhase.CONNECTED)
        }
        override fun write(bytes: ByteArray, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
            if (rejectWrites) return Result.failure(IllegalStateException("USB unavailable"))
            writes.add(bytes)
            if (deferWriteCompletion) writeCompletions.add(onComplete) else onComplete(Result.success(Unit))
            return Result.success(Unit)
        }
        fun setConnection(phase: ByteStreamConnectionPhase) {
            listener.onConnectionStateChanged(ByteStreamConnectionState(phase = phase, detail = phase.name))
        }
        fun receive(vararg frames: ByteArray) {
            listener.onBytesReceived(frames.fold(byteArrayOf()) { bytes, frame -> bytes + frame })
        }
        override fun close() {}
    }

    private class MemoryRepairJournal : MeshCoreRepairJournal {
        var pending: String? = null
        override fun load() = Result.success(pending)
        override fun begin(nodePublicKey: String): Result<Unit> {
            pending = nodePublicKey
            return Result.success(Unit)
        }
        override fun clear(): Result<Unit> {
            pending = null
            return Result.success(Unit)
        }
    }

    private class Fixture(
        profile: MeshCoreConfiguration? = null,
        journal: MeshCoreRepairJournal? = null,
        groupIndex: Int? = null,
        groupName: String = "",
        groupKey: MeshCoreExpectedGroupKey? = null,
    ) {
        var now = 0L
        val transport = FakeTransport()
        var state = MeshCoreState()
        val saved = mutableListOf<Pair<ByteArray, (Result<Unit>) -> Unit>>()
        val session = MeshCoreSession(
            transport, { state = it }, { frame, complete -> saved.add(frame to complete) }, { now },
            repairJournal = journal, initialProfile = profile,
            initialGroupIndex = groupIndex, initialGroupName = groupName, initialGroupKey = groupKey,
        )
        init { session.connect() }
    }

    private fun inbound(payload: ByteArray) =
        byteArrayOf(0x3e, payload.size.toByte(), (payload.size shr 8).toByte()) + payload

    private fun selfInfo(): ByteArray = ByteArray(58).also {
        it[0] = 5
        it[4] = 42
    } + "Test node".toByteArray()

    private fun deviceInfo(): ByteArray = ByteArray(76).also {
        it[0] = 13
        it[1] = 3
        it[3] = 8
        "v1.0".toByteArray().copyInto(it, 56)
    }

    private fun radioSelf(name: String = "Test node", frequency: Int = 915_000, telemetry: Int = 0): ByteArray =
        selfInfo().copyOf(58).also {
            it[47] = 5
            it[46] = telemetry.toByte()
            for (offset in 0..3) {
                it[48 + offset] = (frequency ushr (8 * offset)).toByte()
                it[52 + offset] = (62_500 ushr (8 * offset)).toByte()
            }
            it[56] = 8
            it[57] = 5
        } + name.toByteArray()

    private fun radioDevice(): ByteArray = deviceInfo().copyOf(78).also { it[1] = 13; it[76] = 1 }

    private fun profile() = MeshCoreConfiguration(
        "2a" + "00".repeat(31), "New node", 916_000, 62_500, 8, 5, 1, 2, 1, 0,
    )

    @Test
    fun relayMustWaitUntilReceivedMessagesAreSavedAndQueueIsDrained() {
        val f = Fixture()
        ready(f)
        val verification = f.state.verificationId
        assertTrue(f.session.readyForTransmit(verification))
        f.transport.receive(inbound(byteArrayOf(0x83.toByte())))
        assertFalse(f.session.readyForTransmit(verification))
        f.transport.receive(inbound(byteArrayOf(16, 0, 0, 0, 1, 2, 3, 4, 5, 6, 0, 0, 42, 0, 0, 0) + "hello".toByteArray()))
        assertFalse(f.session.readyForTransmit(verification))
        f.saved.single().second(Result.success(Unit))
        assertFalse(f.session.readyForTransmit(verification))
        f.transport.receive(inbound(byteArrayOf(10)))
        assertTrue(f.session.readyForTransmit(verification))
        assertFalse(f.session.readyForTransmit("old-session"))
    }

    @Test
    fun profileRepairPreservesOtherFieldsAndRequiresReadback() {
        val journal = MemoryRepairJournal()
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        assertEquals("VERIFYING", f.state.phase)
        assertEquals(profile().nodePublicKey, journal.pending)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(8) + "New node".toByteArray()), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(0)))
        val radio = byteArrayOf(11, 0x20, 0xfa.toByte(), 0x0d, 0, 0x24, 0xf4.toByte(), 0, 0, 8, 5, 1)
        assertArrayEquals(MeshCoreSerialFraming.encode(radio), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(0)))
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(38, 5, 6, 1)), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(0)))
        assertEquals("VERIFYING", f.state.phase)
        assertEquals(profile().nodePublicKey, journal.pending)
        val updated = radioSelf("New node", 916_000, 6).also { it[45] = 1 }
        f.transport.receive(inbound(updated))
        f.transport.receive(inbound(radioDevice()))
        assertEquals("VERIFIED", f.state.phase)
        assertNull(journal.pending)
    }

    @Test
    fun interruptedRepairIsNotAutomaticallyRepeated() {
        val journal = MemoryRepairJournal()
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        f.transport.setConnection(ByteStreamConnectionPhase.CONNECTED)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        assertEquals("ERROR", f.state.phase)
        assertTrue(f.state.repairReviewRequired)
        assertEquals(profile().nodePublicKey, journal.pending)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x16, 3)), f.transport.writes.last())
        assertTrue(f.session.acknowledgeRepair().isSuccess)
        assertNull(journal.pending)
        assertEquals("VERIFYING", f.state.phase)
    }

    @Test
    fun acknowledgedWritesAreNotTrustedWithoutMatchingReadback() {
        val journal = MemoryRepairJournal()
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        repeat(3) { f.transport.receive(inbound(byteArrayOf(0))) }
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        assertEquals("ERROR", f.state.phase)
        assertTrue(f.state.repairReviewRequired)
        assertEquals(profile().nodePublicKey, journal.pending)
    }

    @Test
    fun profileChangesWaitForTheCurrentCommandAndBlockNewSends() {
        val journal = MemoryRepairJournal()
        val f = Fixture(journal = journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        val verification = f.state.verificationId
        val writes = f.transport.writes.size
        f.session.updateProfile(profile(), null)
        assertEquals("VERIFYING", f.state.phase)
        assertEquals(writes, f.transport.writes.size)
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, verification) {}.isFailure)
        f.transport.receive(inbound(byteArrayOf(10)))
        assertArrayEquals(
            MeshCoreSerialFraming.encode(byteArrayOf(1, 3, 0, 0, 0, 0, 0, 0) + "EHN Gateway".toByteArray()),
            f.transport.writes.last(),
        )
    }

    @Test
    fun coalescedAcknowledgementsDoNotAdvanceMultipleRepairCommands() {
        val journal = MemoryRepairJournal()
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        f.transport.receive(inbound(byteArrayOf(0)), inbound(byteArrayOf(0)))
        assertEquals(4, f.transport.writes.size)
        assertEquals("VERIFYING", f.state.phase)
        assertEquals(profile().nodePublicKey, journal.pending)
    }

    @Test
    fun timedOutConfigurationUpdateRemainsPending() {
        val journal = MemoryRepairJournal()
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(radioDevice()))
        f.now = 10_000
        f.session.tick()
        assertEquals("ERROR", f.state.phase)
        assertTrue(f.state.repairReviewRequired)
        assertEquals(profile().nodePublicKey, journal.pending)
    }

    @Test
    fun verifiedReadbackClearsInterruptedRepairWithoutRepeatingWrites() {
        val journal = MemoryRepairJournal().also { it.pending = profile().nodePublicKey }
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf("New node", 916_000, 6).also { it[45] = 1 }))
        f.transport.receive(inbound(radioDevice()))
        assertEquals("VERIFIED", f.state.phase)
        assertNull(journal.pending)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(10)), f.transport.writes.last())
    }

    @Test
    fun repairIsBlockedWhenClientRepeatCannotBePreserved() {
        val journal = MemoryRepairJournal()
        val f = Fixture(profile(), journal)
        f.transport.receive(inbound(radioSelf()))
        f.transport.receive(inbound(deviceInfo().also { it[1] = 13 }))
        assertEquals("ERROR", f.state.phase)
        assertNull(journal.pending)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x16, 3)), f.transport.writes.last())
    }

    @Test
    fun profileRoundTripsAndRejectsInvalidInput() {
        assertEquals(profile(), MeshCoreConfiguration.decode(profile().encode()))
        assertThrows(IllegalArgumentException::class.java) { MeshCoreConfiguration.decode("bad") }
        assertThrows(IllegalArgumentException::class.java) { profile().copy(name = "x".repeat(32)) }
    }

    @Test
    fun verifiesSplitFramesBeforeStartingMessageRetrieval() {
        val f = Fixture()
        assertArrayEquals(
            MeshCoreSerialFraming.encode(byteArrayOf(1, 3, 0, 0, 0, 0, 0, 0) + "EHN Gateway".toByteArray()),
            f.transport.writes.single(),
        )
        val self = inbound(selfInfo())
        f.transport.receive(self.copyOfRange(0, 2))
        f.transport.receive(self.copyOfRange(2, 20))
        f.transport.receive(self.copyOfRange(20, self.size))
        assertEquals("VERIFYING", f.state.phase)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x16, 3)), f.transport.writes.last())
        f.transport.receive(inbound(deviceInfo()))
        assertEquals("VERIFIED", f.state.phase)
        assertEquals("Test node", f.state.nodeName)
        assertEquals(0, f.state.advertLocationPolicy)
        assertEquals("v1.0", f.state.firmware)
        assertEquals(8, f.state.channelCapacity)
        assertEquals(3, f.transport.writes.size)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(10)), f.transport.writes.last())
    }

    @Test
    fun nodeRadioSnapshotIncludesRepeatOnlyWhenReported() {
        val f = Fixture()
        val self = selfInfo().also {
            val frequency = 915_000
            val bandwidth = 62_500
            for (offset in 0..3) {
                it[48 + offset] = (frequency ushr (8 * offset)).toByte()
                it[52 + offset] = (bandwidth ushr (8 * offset)).toByte()
            }
            it[56] = 8
            it[57] = 5
        }
        val device = deviceInfo().copyOf(78).also { it[1] = 13; it[76] = 1 }
        f.transport.receive(inbound(self))
        f.transport.receive(inbound(device))
        assertEquals(true, f.state.radioSnapshot?.clientRepeat)
        assertEquals(915_000L, f.state.radioSnapshot?.frequencyKhz)
    }

    @Test
    fun deliversRawAdvertisementsOnlyAfterVerificationWithoutSendingCommands() {
        val transport = FakeTransport()
        var state = MeshCoreState()
        val received = mutableListOf<Triple<ByteArray, Long, String>>()
        val session = MeshCoreSession(
            transport,
            onState = { state = it },
            saveMessage = { _, _ -> },
            onRawReceived = { frame, time, verification -> received.add(Triple(frame, time, verification)) },
        )
        val raw = byteArrayOf(0x88.toByte(), 0, 0, 0x11, 0)
        session.connect()
        transport.receive(inbound(raw))
        assertTrue(received.isEmpty())
        transport.receive(inbound(selfInfo()))
        transport.receive(inbound(deviceInfo()))
        val writesBefore = transport.writes.size
        transport.receive(inbound(raw), inbound(byteArrayOf(0x88.toByte(), 0, 0, 0x15, 0)))
        assertEquals(1, received.size)
        assertArrayEquals(raw, received.single().first)
        assertEquals(state.verificationId, received.single().third)
        assertEquals(writesBefore, transport.writes.size)
        session.close()
    }

    @Test
    fun ignoresUnsolicitedAndSameChunkDeviceInfoUntilFreshResponse() {
        val f = Fixture()
        f.transport.receive(inbound(deviceInfo()))
        f.transport.receive(inbound(selfInfo()), inbound(deviceInfo()))
        assertEquals("VERIFYING", f.state.phase)
        f.transport.receive(inbound(deviceInfo()))
        assertEquals("VERIFIED", f.state.phase)
    }

    @Test
    fun malformedFramesAndInvalidIdentityFail() {
        val f = Fixture()
        f.transport.receive(byteArrayOf(0x3e, 0x2d, 0x01))
        assertEquals("ERROR", f.state.phase)
        f.session.connect()
        f.transport.receive(inbound(ByteArray(58).also { it[0] = 5 }))
        assertEquals("ERROR", f.state.phase)
        assertEquals(2, f.transport.writes.size)
    }

    @Test
    fun wrongProtocolTimesOutAndReconnectStartsFresh() {
        val f = Fixture()
        f.transport.receive(byteArrayOf(0x94.toByte(), 0xc3.toByte(), 0, 1, 5))
        f.now = 10_000
        f.session.tick()
        assertEquals("ERROR", f.state.phase)
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        f.transport.receive(inbound(selfInfo()))
        assertEquals("DISCONNECTED", f.state.phase)
        f.transport.setConnection(ByteStreamConnectionPhase.CONNECTED)
        assertEquals("VERIFYING", f.state.phase)
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        assertEquals("VERIFIED", f.state.phase)
        assertEquals(4, f.transport.writes.size)
    }

    @Test
    fun rejectsTruncatedDeviceInfoAndNeverPublishesPin() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(byteArrayOf(13, 3, 1, 1, 49, 50, 51, 52)))
        assertEquals("ERROR", f.state.phase)
        assertFalse(f.state.toString().contains("1234"))
    }

    @Test
    fun rejectedWriteFailsInsteadOfReportingVerified() {
        val f = Fixture()
        f.transport.rejectWrites = true
        f.transport.receive(inbound(selfInfo()))
        assertEquals("ERROR", f.state.phase)
        assertTrue(f.state.detail.contains("USB unavailable"))
    }

    @Test
    fun coalescedFramesAreDecodedAndLengthsAreBounded() {
        val frames = mutableListOf<ByteArray>()
        val errors = mutableListOf<Int>()
        val decoder = MeshCoreSerialFraming({ frames.add(it) }, { errors.add(it) })
        decoder.accept(inbound(byteArrayOf(4)) + inbound(byteArrayOf(5, 6)))
        assertEquals(2, frames.size)
        assertArrayEquals(byteArrayOf(5, 6), frames.last())
        decoder.accept(byteArrayOf(0x3e, 0, 0) + byteArrayOf(0x3e, 0x2d, 1))
        assertEquals(listOf(0, 301), errors)
    }

    @Test
    fun waitsForDurableSaveBeforeFetchingNextAndRespondsToPush() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        val message = byteArrayOf(17, 0, 0, 0, 1, 0, 0, 42, 0, 0, 0) + "hello".toByteArray()
        f.transport.receive(inbound(message), inbound(byteArrayOf(0x83.toByte())))
        assertEquals(1, f.saved.size)
        assertArrayEquals(message, f.saved.single().first)
        assertEquals(3, f.transport.writes.size)
        f.saved.single().second(Result.success(Unit))
        assertEquals(4, f.transport.writes.size)
        f.transport.receive(inbound(byteArrayOf(10)))
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(4)), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(2, 0, 0, 0, 0)), inbound(byteArrayOf(4, 0, 0, 0, 0)))
        assertEquals(6, f.transport.writes.size)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x1f, 0)), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(0x83.toByte())))
        assertEquals(6, f.transport.writes.size)
        f.transport.receive(inbound(ByteArray(50).also { it[0] = 18 }))
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(10)), f.transport.writes.last())
    }

    @Test
    fun saveFailureStopsFetchingAndIsVisible() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        f.transport.receive(inbound(byteArrayOf(27, 1, 2, 3)))
        f.saved.single().second(Result.failure(IllegalStateException("storage unavailable")))
        assertEquals("ERROR", f.state.phase)
        assertTrue(f.state.detail.contains("storage unavailable"))
        f.transport.receive(inbound(byteArrayOf(0x83.toByte())))
        assertEquals(3, f.transport.writes.size)
    }

    @Test
    fun directMessageIsSavedBeforeRequestingAnother() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        val direct = byteArrayOf(16, 0, 0, 0, 1, 2, 3, 4, 5, 6, 0, 0, 42, 0, 0, 0) + "hello".toByteArray()
        f.transport.receive(inbound(direct))
        assertEquals(1, f.saved.size)
        assertEquals("010203040506", decodeMeshCoreInbound(f.saved.single().first).source)
        assertEquals(3, f.transport.writes.size)
        f.saved.single().second(Result.success(Unit))
        assertEquals(4, f.transport.writes.size)
    }

    @Test
    fun disconnectWhileSavingDoesNotFetchUntilSaveCompletes() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        f.transport.receive(inbound(byteArrayOf(27, 1)))
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        f.transport.setConnection(ByteStreamConnectionPhase.CONNECTED)
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        assertEquals(5, f.transport.writes.size)
        f.saved.single().second(Result.success(Unit))
        assertEquals(6, f.transport.writes.size)
    }

    @Test
    fun decodesDirectAndChannelWithoutAssertingSenderIdentity() {
        val direct = byteArrayOf(16, 0, 0, 0, 1, 2, 3, 4, 5, 6, 0, 0, 42, 0, 0, 0) + "hi".toByteArray()
        val parsed = decodeMeshCoreInbound(direct)
        assertEquals("010203040506", parsed.source)
        assertTrue(parsed.detail.contains("unresolved"))
        assertTrue(parsed.detail.contains("hi"))
        val channel = byteArrayOf(8, 1, 0, 0, 42, 0, 0, 0) + "hi".toByteArray()
        assertEquals("channel 1", decodeMeshCoreInbound(channel).destination)
        assertTrue(decodeMeshCoreInbound(channel).detail.contains("unverified"))
        assertTrue(decodeMeshCoreInbound(byteArrayOf(27, 1, 2)).detail.contains("1b0102"))
        assertTrue(decodeMeshCoreInbound(byteArrayOf(16, 0)).detail.contains("1000"))
    }

    @Test
    fun loadsCompleteContactInventoryAndPreservesMessagePushDuringRefresh() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        f.transport.receive(inbound(byteArrayOf(10)))
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(4)), f.transport.writes.last())
        val contact = ByteArray(148).also {
            it[0] = 3
            it[1] = 42
            "Field node".toByteArray().copyInto(it, 100)
        }

        f.transport.receive(
            inbound(byteArrayOf(2, 1, 0, 0, 0)), inbound(contact),
            inbound(byteArrayOf(0x83.toByte())), inbound(byteArrayOf(4, 0, 0, 0, 0)),
        )
        assertEquals("Field node", f.state.contacts.single().name)
        assertTrue(f.state.contacts.single().publicKey.startsWith("2a"))
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(10)), f.transport.writes.last())
    }

    @Test
    fun contactChangeDuringRefreshKeepsInventoryIncompleteUntilRefreshedAgain() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        f.transport.receive(inbound(byteArrayOf(10)))
        f.transport.receive(
            inbound(byteArrayOf(2, 0, 0, 0, 0)),
            inbound(byteArrayOf(0x80.toByte())),
            inbound(byteArrayOf(4, 0, 0, 0, 0)),
        )
        assertFalse(f.state.contactsComplete)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(4)), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(2, 0, 0, 0, 0)), inbound(byteArrayOf(4, 0, 0, 0, 0)))
        assertTrue(f.state.contactsComplete)
    }

    @Test
    fun incompleteContactInventoryIsExplicitAndDoesNotBlockReceiving() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo()))
        f.transport.receive(inbound(byteArrayOf(10)))
        f.transport.receive(inbound(byteArrayOf(2, 1, 0, 0, 0)), inbound(byteArrayOf(4, 0, 0, 0, 0)))
        assertEquals("VERIFIED", f.state.phase)
        assertTrue(f.state.contacts.isEmpty())
        assertTrue(f.state.contactsStatus.contains("Partial"))
    }

    private fun channelInfo(index: Int, name: String = "", secretByte: Byte = 0): ByteArray =
        ByteArray(50).also {
            it[0] = 18
            it[1] = index.toByte()
            name.toByteArray().copyInto(it, 2)
            it[34] = secretByte
        }

    private fun ready(
        f: Fixture,
        contacts: List<ByteArray> = listOf(contact(0x11)),
        count: Int = contacts.size,
        groupSecret: Byte = 42,
        secondChannel: ByteArray = channelInfo(1),
    ) {
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo().also { it[3] = 2 }))
        f.transport.receive(inbound(byteArrayOf(10)))
        f.transport.receive(inbound(byteArrayOf(2, count.toByte(), 0, 0, 0)))
        contacts.forEach { f.transport.receive(inbound(it)) }
        f.transport.receive(inbound(byteArrayOf(4, 0, 0, 0, 0)))
        f.transport.receive(inbound(channelInfo(0, "Test", groupSecret)))
        f.transport.receive(inbound(secondChannel))
    }

    private fun expectedGroupKey(secret: Byte = 42, node: String = "2a" + "00".repeat(31)) =
        MeshCoreExpectedGroupKey(
            node, 0, "Test", Base64.getEncoder().encodeToString(ByteArray(16).also { it[0] = secret }),
        )

    @Test
    fun selectedGroupKeyIsCapturedAndComparedAcrossConnections() {
        val f = Fixture(groupIndex = 0, groupName = "Test")
        ready(f)
        assertEquals(MeshCoreGroupKeyStatus.MISSING, f.state.groupKeyStatus)
        val captured = f.session.currentGroupKey(f.state.verificationId)
        assertEquals(expectedGroupKey().encode(), captured.encode())
        f.session.updateGroupSettings(0, "Test", captured, null)
        assertEquals(MeshCoreGroupKeyStatus.MATCH, f.state.groupKeyStatus)
        assertNotNull(f.state.groupChannel(0, "Test"))
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        f.transport.setConnection(ByteStreamConnectionPhase.CONNECTED)
        ready(f)
        assertEquals(MeshCoreGroupKeyStatus.MATCH, f.state.groupKeyStatus)
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        f.transport.setConnection(ByteStreamConnectionPhase.CONNECTED)
        ready(f, groupSecret = 43, secondChannel = channelInfo(1, "Other", 44))
        assertEquals(MeshCoreGroupKeyStatus.MISMATCH, f.state.groupKeyStatus)
        assertNull(f.state.groupChannel(0, "Test"))
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(0, "Test", "hello"), f.state.verificationId) {}.isFailure)
        assertTrue(f.session.transmit(direct(f.state.contacts.single(), "hello"), f.state.verificationId) {}.isSuccess)
        f.transport.receive(inbound(ByteArray(10).also { it[0] = 6 }))
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(1, "Other", "hello"), f.state.verificationId) {}.isSuccess)
    }

    @Test
    fun keyChangeDuringChannelPreflightBlocksTransmission() {
        val f = Fixture(groupIndex = 0, groupName = "Test", groupKey = expectedGroupKey())
        ready(f)
        assertEquals(MeshCoreGroupKeyStatus.MATCH, f.state.groupKeyStatus)
        var outcome: Result<String>? = null
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(0, "Test", "hello"), f.state.verificationId) {
            outcome = it
        }.isSuccess)
        val writesBefore = f.transport.writes.size
        f.session.updateGroupSettings(0, "Test", expectedGroupKey(43), null)
        f.transport.receive(inbound(channelInfo(0, "Test", 42)))
        assertTrue(requireNotNull(outcome).isFailure)
        assertEquals(writesBefore, f.transport.writes.size)
    }

    @Test
    fun keyForAnotherNodeOrSlotCannotVerifySelectedGroup() {
        val f = Fixture(groupIndex = 0, groupName = "Test", groupKey = expectedGroupKey(node = "ab".repeat(32)))
        ready(f)
        assertEquals(MeshCoreGroupKeyStatus.MISMATCH, f.state.groupKeyStatus)
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(0, "Test", "hello"), f.state.verificationId) {}.isFailure)
        val wrongSlot = MeshCoreExpectedGroupKey("2a" + "00".repeat(31), 1, "Test", expectedGroupKey().keyBase64())
        f.session.updateGroupSettings(0, "Test", wrongSlot, null)
        assertEquals(MeshCoreGroupKeyStatus.MISMATCH, f.state.groupKeyStatus)
    }

    @Test
    fun expectedGroupKeyRejectsInvalidInputAndRoundTrips() {
        val saved = expectedGroupKey()
        val restored = MeshCoreExpectedGroupKey.decode(saved.encode())
        assertEquals(saved.encode(), restored.encode())
        assertThrows(IllegalArgumentException::class.java) {
            MeshCoreExpectedGroupKey(saved.nodePublicKey, 0, "Test", "not-base64!")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MeshCoreExpectedGroupKey(saved.nodePublicKey, 0, "Test", Base64.getEncoder().encodeToString(ByteArray(16)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MeshCoreExpectedGroupKey.decode("invalid")
        }
    }

    @Test
    fun initialImportRequiresSavedNodeAndUnchangedGroupWithNoExistingKey() {
        val f = Fixture(groupIndex = 0, groupName = "Test")
        ready(f)
        val settings = StationSettings(
            activeGateway = "MESHCORE", defaultGroup = "Test", meshCoreGroupChannelIndex = 0,
            meshCoreProfile = profile(),
        )
        val current = f.state
        assertTrue(mayImportCurrentGroupKey(settings, current, current.verificationId))
        assertFalse(mayImportCurrentGroupKey(settings.copy(meshCoreProfile = null), current, current.verificationId))
        assertFalse(mayImportCurrentGroupKey(settings.copy(meshCoreGroupChannelIndex = 1), current, current.verificationId))
        assertFalse(mayImportCurrentGroupKey(settings.copy(meshCoreExpectedGroupKey = expectedGroupKey()), current, current.verificationId))
        assertFalse(mayImportCurrentGroupKey(settings.copy(meshCoreExpectedGroupKeyError = "invalid"), current, current.verificationId))
        assertFalse(mayImportCurrentGroupKey(settings, current, "old-session"))
        assertFalse(mayImportCurrentGroupKey(settings, current.copy(nodePublicKey = "ab".repeat(32)), current.verificationId))
    }

    private fun contact(first: Int, last: Int = 0): ByteArray = ByteArray(148).also {
        it[0] = 3
        it[1] = first.toByte()
        it[32] = last.toByte()
        "Remote".toByteArray().copyInto(it, 100)
    }

    private fun direct(contact: MeshCoreContact, text: String) =
        MeshCoreTransmit.Direct("contact", contact.publicKey, "Directory name", "handle", text)

    @Test
    fun phonePositionWaitsForNodeAcceptanceAndDoesNotAdvertise() {
        val f = Fixture()
        ready(f)
        val position = PhonePosition(1.0, -1.0, 10f, 1000, "test")
        var outcome: Result<Unit>? = null
        assertTrue(f.session.sendPhonePosition(position, f.state.verificationId) { outcome = it }.isSuccess)
        assertArrayEquals(MeshCoreSerialFraming.encode(meshCorePhonePositionPayload(position)), f.transport.writes.last())
        assertNull(outcome)
        f.transport.receive(inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(outcome).isSuccess)
        assertEquals(14, f.transport.writes.last()[3].toInt())
    }

    @Test
    fun phonePositionDisconnectIsUncertainAndNeverRetried() {
        val f = Fixture()
        ready(f)
        val position = PhonePosition(1.0, -1.0, 10f, 1000, "test")
        var outcome: Result<Unit>? = null
        f.session.sendPhonePosition(position, f.state.verificationId) { outcome = it }
        val writes = f.transport.writes.size
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        assertTrue(requireNotNull(outcome).isFailure)
        assertEquals(writes, f.transport.writes.size)
    }

    @Test
    fun phonePositionRequiresCurrentVerificationAndSurfacesRejection() {
        val f = Fixture()
        ready(f)
        val position = PhonePosition(1.0, -1.0, 10f, 1000, "test")
        val writes = f.transport.writes.size
        assertTrue(f.session.sendPhonePosition(position, "old-session") {}.isFailure)
        assertEquals(writes, f.transport.writes.size)
        var outcome: Result<Unit>? = null
        f.session.sendPhonePosition(position, f.state.verificationId) { outcome = it }
        f.transport.receive(inbound(byteArrayOf(1, 1)))
        assertTrue(requireNotNull(outcome).isFailure)
    }

    @Test
    fun positionRequestCorrelatesResponseAndDoesNotBlockMessages() {
        val f = Fixture()
        ready(f)
        val remote = f.state.contacts.single()
        val events = mutableListOf<MeshCorePositionRequestEvent>()
        assertTrue(f.session.requestPosition(remote.publicKey, f.state.verificationId, events::add).isSuccess)
        val command = f.transport.writes.last().copyOfRange(3, f.transport.writes.last().size)
        assertEquals(36, command.size)
        assertArrayEquals(byteArrayOf(39, 0, 0, 0, 0x11), command.copyOfRange(0, 5))
        f.transport.receive(inbound(ByteArray(10).also { it[0] = 6 }))
        assertEquals(listOf(MeshCorePositionRequestEvent.Submitted), events)
        var sent: Result<String>? = null
        assertTrue(f.session.transmit(direct(remote, "hello"), f.state.verificationId) { sent = it }.isSuccess)
        f.transport.receive(inbound(ByteArray(10).also { it[0] = 6 }))
        assertTrue(requireNotNull(sent).isSuccess)
        val wrong = byteArrayOf(0x8b.toByte(), 0, 0x12, 0, 0, 0, 0, 0, 1, 116, 1, 0)
        f.transport.receive(inbound(wrong))
        assertEquals(1, events.size)
        val right = wrong.copyOf().also { it[2] = 0x11 }
        f.transport.receive(inbound(right))
        val response = events.last() as MeshCorePositionRequestEvent.Response
        assertArrayEquals(byteArrayOf(1, 116, 1, 0), response.data)
    }

    @Test
    fun positionRequestTimeoutAndReconnectAreExplicitAndNeverRetry() {
        val f = Fixture()
        ready(f)
        val remote = f.state.contacts.single()
        val events = mutableListOf<MeshCorePositionRequestEvent>()
        f.session.requestPosition(remote.publicKey, f.state.verificationId, events::add)
        f.transport.receive(inbound(ByteArray(10).also { it[0] = 6 }))
        val writes = f.transport.writes.size
        f.now = 15_000
        f.session.tick()
        assertEquals("TIMEOUT", (events.last() as MeshCorePositionRequestEvent.Failed).state)
        assertEquals(writes, f.transport.writes.size)
        events.clear()
        f.session.requestPosition(remote.publicKey, f.state.verificationId, events::add)
        f.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        assertEquals("UNCERTAIN", (events.last() as MeshCorePositionRequestEvent.Failed).state)
    }

    @Test
    fun positionRequestRejectsAmbiguousIdentityAndIdentityChanges() {
        val f = Fixture()
        ready(f, listOf(contact(0x11), contact(0x11, 1)))
        val events = mutableListOf<MeshCorePositionRequestEvent>()
        assertTrue(f.session.requestPosition(f.state.contacts.first().publicKey, f.state.verificationId, events::add).isFailure)
        assertTrue(events.isEmpty())
    }

    @Test
    fun channelInventoryExcludesPublicKeyFromGroupSelectionEvenWhenRenamed() {
        val f = Fixture()
        f.transport.receive(inbound(selfInfo()))
        f.transport.receive(inbound(deviceInfo().also { it[3] = 2 }))
        f.transport.receive(inbound(byteArrayOf(10)))
        f.transport.receive(inbound(byteArrayOf(2, 0, 0, 0, 0)))
        f.transport.receive(inbound(byteArrayOf(4, 0, 0, 0, 0)))
        val public = channelInfo(0, "renamed").also {
            byteArrayOf(
                0x8b.toByte(), 0x33, 0x87.toByte(), 0xe9.toByte(), 0xc5.toByte(), 0xcd.toByte(),
                0xea.toByte(), 0x6a, 0xc9.toByte(), 0xe5.toByte(), 0xed.toByte(), 0xba.toByte(),
                0xa1.toByte(), 0x15, 0xcd.toByte(), 0x72,
            ).copyInto(it, 34)
        }
        f.transport.receive(inbound(public))
        f.transport.receive(inbound(channelInfo(1, "private-test", 42)))
        assertEquals(listOf("private-test"), f.state.channels.filter { it.groupEligible }.map { it.name })
    }

    @Test
    fun sendsDirectOnlyToCurrentUniqueContactAndDoesNotTreatAckAsAcceptance() {
        val f = Fixture()
        ready(f)
        val contact = f.state.contacts.single()
        var outcome: Result<String>? = null
        val started = f.session.transmit(
            direct(contact, " hello "), f.state.verificationId,
        ) { outcome = it }
        assertTrue(started.isSuccess)
        val payload = f.transport.writes.last().copyOfRange(3, f.transport.writes.last().size)
        assertArrayEquals(byteArrayOf(2, 0, 0), payload.copyOfRange(0, 3))
        assertArrayEquals(byteArrayOf(0x11, 0, 0, 0, 0, 0), payload.copyOfRange(7, 13))
        assertEquals("hello", payload.copyOfRange(13, payload.size).toString(Charsets.US_ASCII))
        f.transport.receive(inbound(byteArrayOf(0x82.toByte(), 1, 2, 3, 4)))
        assertNull(outcome)
        f.transport.receive(inbound(ByteArray(10).also { it[0] = 6 }))
        assertTrue(requireNotNull(outcome).isSuccess)
        assertTrue(requireNotNull(outcome).getOrThrow().contains("not confirmed"))
    }

    @Test
    fun rejectsStaleIncompleteAndAmbiguousContactsWithoutWriting() {
        val f = Fixture()
        ready(f, listOf(contact(0x11), contact(0x11, 1)))
        val selected = f.state.contacts.first()
        val request = direct(selected, "test")
        val count = f.transport.writes.size
        assertTrue(f.session.transmit(request, "old-session") {}.isFailure)
        assertTrue(f.session.transmit(request, f.state.verificationId) {}.isFailure)
        assertEquals(count, f.transport.writes.size)
        val partial = Fixture()
        ready(partial, count = 2)
        val option = partial.state.contacts.single()
        assertTrue(partial.session.transmit(
            direct(option, "test"), partial.state.verificationId,
        ) {}.isFailure)
    }

    @Test
    fun channelIsRecheckedBeforeSendingAndChangesAreRejected() {
        val f = Fixture()
        ready(f)
        assertFalse(f.state.copy(verificationId = "").toString().contains("42"))
        var outcome: Result<String>? = null
        val request = MeshCoreTransmit.Channel(0, "Test", "hello")
        assertTrue(f.session.transmit(request, f.state.verificationId) { outcome = it }.isSuccess)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x1f, 0)), f.transport.writes.last())
        f.transport.receive(inbound(channelInfo(0, "Test", 43)))
        assertTrue(requireNotNull(outcome).isFailure)
        assertFalse(f.state.channelsComplete)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x1f, 0)), f.transport.writes.last())
    }

    @Test
    fun channelRecheckIgnoresBytesAfterNameTerminator() {
        val f = Fixture()
        ready(f)
        var outcome: Result<String>? = null
        val request = MeshCoreTransmit.Channel(0, "Test", "hello")
        assertTrue(f.session.transmit(request, f.state.verificationId) { outcome = it }.isSuccess)
        val response = channelInfo(0, "Test", 42).also { it[7] = 99 }
        f.transport.receive(inbound(response))
        val payload = f.transport.writes.last().copyOfRange(3, f.transport.writes.last().size)
        assertArrayEquals(byteArrayOf(3, 0, 0), payload.copyOfRange(0, 3))
        f.transport.receive(inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(outcome).isSuccess)
    }

    @Test
    fun channelRecheckRejectsChangedName() {
        val f = Fixture()
        ready(f)
        var outcome: Result<String>? = null
        val request = MeshCoreTransmit.Channel(0, "Test", "hello")
        assertTrue(f.session.transmit(request, f.state.verificationId) { outcome = it }.isSuccess)
        f.transport.receive(inbound(channelInfo(0, "Other", 42)))
        assertTrue(requireNotNull(outcome).isFailure)
        assertFalse(f.state.channelsComplete)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(0x1f, 0)), f.transport.writes.last())
    }

    @Test
    fun sendsChannelAndZeroHopAdvertWithoutFlood() {
        val f = Fixture()
        ready(f)
        var result: Result<String>? = null
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(0, "Test", "hello"), f.state.verificationId) { result = it }.isSuccess)
        f.transport.receive(inbound(channelInfo(0, "Test", 42)))
        val payload = f.transport.writes.last().copyOfRange(3, f.transport.writes.last().size)
        assertArrayEquals(byteArrayOf(3, 0, 0), payload.copyOfRange(0, 3))
        assertEquals("hello", payload.copyOfRange(7, payload.size).toString(Charsets.US_ASCII))
        f.transport.receive(inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(result).isSuccess)
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) { result = it }.isSuccess)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(7)), f.transport.writes.last())
        f.transport.receive(inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(result).isSuccess)
    }

    @Test
    fun scheduledTicksSendZeroHopUsingNodePositionWithoutPhoneGps() = runBlocking {
        val f = Fixture()
        ready(f)
        val settings = StationSettings(activeGateway = "MESHCORE", meshCoreScheduledAdvertEnabled = true)
        val waits = mutableListOf<Long>()
        val start = f.transport.writes.size
        try {
            runMeshCoreAdvertSchedule(5, wait = {
                if (waits.size == 2) throw CancellationException("Test finished")
                waits.add(it)
            }) {
                val state = f.state.copy(advertLocationPolicy = 1)
                assertNull(meshCoreScheduledAdvertBlockReason(settings, state))
                var result: Result<String>? = null
                assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, state.verificationId) { result = it }.isSuccess)
                f.transport.receive(inbound(byteArrayOf(0)))
                assertTrue(requireNotNull(result).isSuccess)
            }
        } catch (_: CancellationException) {
            // End the simulated schedule after two ticks.
        }
        assertEquals(listOf(300_000L, 300_000L), waits)
        val sent = f.transport.writes.drop(start)
        assertEquals(2, sent.size)
        sent.forEach { assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(7)), it) }
    }

    @Test
    fun timeoutsAndDisconnectAfterWriteAreUncertainAndNeverRetried() {
        val f = Fixture()
        ready(f)
        var result: Result<String>? = null
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) { result = it }.isSuccess)
        val writes = f.transport.writes.size
        f.now = 10_000
        f.session.tick()
        assertTrue(requireNotNull(result).exceptionOrNull() is MeshCoreTransmitUncertain)
        assertEquals("ERROR", f.state.phase)
        assertEquals(writes, f.transport.writes.size)

        val second = Fixture()
        ready(second)
        assertTrue(second.session.transmit(MeshCoreTransmit.ZeroHopAdvert, second.state.verificationId) { result = it }.isSuccess)
        second.transport.setConnection(ByteStreamConnectionPhase.DISCONNECTED)
        assertTrue(requireNotNull(result).exceptionOrNull() is MeshCoreTransmitUncertain)
    }

    @Test
    fun invalidPlaintextAndUnconfiguredChannelAreRejected() {
        val f = Fixture()
        ready(f)
        val contact = f.state.contacts.single()
        val id = f.state.verificationId
        assertTrue(f.session.transmit(direct(contact, "x".repeat(134)), id) {}.isFailure)
        assertTrue(f.session.transmit(direct(contact, "caf\u00e9"), id) {}.isFailure)
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(1, "", "test"), id) {}.isFailure)
        assertEquals(146, meshCoreTransmitPayload(direct(contact, "x".repeat(133)), 1).size)
    }

    @Test
    fun serializesRequestsAndProcessesPendingMessagesAfterTransmit() {
        val f = Fixture()
        ready(f)
        var result: Result<String>? = null
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) { result = it }.isSuccess)
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) {}.isFailure)
        f.transport.receive(inbound(byteArrayOf(0x83.toByte())), inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(result).isSuccess)
        assertArrayEquals(MeshCoreSerialFraming.encode(byteArrayOf(10)), f.transport.writes.last())
    }

    @Test
    fun lateWriteFailureDoesNotFailNextCommand() {
        val f = Fixture()
        ready(f)
        f.transport.deferWriteCompletion = true
        var first: Result<String>? = null
        var second: Result<String>? = null
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) { first = it }.isSuccess)
        f.transport.receive(inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(first).isSuccess)
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) { second = it }.isSuccess)
        f.transport.writeCompletions.first()(Result.failure(IllegalStateException("late")))
        assertEquals("VERIFIED", f.state.phase)
        f.transport.receive(inbound(byteArrayOf(0)))
        assertTrue(requireNotNull(second).isSuccess)
    }

    @Test
    fun channelPreflightTimeoutDoesNotTransmitAndNodeRejectionIsExplicit() {
        val f = Fixture()
        ready(f)
        var result: Result<String>? = null
        assertTrue(f.session.transmit(MeshCoreTransmit.Channel(0, "Test", "hello"), f.state.verificationId) { result = it }.isSuccess)
        val writes = f.transport.writes.size
        f.now = 10_000
        f.session.tick()
        assertTrue(requireNotNull(result).isFailure)
        assertFalse(requireNotNull(result).exceptionOrNull() is MeshCoreTransmitUncertain)
        assertEquals(writes, f.transport.writes.size)

        val second = Fixture()
        ready(second)
        assertTrue(second.session.transmit(MeshCoreTransmit.ZeroHopAdvert, second.state.verificationId) { result = it }.isSuccess)
        second.transport.receive(inbound(byteArrayOf(1, 2)))
        assertTrue(requireNotNull(result).isFailure)
        assertEquals("VERIFIED", second.state.phase)
    }

    @Test
    fun writeFailureIsUncertainAndDoesNotTriggerRetry() {
        val f = Fixture()
        ready(f)
        f.transport.rejectWrites = true
        var outcome: Result<String>? = null
        val count = f.transport.writes.size
        assertTrue(f.session.transmit(MeshCoreTransmit.ZeroHopAdvert, f.state.verificationId) { outcome = it }.isSuccess)
        assertTrue(requireNotNull(outcome).exceptionOrNull() is MeshCoreTransmitUncertain)
        assertEquals("ERROR", f.state.phase)
        assertEquals(count, f.transport.writes.size)
    }
}
