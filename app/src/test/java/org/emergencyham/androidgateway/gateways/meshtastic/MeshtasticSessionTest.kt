package org.emergencyham.androidgateway.gateways.meshtastic

import com.google.protobuf.ByteString
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive as Proto
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import org.emergencyham.androidgateway.transport.ByteStreamTransportKind
import org.emergencyham.androidgateway.position.PhonePosition
import org.junit.Assert.*
import org.junit.Test

class MeshtasticSessionTest {
    private val transport = FakeTransport()
    private var state = MeshtasticState()
    private val events = mutableListOf<MeshLogEvent>()
    private val participantPositions = mutableListOf<MeshtasticParticipantPosition>()
    private var now = 0L
    private val repairJournal = FakeRepairJournal()
    private val positionJournal = FakePositionJournal()
    private val profile = IntendedMeshtasticConfiguration(
        "Gateway", "EHN", IntendedLoRa(true, 0, 0, 0, 0, 0f, 1, 0, 0f), "", 1, "EHN",
        ByteString.copyFromUtf8("0123456789abcdef"),
    )
    private val session = MeshtasticSession(
        transport, { state = it }, events::add, { now }, profile, 1, repairJournal, positionJournal,
        { position, _ -> participantPositions.add(position) },
    )

    @Test
    fun participantPositionsRequireVerifiedGroupAndFreshRadioReceptionMetadata() {
        ready()
        val nowMillis = System.currentTimeMillis()
        val reception = (nowMillis / 1_000 - 2).toInt()
        val position = Proto.Position.newBuilder()
            .setLatitudeI(407_746_667).setLongitudeI(-741_706_667)
            .setTimestamp(reception - 30).setPrecisionBits(16)
        val packet = Proto.MeshPacket.newBuilder()
            .setFrom(0x1234abcd).setTo(-1).setChannel(1).setRxTime(reception)
            .setDecoded(Proto.Data.newBuilder().setPortnum(3).setPayload(position.build().toByteString()))
        fun incoming(value: Proto.MeshPacket) {
            receive(Proto.FromRadio.newBuilder().setPacket(value).build())
        }
        val writes = transport.writes.size
        incoming(packet.build())
        assertEquals(1, participantPositions.size)
        val saved = participantPositions.single()
        assertEquals("!1234abcd", saved.endpoint)
        assertEquals(40.7746667, saved.latitude, 0.0000001)
        assertEquals((reception - 30).toLong() * 1_000L, saved.acquiredAt)
        assertEquals(16, saved.precisionBits)
        assertEquals(writes, transport.writes.size)

        for (blocked in listOf(
            packet.clone().setChannel(0).build(),
            packet.clone().setChannel(2).build(),
            packet.clone().setFrom(0xa1b2c3d4.toInt()).build(),
            packet.clone().setTo(0xa1b2c3d4.toInt()).build(),
            packet.clone().setViaMqtt(true).build(),
            packet.clone().setTransportMechanism(7).build(),
            packet.clone().setDelayed(1).build(),
            packet.clone().setRxTime(0).build(),
            packet.clone().setRxTime((nowMillis / 1_000 + 60).toInt()).build(),
            packet.clone().setDecoded(
                Proto.Data.newBuilder().setPortnum(3).setPayload(
                    position.clone().clearLatitudeI().build().toByteString(),
                ),
            ).build(),
            packet.clone().setDecoded(
                Proto.Data.newBuilder().setPortnum(3).setPayload(
                    position.clone().setLatitudeI(900_000_001).build().toByteString(),
                ),
            ).build(),
            packet.clone().setDecoded(
                Proto.Data.newBuilder().setPortnum(3).setPayload(ByteString.copyFrom(byteArrayOf(0x80.toByte()))),
            ).build(),
        )) incoming(blocked)
        assertEquals(1, participantPositions.size)
        incoming(packet.clone().setDecoded(
            Proto.Data.newBuilder().setPortnum(3).setPayload(
                position.clone().setLatitudeI(0).setTimestamp(reception + 1).build().toByteString(),
            ),
        ).build())
        assertEquals(2, participantPositions.size)
        assertEquals(0.0, participantPositions.last().latitude, 0.0)
        assertNull(participantPositions.last().acquiredAt)
        session.pauseForSettingsChange()
        incoming(packet.build())
        assertEquals(2, participantPositions.size)
    }

    @Test
    fun requiresFreshIdentityAndMatchingCompletionBeforeReady() {
        start()
        assertEquals("SYNCING", state.phase)
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce() xor 1).build())
        assertEquals("SYNCING", state.phase)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertEquals("!a1b2c3d4", meshNodeId(requireNotNull(state.localNodeNumber)))
        assertEquals("2.7.26.54e0d8d", state.firmware)
        assertEquals(110, state.hardwareModel)
    }

    @Test
    fun reportsNodePositionSettingsAndClearsThemOnDisconnect() {
        start()
        val position = Proto.PositionConfig.newBuilder()
            .setPositionBroadcastSecs(900)
            .setPositionBroadcastSmartEnabled(true)
            .setFixedPosition(true)
        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(position).build().toByteString(),
        ).build())
        assertEquals(MeshPositionConfiguration(900, true, true), state.positionConfiguration)

        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(Proto.PositionConfig.getDefaultInstance()).build().toByteString(),
        ).build())
        assertEquals(MeshPositionConfiguration(0, false, false), state.positionConfiguration)

        transport.change(ByteStreamConnectionPhase.DISCONNECTED)
        assertNull(state.positionConfiguration)
    }

    @Test
    fun phonePositionIsSentOnlyToLocalNodeWithFreshExternalFix() {
        ready()
        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(Proto.PositionConfig.getDefaultInstance()).build().toByteString(),
        ).build())
        val nowMillis = 1_700_000_000_000L
        val position = PhonePosition(12.3456789, -98.7654321, 5f, nowMillis - 2_000, "gps")
        var completion: Result<Unit>? = null
        assertTrue(session.sendPhonePosition(position, nowMillis) { completion = it }.isSuccess)
        assertTrue(requireNotNull(completion).isSuccess)
        val packet = decodeWrite(transport.writes.last()).packet
        assertEquals(state.localNodeNumber, packet.to)
        assertEquals(0, packet.from)
        assertEquals(3, packet.decoded.portnum)
        val decoded = Proto.Position.parseFrom(packet.decoded.payload)
        assertEquals(123456789, decoded.latitudeI)
        assertEquals(-987654321, decoded.longitudeI)
        assertEquals(3, decoded.locationSource)
        assertEquals(((nowMillis - 2_000) / 1_000).toInt(), decoded.timestamp)
        assertFalse(events.toString().contains("12.3456789"))
    }

    @Test
    fun phonePositionRejectsUnavailableFixedStaleAndInvalidFixes() {
        val nowMillis = 1_700_000_000_000L
        val position = PhonePosition(10.0, 20.0, 5f, nowMillis, "gps")
        assertTrue(session.sendPhonePosition(position, nowMillis) {}.isFailure)
        ready()
        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(
                Proto.PositionConfig.newBuilder().setFixedPosition(true),
            ).build().toByteString(),
        ).build())
        assertTrue(session.sendPhonePosition(position, nowMillis) {}.isFailure)
        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(Proto.PositionConfig.getDefaultInstance()).build().toByteString(),
        ).build())
        val before = transport.writes.size
        for (invalid in listOf(
            position.copy(timestamp = nowMillis - 120_001),
            position.copy(timestamp = nowMillis + 1),
            position.copy(latitude = Double.NaN),
            position.copy(longitude = 181.0),
            position.copy(latitude = 0.0, longitude = 0.0),
        )) {
            assertTrue(session.sendPhonePosition(invalid, nowMillis) {}.isFailure)
        }
        assertEquals(before, transport.writes.size)
        transport.change(ByteStreamConnectionPhase.DISCONNECTED)
        assertTrue(session.sendPhonePosition(position, nowMillis) {}.isFailure)
    }

    @Test
    fun phonePositionDoesNotReportSuccessAfterConnectionChanges() {
        ready()
        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(Proto.PositionConfig.getDefaultInstance()).build().toByteString(),
        ).build())
        val nowMillis = 1_700_000_000_000L
        transport.completeImmediately = false
        var completion: Result<Unit>? = null
        assertTrue(session.sendPhonePosition(PhonePosition(10.0, 20.0, 5f, nowMillis, "gps"), nowMillis) {
            completion = it
        }.isSuccess)
        transport.change(ByteStreamConnectionPhase.DISCONNECTED)
        transport.completions.last()(Result.success(Unit))
        assertTrue(requireNotNull(completion).isFailure)
    }

    @Test
    fun positionControlRestoresChannelsAfterFreshVerification() {
        transport.positionConfig = Proto.PositionConfig.parseFrom(byteArrayOf(0xa0.toByte(), 0x01, 0x07))
        transport.controlChannels = (0..7).map { index ->
            Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else if (index == 1) 2 else 0)
                .setSettings(
                    Proto.ChannelSettings.newBuilder()
                        .setName(if (index == 1) "EHN" else "")
                        .setPsk(if (index == 0) ByteString.copyFrom(byteArrayOf(1)) else if (index == 1) transport.groupKey else ByteString.EMPTY)
                        .setModuleSettings(Proto.ModuleSettings.newBuilder()
                            .setPositionPrecision(if (index == 0) 32 else if (index == 1) 16 else 0)
                            .setIsMuted(index == 1)),
                ).build()
        }
        ready()
        assertTrue(session.applyPositionSettings(false, 3600, true, precision = 32).isSuccess)
        assertEquals("APPLYING", state.phase)
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertTrue(lastAdminCommand().hasBeginEditSettings())
        acknowledgeRepair()
        assertEquals(0, lastAdminCommand().setChannel.index)
        val primary = lastAdminCommand().setChannel
        assertEquals(0, primary.settings.moduleSettings.positionPrecision)
        acknowledgeRepair()
        assertEquals(1, lastAdminCommand().setChannel.index)
        val group = lastAdminCommand().setChannel
        assertTrue(group.settings.moduleSettings.isMuted)
        acknowledgeRepair()
        assertEquals(3600, lastAdminCommand().setConfig.position.positionBroadcastSecs)
        assertTrue(lastAdminCommand().setConfig.position.positionBroadcastSmartEnabled)
        assertTrue(lastAdminCommand().setConfig.position.toByteArray().toList()
            .windowed(3).contains(listOf(0xa0.toByte(), 0x01.toByte(), 0x07.toByte())))
        acknowledgeRepair()
        assertTrue(lastAdminCommand().hasCommitEditSettings())
        acknowledgeRepair()
        assertEquals("RESTARTING", state.phase)

        transport.controlChannels = requireNotNull(transport.controlChannels).toMutableList().apply {
            this[0] = primary
            this[1] = group
        }
        transport.positionConfig = Proto.PositionConfig.newBuilder()
            .setPositionBroadcastSecs(3600).setPositionBroadcastSmartEnabled(true)
            .setBroadcastSmartMinimumIntervalSecs(300).build()
        session.connect()
        now += 100
        session.tick()
        identity(rebootCount = 1)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertFalse(requireNotNull(positionJournal.record).pending)
        assertEquals(false, state.positionBroadcastEnabled)

        val unchanged = requireNotNull(transport.controlChannels)
        transport.controlChannels = unchanged.toMutableList().apply {
            this[3] = this[3].toBuilder().setSettings(
                this[3].settings.toBuilder().setModuleSettings(
                    this[3].settings.moduleSettings.toBuilder().setIsMuted(true),
                ),
            ).build()
        }
        assertTrue(session.applyPositionSettings(true, 3600, true, precision = 32).isSuccess)
        assertEquals("APPLYING", state.phase)
        assertFalse(state.positionBackupConflict)
        acknowledgeRepair()
        val restoredPrimary = lastAdminCommand().setChannel
        assertEquals(32, restoredPrimary.settings.moduleSettings.positionPrecision)
        acknowledgeRepair()
        assertTrue(lastAdminCommand().hasCommitEditSettings())
        acknowledgeRepair()
        transport.controlChannels = requireNotNull(transport.controlChannels).toMutableList().apply {
            this[0] = restoredPrimary
        }
        transport.positionConfig = transport.positionConfig.toBuilder().setPositionBroadcastSecs(3600).build()
        session.connect()
        now += 100
        session.tick()
        identity(rebootCount = 3)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertFalse(requireNotNull(positionJournal.record).pending)
        assertTrue(requireNotNull(positionJournal.record).hasIntended())
        assertTrue(requireNotNull(transport.controlChannels)[3].settings.moduleSettings.isMuted)
        assertEquals(0, requireNotNull(transport.controlChannels)[1].settings.moduleSettings.positionPrecision)
        assertEquals(true, state.positionBroadcastEnabled)
    }

    @Test
    fun incompletePositionChangeRemainsBlockedAfterRestart() {
        val channels = (0..7).map { index ->
            Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else if (index == 1) 2 else 0)
                .setSettings(
                    Proto.ChannelSettings.newBuilder()
                        .setName(if (index == 1) "EHN" else "")
                        .setPsk(if (index == 0) ByteString.copyFrom(byteArrayOf(1)) else if (index == 1) transport.groupKey else ByteString.EMPTY)
                        .setModuleSettings(Proto.ModuleSettings.newBuilder().setPositionPrecision(if (index == 0) 32 else 0)),
                ).build()
        }
        transport.controlChannels = channels
        positionJournal.record = planPositionControl(0xa1b2c3d4.toInt(), 1, channels, null, false, 0, false).record
        start()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun defaultChannelShortIntervalIsRejectedBeforeWriting() {
        transport.controlChannels = positionChannels()
        transport.positionConfig = Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(3600).build()
        ready()
        val before = transport.writes.size
        assertTrue(session.applyPositionSettings(true, 300, false).isFailure)
        assertEquals("READY", state.phase)
        assertTrue(requireNotNull(state.positionControlStatus).contains("3600"))
        assertNull(positionJournal.record)
        val requests = transport.writes.drop(before).map(::decodeWrite).filter { it.hasPacket() }
            .map { Proto.AdminMessage.parseFrom(it.packet.decoded.payload) }
        assertTrue(requests.all { it.hasGetConfigRequest() || it.hasGetChannelRequest() })
    }

    @Test
    fun groupPositionSettingsPersistAndRestoreAfterProfileSave() {
        transport.controlChannels = positionChannels().toMutableList().apply {
            this[1] = withPositionPrecision(this[1], 10)
        }
        ready()
        assertTrue(session.applyPositionSettings(true, 60, true, 1, 10, 60).isSuccess)
        completePositionChange(2)
        assertEquals("READY", state.phase)
        assertEquals(1, state.positionChannel)
        assertEquals(60L, state.positionConfiguration?.broadcastSeconds)
        assertEquals(60L, state.positionConfiguration?.smartMinimumSeconds)
        assertEquals(0, requireNotNull(transport.controlChannels)[0].settings.moduleSettings.positionPrecision)
        assertFalse(requireNotNull(positionJournal.record).pending)

        transport.positionConfig = transport.positionConfig.toBuilder()
            .setPositionBroadcastSecs(3600).setPositionBroadcastSmartEnabled(false)
            .setBroadcastSmartMinimumIntervalSecs(300).build()
        transport.controlChannels = requireNotNull(transport.controlChannels).toMutableList().apply {
            this[0] = withPositionPrecision(this[0], 13)
        }
        session.pauseForSettingsChange()
        session.resumeAfterSettingsChange(profile, 1)
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("APPLYING", state.phase)
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertTrue(session.validateChannelText(0, "test").isFailure)
        completePositionChange(3)
        assertEquals("READY", state.phase)
        assertEquals(60L, state.positionConfiguration?.broadcastSeconds)
        assertEquals(60L, state.positionConfiguration?.smartMinimumSeconds)
        assertEquals(1, state.positionChannel)
    }

    @Test
    fun selectedPositionMismatchCannotBeSilentlyAccepted() {
        val settings = MeshPositionSettings(true, 1, 10, 60, true, 60)
        val plan = planSelectedPositionControl(
            0xa1b2c3d4.toInt(), 1, positionChannels(), settings, 1, Proto.DeviceConfig.getDefaultInstance(),
        )
        positionJournal.record = plan.record
        transport.controlChannels = plan.channels
        transport.positionConfig = Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(3600)
            .setPositionBroadcastSmartEnabled(true).setBroadcastSmartMinimumIntervalSecs(60).build()
        start()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertNull(state.positionIntervalAcceptance)
        assertTrue(session.acceptPositionInterval().isFailure)
        assertTrue(requireNotNull(positionJournal.record).pending)
    }

    @Test
    fun completedPositionSettingsRestoreOnColdStart() {
        val settings = MeshPositionSettings(true, 1, 10, 300, false, 60)
        val channels = positionChannels()
        positionJournal.record = planSelectedPositionControl(
            0xa1b2c3d4.toInt(), 1, channels, settings, 1, Proto.DeviceConfig.getDefaultInstance(),
        ).record.toBuilder().setPending(false).build()
        transport.controlChannels = channels
        transport.positionConfig = Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(3600).build()
        start()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("APPLYING", state.phase)
        completePositionChange(3)
        assertEquals("READY", state.phase)
        assertEquals(300L, state.positionConfiguration?.broadcastSeconds)
        assertEquals(1, state.positionChannel)
        assertFalse(requireNotNull(positionJournal.record).pending)
        receive(Proto.FromRadio.newBuilder().setConfig(
            Proto.Config.newBuilder().setPosition(
                transport.positionConfig.toBuilder().setBroadcastSmartMinimumIntervalSecs(300),
            ).build().toByteString(),
        ).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun completedPositionSettingsAreRestoredOnAnotherVerifiedNode() {
        val settings = MeshPositionSettings(true, 1, 10, 60, false, 60)
        positionJournal.record = planSelectedPositionControl(
            123, 1, positionChannels(), settings, 1, Proto.DeviceConfig.getDefaultInstance(),
        ).record.toBuilder().setPending(false).build()
        transport.controlChannels = positionChannels()
        ready()
        assertEquals("APPLYING", state.phase)
        assertEquals(0xa1b2c3d4.toInt(), requireNotNull(positionJournal.record).nodeNumber)
        completePositionChange(2)
        assertEquals("READY", state.phase)
        assertFalse(requireNotNull(positionJournal.record).pending)
    }

    @Test
    fun unsupportedFirmwareDoesNotAutomaticallyRestorePortablePositionSettings() {
        val settings = MeshPositionSettings(true, 1, 10, 60, false, 60)
        val saved = planSelectedPositionControl(
            123, 1, positionChannels(), settings, 1, Proto.DeviceConfig.getDefaultInstance(),
        ).record.toBuilder().setPending(false).build()
        positionJournal.record = saved
        transport.controlChannels = positionChannels()
        start()
        identity(firmware = "2.8.0")
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(state.detail.contains("not supported"))
        assertEquals(saved, positionJournal.record)
        assertFalse(transport.writes.filter { it.size > 32 }.map(::decodeWrite).filter { it.hasPacket() }
            .any { Proto.AdminMessage.parseFrom(it.packet.decoded.payload).hasBeginEditSettings() })
    }

    @Test
    fun unsupportedFirmwareCanVerifyAlreadyMatchingPortablePositionSettings() {
        val settings = MeshPositionSettings(true, 1, 10, 60, false, 60)
        val plan = planSelectedPositionControl(
            123, 1, positionChannels(), settings, 1, Proto.DeviceConfig.getDefaultInstance(),
        )
        positionJournal.record = plan.record.toBuilder().setPending(false).build()
        transport.controlChannels = plan.channels
        transport.positionConfig = Proto.PositionConfig.newBuilder()
            .setPositionBroadcastSecs(60).setBroadcastSmartMinimumIntervalSecs(60).build()
        start()
        identity(firmware = "2.8.0")
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertFalse(requireNotNull(positionJournal.record).pending)
        assertFalse(transport.writes.filter { it.size > 32 }.map(::decodeWrite).filter { it.hasPacket() }
            .any { Proto.AdminMessage.parseFrom(it.packet.decoded.payload).hasBeginEditSettings() })
    }

    @Test
    fun pendingPositionChangeFromAnotherNodeRemainsBlocked() {
        val settings = MeshPositionSettings(true, 1, 10, 60, false, 60)
        val saved = planSelectedPositionControl(
            123, 1, positionChannels(), settings, 1, Proto.DeviceConfig.getDefaultInstance(),
        ).record
        positionJournal.record = saved
        transport.controlChannels = positionChannels()
        ready()
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertEquals(saved, positionJournal.record)
        assertFalse(transport.writes.filter { it.size > 32 }.map(::decodeWrite).filter { it.hasPacket() }
            .any { Proto.AdminMessage.parseFrom(it.packet.decoded.payload).hasBeginEditSettings() })
    }

    @Test
    fun positionChangesCanBeVerifiedWithZeroRebootCount() {
        transport.controlChannels = positionChannels()
        start()
        identity(rebootCount = 0)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertTrue(session.applyPositionSettings(true, 60, false, 1, 10, 60).isSuccess)
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertEquals(0, requireNotNull(positionJournal.record).rebootCount)
        completePositionChange(0)
        assertEquals("READY", state.phase)
        assertFalse(requireNotNull(positionJournal.record).pending)
    }

    @Test
    fun intervalMismatchRequiresAcceptanceAndFreshVerification() {
        val channels = positionChannels()
        transport.controlChannels = channels
        transport.positionConfig = Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(3600).build()
        positionJournal.record = planPositionControl(0xa1b2c3d4.toInt(), 1, channels, null, true, 300, false).record
        start()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertEquals(3600L, state.positionIntervalAcceptance)
        assertTrue(state.detail.contains("300"))
        assertTrue(state.detail.contains("3600"))
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertTrue(session.acceptPositionInterval().isSuccess)
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertNull(positionJournal.record)
        assertTrue(requireNotNull(state.positionControlStatus).contains("300 seconds was not applied"))
    }

    @Test
    fun intervalAcceptanceDoesNotAcceptNewIntervalOrChangedChannels() {
        val channels = positionChannels()
        transport.controlChannels = channels
        transport.positionConfig = Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(3600).build()
        positionJournal.record = planPositionControl(0xa1b2c3d4.toInt(), 1, channels, null, true, 300, false).record
        start()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertTrue(session.acceptPositionInterval().isSuccess)
        transport.positionConfig = transport.positionConfig.toBuilder().setPositionBroadcastSecs(7200).build()
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertEquals(7200L, state.positionIntervalAcceptance)
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertTrue(session.acceptPositionInterval().isSuccess)
        transport.controlChannels = channels.toMutableList().apply {
            this[2] = withPositionPrecision(this[2], 8)
        }
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertNull(state.positionIntervalAcceptance)
        assertTrue(requireNotNull(positionJournal.record).pending)
        transport.controlChannels = channels
        transport.positionConfig = transport.positionConfig.toBuilder().setPositionBroadcastSmartEnabled(true).build()
        session.connect()
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertNull(state.positionIntervalAcceptance)
        assertTrue(requireNotNull(positionJournal.record).pending)
    }

    @Test
    fun intervalAcceptanceDoesNotClearJournalWhenProfileChanges() {
        val channels = positionChannels()
        transport.controlChannels = channels
        transport.positionConfig = Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(3600).build()
        positionJournal.record = planPositionControl(0xa1b2c3d4.toInt(), 1, channels, null, true, 300, false).record
        start()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertTrue(session.acceptPositionInterval().isSuccess)
        transport.lora = transport.lora.toBuilder().setRegion(2).build()
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertNull(state.positionIntervalAcceptance)
        assertTrue(requireNotNull(positionJournal.record).pending)
        assertNull(repairJournal.pending)
    }

    @Test
    fun positionControlDoesNotWriteWhenJournalCannotBePersisted() {
        transport.controlChannels = (0..7).map { index ->
            Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else if (index == 1) 2 else 0)
                .setSettings(
                    Proto.ChannelSettings.newBuilder()
                        .setName(if (index == 1) "EHN" else "")
                        .setPsk(if (index == 0) ByteString.copyFrom(byteArrayOf(1)) else if (index == 1) transport.groupKey else ByteString.EMPTY)
                        .setModuleSettings(Proto.ModuleSettings.newBuilder().setPositionPrecision(if (index == 0) 32 else 0)),
                ).build()
        }
        ready()
        positionJournal.reject = true
        val before = transport.writes.size
        session.applyPositionSettings(false, 3600, false)
        assertEquals("ERROR", state.phase)
        val requests = transport.writes.drop(before).map(::decodeWrite).filter { it.hasPacket() }
            .map { Proto.AdminMessage.parseFrom(it.packet.decoded.payload) }
        assertTrue(requests.all { it.hasGetConfigRequest() || it.hasGetChannelRequest() })
    }

    @Test
    fun operatorCanDiscardConflictedBackupWithoutChangingNode() {
        val channels = (0..7).map { index ->
            Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else if (index == 1) 2 else 0)
                .setSettings(
                    Proto.ChannelSettings.newBuilder()
                        .setName(if (index == 1) "EHN" else "")
                        .setPsk(if (index == 0) ByteString.copyFrom(byteArrayOf(1)) else if (index == 1) transport.groupKey else ByteString.EMPTY)
                        .setModuleSettings(Proto.ModuleSettings.newBuilder().setPositionPrecision(if (index == 0) 32 else 0)),
                ).build()
        }
        val off = planPositionControl(0xa1b2c3d4.toInt(), 1, channels, null, false, 0, false)
        positionJournal.record = off.record.toBuilder().setPending(false).build()
        transport.controlChannels = off.channels.toMutableList().apply {
            this[3] = this[3].toBuilder().setSettings(
                this[3].settings.toBuilder().setModuleSettings(
                    this[3].settings.moduleSettings.toBuilder().setIsMuted(true),
                ),
            ).build()
        }
        ready()
        assertTrue(session.applyPositionSettings(true, 3600, false).isSuccess)
        assertTrue(state.positionBackupConflict)
        val before = transport.writes.size
        assertTrue(session.discardPositionBackup().isSuccess)
        assertNull(positionJournal.record)
        assertFalse(state.positionBackupConflict)
        assertEquals(before, transport.writes.size)
    }

    @Test
    fun missingOrMismatchedProfileBlocksAllTextWithoutExposingKey() {
        session.setIntendedConfiguration(null, 1)
        start()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertNotNull(state.observedProfile)
        assertTrue(session.validateChannelText(0, "test").isFailure)

        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        session.setIntendedConfiguration(profile, 1)
        now += 100
        session.tick()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("APPLYING", state.phase)
        assertTrue(session.validateDirectText("!1234abcd", 0, "test").isFailure)
        assertFalse(state.toString().contains("fedcba9876543210"))
        assertFalse(events.toString().contains("fedcba9876543210"))
    }

    @Test
    fun repairWaitsForAcknowledgementsAndFreshMatchingReadback() {
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        ready()
        assertEquals("APPLYING", state.phase)
        assertNotNull(repairJournal.pending)
        assertTrue(session.validateChannelText(0, "test").isFailure)
        assertTrue(lastAdminCommand().hasBeginEditSettings())

        acknowledgeRepair()
        assertTrue(lastAdminCommand().hasSetChannel())
        assertEquals(profile.groupKeyBase64(), java.util.Base64.getEncoder().encodeToString(lastAdminCommand().setChannel.settings.psk.toByteArray()))
        acknowledgeRepair()
        assertTrue(lastAdminCommand().hasCommitEditSettings())
        acknowledgeRepair()
        assertEquals("RESTARTING", state.phase)
        assertTrue(session.validateChannelText(0, "test").isFailure)

        transport.groupKey = ByteString.copyFromUtf8("0123456789abcdef")
        session.connect()
        now += 100
        session.tick()
        identity(rebootCount = 1)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertNull(repairJournal.pending)
        transport.change(ByteStreamConnectionPhase.ERROR)
        assertTrue(state.detail.contains("reconnecting"))
        now += 3_000
        session.tick()
        assertEquals("SYNCING", state.phase)
        now += 100
        session.tick()
        identity(rebootCount = 0)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
    }

    @Test
    fun repairPreservesSnapshotFieldsAndUsesFreshAdminPasskey() {
        transport.owner = Proto.User.parseFrom(byteArrayOf(0x30, 0x01)).toBuilder()
            .setLongName("Old").setShortName("OLD").build()
        transport.lora = Proto.LoRaConfig.parseFrom(byteArrayOf(0x40, 0x03)).toBuilder()
            .setRegion(2).setUsePreset(true).build()
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        ready()
        val passkey = ByteString.copyFromUtf8("12345678")
        assertEquals(passkey, lastAdminCommand().sessionPasskey)
        acknowledgeRepair()
        val owner = lastAdminCommand().setOwner
        assertEquals("Gateway", owner.longName)
        assertTrue(owner.toByteArray().toList().windowed(2).contains(listOf(0x30.toByte(), 0x01.toByte())))
        acknowledgeRepair()
        assertTrue(lastAdminCommand().hasSetChannel())
        acknowledgeRepair()
        val lora = lastAdminCommand().setConfig.lora
        assertEquals(1, lora.region)
        assertTrue(lora.toByteArray().toList().windowed(2).contains(listOf(0x40.toByte(), 0x03.toByte())))
        acknowledgeRepair()
        assertTrue(lastAdminCommand().hasCommitEditSettings())
        assertFalse(events.toString().contains("12345678"))
    }

    @Test
    fun usbErrorDuringRepairRestartAutomaticallyReconnectsAndVerifies() {
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        ready()
        acknowledgeRepair()
        acknowledgeRepair()
        acknowledgeRepair()
        assertEquals("RESTARTING", state.phase)
        transport.change(ByteStreamConnectionPhase.ERROR)
        assertEquals("ERROR", state.phase)
        assertTrue(state.detail.contains("reconnecting"))
        now += 2_999
        session.tick()
        assertEquals(1, transport.connectCount)
        now += 1
        session.tick()
        assertEquals(2, transport.connectCount)
        assertEquals("SYNCING", state.phase)
        transport.groupKey = ByteString.copyFromUtf8("0123456789abcdef")
        now += 100
        session.tick()
        identity(rebootCount = 2)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertNull(repairJournal.pending)
    }

    @Test
    fun interruptedRepairRemainsBlockedWhenFreshReadbackDiffers() {
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        ready()
        val request = decodeWrite(transport.writes.last()).packet
        receiveRepairAck(request.id xor 1, 0)
        assertEquals("APPLYING", state.phase)
        receiveRepairAck(request.id, 33)
        assertEquals("ERROR", state.phase)
        assertNotNull(repairJournal.pending)

        val otherTransport = FakeTransport()
        otherTransport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        val otherSession = MeshtasticSession(otherTransport, { state = it }, events::add, { now }, profile, 1, repairJournal)
        otherSession.connect()
        now += 100
        otherSession.tick()
        fun receiveOther(message: Proto.FromRadio) {
            otherSession.onBytesReceived(MeshtasticSerialFraming.encode(message.toByteArray()))
        }
        receiveOther(Proto.FromRadio.newBuilder().setMyInfo(
            Proto.MyNodeInfo.newBuilder().setMyNodeNum(0xa1b2c3d4.toInt()).setRebootCount(1),
        ).build())
        receiveOther(Proto.FromRadio.newBuilder().setMetadata(
            Proto.DeviceMetadata.newBuilder().setFirmwareVersion("2.7.26.54e0d8d"),
        ).build())
        receiveOther(Proto.FromRadio.newBuilder().setChannel(
            Proto.Channel.newBuilder().setIndex(0).setRole(1),
        ).build())
        val configNonce = otherTransport.writes.mapNotNull {
            if (it.size > 4 && it[0] == 0x94.toByte()) decodeWrite(it) else null
        }.last { it.hasWantConfigId() }.wantConfigId
        receiveOther(Proto.FromRadio.newBuilder().setConfigCompleteId(configNonce).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(state.detail.contains("still differs"))
        assertNull(repairJournal.pending)

        otherTransport.groupKey = ByteString.copyFromUtf8("0123456789abcdef")
        otherSession.connect()
        now += 100
        otherSession.tick()
        receiveOther(Proto.FromRadio.newBuilder().setMyInfo(
            Proto.MyNodeInfo.newBuilder().setMyNodeNum(0xa1b2c3d4.toInt()).setRebootCount(2),
        ).build())
        receiveOther(Proto.FromRadio.newBuilder().setMetadata(
            Proto.DeviceMetadata.newBuilder().setFirmwareVersion("2.7.26.54e0d8d"),
        ).build())
        receiveOther(Proto.FromRadio.newBuilder().setChannel(
            Proto.Channel.newBuilder().setIndex(0).setRole(1),
        ).build())
        val nextNonce = otherTransport.writes.mapNotNull {
            if (it.size > 4 && it[0] == 0x94.toByte()) decodeWrite(it) else null
        }.last { it.hasWantConfigId() }.wantConfigId
        receiveOther(Proto.FromRadio.newBuilder().setConfigCompleteId(nextNonce).build())
        assertEquals("READY", state.phase)
        assertNull(repairJournal.pending)
    }

    @Test
    fun failedJournalPreventsAnyRepairWrite() {
        repairJournal.reject = true
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        ready()
        assertEquals("ERROR", state.phase)
        assertTrue(state.detail.contains("pending configuration repair"))
        assertFalse(transport.writes.filter { it.size > 4 && it[0] == 0x94.toByte() }
            .map(::decodeWrite).filter { it.hasPacket() }
            .map { Proto.AdminMessage.parseFrom(it.packet.decoded.payload) }
            .any { it.hasBeginEditSettings() })
    }

    @Test
    fun pendingRepairFromAnotherNodeRemainsBlocked() {
        repairJournal.pending = PendingMeshtasticRepair(123, 0)
        ready()
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertNotNull(repairJournal.pending)
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun repairWithZeroRebootCountRequiresFreshReadback() {
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        start()
        identity(rebootCount = 0)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("APPLYING", state.phase)
        assertNotNull(repairJournal.pending)
        acknowledgeRepair()
        acknowledgeRepair()
        acknowledgeRepair()
        assertEquals("RESTARTING", state.phase)
        assertTrue(session.validateChannelText(0, "test").isFailure)
        transport.groupKey = ByteString.copyFromUtf8("0123456789abcdef")
        now += 5_000
        session.tick()
        assertEquals("SYNCING", state.phase)
        now += 100
        session.tick()
        identity(rebootCount = 0)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
        assertNull(repairJournal.pending)
    }

    @Test
    fun repairTimeoutLeavesSendsBlockedAndJournalPending() {
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        ready()
        assertEquals("APPLYING", state.phase)
        now += 10_000
        session.tick()
        assertEquals("ERROR", state.phase)
        assertNotNull(repairJournal.pending)
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun unsupportedFirmwareBlocksMismatchWithoutWritingConfiguration() {
        transport.groupKey = ByteString.copyFromUtf8("fedcba9876543210")
        start()
        identity(firmware = "2.8.0")
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(state.detail.contains("not supported"))
        assertNull(repairJournal.pending)
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun missingReadbackTimesOutAndStaleResponsesCannotMakeReady() {
        transport.autoRespond = false
        start()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("VERIFYING", state.phase)
        val request = decodeWrite(transport.writes.last()).packet
        val staleResponse = Proto.AdminMessage.newBuilder()
            .setGetOwnerResponse(Proto.User.newBuilder().setLongName("Gateway").setShortName("EHN"))
            .build()
        receive(
            Proto.FromRadio.newBuilder().setPacket(
                Proto.MeshPacket.newBuilder().setFrom(0xa1b2c3d4.toInt()).setDecoded(
                    Proto.Data.newBuilder().setPortnum(6).setRequestId(request.id xor 1)
                        .setPayload(staleResponse.toByteString()),
                ),
            ).build(),
        )
        assertEquals("VERIFYING", state.phase)
        receive(
            Proto.FromRadio.newBuilder().setPacket(
                Proto.MeshPacket.newBuilder().setFrom(0x1234abcd).setDecoded(
                    Proto.Data.newBuilder().setPortnum(6).setRequestId(request.id)
                        .setPayload(staleResponse.toByteString()),
                ),
            ).build(),
        )
        assertEquals("VERIFYING", state.phase)
        now += 10_000
        session.tick()
        assertEquals("ERROR", state.phase)
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun profileChangesBlockSendsWithoutPeriodicReverification() {
        ready()
        val before = transport.writes.size
        now += 30_000
        session.tick()
        now += 300_000
        session.tick()
        assertEquals("READY", state.phase)
        assertTrue(session.validateChannelText(0, "test").isSuccess)
        assertTrue(transport.writes.drop(before).all {
            decodeWrite(it).payloadVariantCase == Proto.ToRadio.PayloadVariantCase.HEARTBEAT
        })
        session.pauseForSettingsChange()
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(session.validateDirectText("!1234abcd", 0, "test").isFailure)
        session.setIntendedConfiguration(profile, 0)
        now += 100
        session.tick()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(state.detail.contains("group channel index"))
    }

    @Test
    fun settingsSaveStartsOnlyOneSyncRegardlessOfCollectorOrder() {
        ready()
        val changed = IntendedMeshtasticConfiguration(
            "Updated", "EHN", profile.lora, "", 1, "EHN",
            ByteString.copyFromUtf8("0123456789abcdef"),
        )
        session.pauseForSettingsChange()
        val before = transport.writes.size
        session.setIntendedConfiguration(changed, 1)
        session.resumeAfterSettingsChange(changed, 1)
        assertEquals(before + 1, transport.writes.size)

        session.pauseForSettingsChange()
        val next = transport.writes.size
        session.resumeAfterSettingsChange(profile, 1)
        session.setIntendedConfiguration(profile, 1)
        assertEquals(next + 1, transport.writes.size)

        session.pauseForSettingsChange()
        val unchanged = transport.writes.size
        session.resumeAfterSettingsChange(profile, 1)
        assertEquals(unchanged + 1, transport.writes.size)
    }

    @Test
    fun observedChannelChangeBlocksUntilReconnectWithoutAnotherAdminRead() {
        ready()
        val before = transport.writes.size
        receive(Proto.FromRadio.newBuilder().setChannel(
            Proto.Channel.newBuilder().setIndex(1).setRole(0),
        ).build())
        assertEquals("CONFIG_BLOCKED", state.phase)
        assertTrue(state.detail.contains("Reconnect"))
        assertTrue(session.validateChannelText(0, "test").isFailure)
        assertEquals(before, transport.writes.size)
        session.connect()
        now += 100
        session.tick()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
    }

    @Test
    fun rejectedAdminReadbackKeepsTextBlocked() {
        transport.autoRespond = false
        start()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        val request = decodeWrite(transport.writes.last()).packet
        receive(
            Proto.FromRadio.newBuilder().setPacket(
                Proto.MeshPacket.newBuilder().setFrom(0xa1b2c3d4.toInt()).setDecoded(
                    Proto.Data.newBuilder().setPortnum(5).setRequestId(request.id)
                        .setPayload(Proto.Routing.newBuilder().setErrorReason(33).build().toByteString()),
                ),
            ).build(),
        )
        assertEquals("ERROR", state.phase)
        assertTrue(state.detail.contains("rejected"))
        assertTrue(session.validateChannelText(0, "test").isFailure)
    }

    @Test
    fun incompleteConfigAndTimeoutFailVisiblyAndReconnectCanRetry() {
        start()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("ERROR", state.phase)
        session.connect()
        now += 60_000
        session.tick()
        assertEquals("ERROR", state.phase)
        assertTrue(state.detail.contains("timed out"))
        session.connect()
        assertEquals("SYNCING", state.phase)
    }

    @Test
    fun readsIndependentPythonSdkPacketFixtureWithoutRelayingOrAcknowledging() {
        ready()
        val writesBefore = transport.writes.size
        // Synthetic fixture encoded by the existing Meshtastic Python SDK.
        receiveHex("121c0dd4c3b2a115ffffffff180122090801120568656c6c6f357b000000")
        val event = events.last()
        assertEquals("TEXT_RX", event.kind)
        assertEquals("!a1b2c3d4", event.source)
        assertEquals("broadcast", event.destination)
        assertEquals("123", event.packetId)
        assertTrue(event.detail.contains("ch=1"))
        assertTrue(event.detail.endsWith("hello"))
        assertEquals("hello", event.text)
        assertFalse(event.isDirectToLocalNode)
        assertEquals(1L, state.receivedPackets)
        assertEquals(writesBefore, transport.writes.size)
    }

    @Test
    fun incomingPacketsRequireFreshVerificationAfterReconnectAndTimeout() {
        fun incomingText() {
            receive(Proto.FromRadio.newBuilder().setPacket(
                Proto.MeshPacket.newBuilder().setFrom(0x1234abcd).setTo(0xa1b2c3d4.toInt())
                    .setDecoded(Proto.Data.newBuilder().setPortnum(1).setPayload(ByteString.copyFromUtf8("hello"))),
            ).build())
        }
        ready()
        incomingText()
        assertEquals("TEXT_RX", events.last().kind)
        session.connect()
        now += 100
        session.tick()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce() + 1).build())
        incomingText()
        assertEquals("UNVERIFIED_PACKET", events.last().kind)
        now += 60_000
        session.tick()
        assertEquals("ERROR", state.phase)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        incomingText()
        assertEquals("UNVERIFIED_PACKET", events.last().kind)
        session.connect()
        now += 100
        session.tick()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        incomingText()
        assertEquals("TEXT_RX", events.last().kind)
    }

    @Test
    fun registrationMetadataRequiresValidRemoteSenderAndKnownLocalDirectDestination() {
        start()
        fun textPacket(from: Int, to: Int, port: Int = 1, payload: ByteString = ByteString.copyFromUtf8("register")) {
            receive(
                Proto.FromRadio.newBuilder().setPacket(
                    Proto.MeshPacket.newBuilder().setFrom(from).setTo(to).setDecoded(
                        Proto.Data.newBuilder().setPortnum(port).setPayload(payload),
                    ),
                ).build(),
            )
        }
        val local = 0xa1b2c3d4.toInt()
        val remote = 0x1234abcd
        textPacket(remote, local)
        assertEquals("UNVERIFIED_PACKET", events.last().kind)
        identity()
        textPacket(remote, local)
        assertEquals("UNVERIFIED_PACKET", events.last().kind)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        val writesBefore = transport.writes.size
        textPacket(remote, local)
        assertTrue(events.last().isDirectToLocalNode)
        assertTrue(events.last().isFromRemoteNode)
        assertEquals(0, events.last().channelIndex)
        assertEquals("register", events.last().text)
        for ((from, to) in listOf(remote to -1, remote to 42, local to local, 0 to local, -1 to local)) {
            textPacket(from, to)
            assertFalse(events.last().isDirectToLocalNode)
        }
        textPacket(remote, local, port = 6)
        assertNull(events.last().text)
        assertFalse(events.last().detail.contains("register"))
        textPacket(remote, local, payload = ByteString.copyFrom(byteArrayOf(0xc3.toByte(), 0x28)))
        assertNull(events.last().text)
        assertEquals(writesBefore, transport.writes.size)
    }

    @Test
    fun configurationSecretsAndNonTextPayloadsNeverEnterStateOrLogs() {
        ready()
        val secret = "synthetic-test-secret-not-a-key"
        receive(Proto.FromRadio.newBuilder().setConfig(ByteString.copyFromUtf8(secret)).build())
        receive(
            Proto.FromRadio.newBuilder().setChannel(
                Proto.Channel.newBuilder().setIndex(1).setRole(2).setSettings(
                    Proto.ChannelSettings.newBuilder()
                        .setName("EHN")
                        .setPsk(ByteString.copyFromUtf8(secret)),
                ),
            ).build(),
        )
        receive(
            Proto.FromRadio.newBuilder().setPacket(
                Proto.MeshPacket.newBuilder().setDecoded(
                    Proto.Data.newBuilder().setPortnum(6).setPayload(ByteString.copyFromUtf8(secret)),
                ),
            ).build(),
        )
        assertFalse(state.toString().contains(secret))
        assertFalse(events.toString().contains(secret))
        assertEquals("PORT_6_RX", events.last().kind)
    }

    @Test
    fun disconnectClearsParserAndReconnectRequiresFreshInventory() {
        start()
        identity()
        val previousNonce = nonce()
        val interrupted = MeshtasticSerialFraming.encode(
            Proto.FromRadio.newBuilder().setConfigCompleteId(previousNonce).build().toByteArray(),
        )
        session.onBytesReceived(interrupted.copyOfRange(0, 5))
        transport.change(ByteStreamConnectionPhase.DISCONNECTED)
        transport.change(ByteStreamConnectionPhase.CONNECTED)
        assertTrue(state.channels.isEmpty())
        assertNull(state.localNodeNumber)
        now += 100
        session.tick()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        assertEquals("READY", state.phase)
    }

    @Test
    fun rejectedAndFailedWritesAreErrorsAndOldCompletionsCannotBreakNewSession() {
        transport.reject = true
        start()
        assertEquals("ERROR", state.phase)
        transport.reject = false
        transport.completeImmediately = false
        session.connect()
        val stale = transport.completions.last()
        session.connect()
        stale(Result.failure(java.io.IOException("old write")))
        assertEquals("SYNCING", state.phase)
        transport.completions.last()(Result.failure(java.io.IOException("current write")))
        assertEquals("ERROR", state.phase)
        assertTrue(state.detail.contains("current write"))
    }

    @Test
    fun heartbeatIsLocalApiOnlyAndStopsAfterClose() {
        start()
        now = 30_000
        session.tick()
        val heartbeat = decodeWrite(transport.writes.last())
        assertEquals(Proto.ToRadio.PayloadVariantCase.HEARTBEAT, heartbeat.payloadVariantCase)
        session.close()
        val count = transport.writes.size
        now = 90_000
        session.tick()
        transport.change(ByteStreamConnectionPhase.CONNECTED)
        assertEquals("DISCONNECTED", state.phase)
        assertEquals(count, transport.writes.size)
        assertTrue(transport.closed)
    }

    private fun start() {
        session.connect()
        now += 100
        session.tick()
    }

    @Test
    fun directTextMatchesIndependentSdkFixtureAndAllowsImmediateNextSend() {
        ready()
        val before = transport.writes.size
        var completed = false
        assertTrue(session.sendDirectText("!1234abcd", 0, "hello", 42) { completed = it.isSuccess }.isSuccess)
        assertTrue(completed)
        val expected = "0a1a0dd4c3b2a115cdab341222090801120568656c6c6f352a000000"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(expected, transport.writes.last().drop(4).toByteArray())
        assertEquals(before + 1, transport.writes.size)
        assertTrue(session.validateDirectText("!1234abcd", 0, "hello").isSuccess)
        assertTrue(session.sendDirectText("!1234abcd", 0, "again", 43) {}.isSuccess)
        assertEquals(before + 2, transport.writes.size)
    }

    @Test
    fun directTextRejectsUnsafeTargetsChannelsAndUtf8ByteOverflowWithoutWriting() {
        assertTrue(session.validateDirectText("!1234abcd", 0, "hello").isFailure)
        start()
        assertTrue(session.validateDirectText("!1234abcd", 0, "hello").isFailure)
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
        val before = transport.writes.size
        for (destination in listOf("!ffffffff", "!00000000", "!a1b2c3d4", "not-a-node")) {
            assertTrue(session.sendDirectText(destination, 0, "hello", 42) { fail() }.isFailure)
        }
        assertTrue(session.sendDirectText("!1234abcd", 7, "hello", 42) { fail() }.isFailure)
        assertTrue(session.sendDirectText("!1234abcd", 0, " ", 42) { fail() }.isFailure)
        assertTrue(session.sendDirectText("!1234abcd", 0, "x".repeat(234), 42) { fail() }.isFailure)
        assertTrue(session.sendDirectText("!1234abcd", 0, "\u00e9".repeat(117), 42) { fail() }.isFailure)
        assertTrue(session.sendDirectText("!1234abcd", 0, "hello", 0) { fail() }.isFailure)
        assertEquals(before, transport.writes.size)
        assertTrue(session.sendDirectText("!1234abcd", 0, "\u00e9".repeat(116) + "a", 42) {}.isSuccess)
        assertEquals(233, decodeWrite(transport.writes.last()).packet.decoded.payload.size())
    }

    @Test
    fun directWriteRejectionOverlapAndStaleCompletionCannotReportDeliverySuccess() {
        ready()
        transport.reject = true
        assertTrue(session.sendDirectText("!1234abcd", 0, "hello", 42) { fail() }.isFailure)
        transport.reject = false
        transport.completeImmediately = false
        var completed: Result<Unit>? = null
        assertTrue(session.sendDirectText("!1234abcd", 0, "hello", 43) { completed = it }.isSuccess)
        assertTrue(session.sendDirectText("!1234abcd", 0, "again", 44) { fail() }.isFailure)
        assertTrue(session.sendChannelText(0, "again", 45) { fail() }.isFailure)
        transport.change(ByteStreamConnectionPhase.DISCONNECTED)
        transport.completions.last()(Result.success(Unit))
        assertTrue(requireNotNull(completed).isFailure)
        assertTrue(completed?.exceptionOrNull()?.message.orEmpty().contains("unknown"))
    }

    private fun ready() {
        start()
        identity()
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
    }

    @Test
    fun channelTextSendsOneBroadcastAndAllowsImmediateChannelAndDirectSends() {
        ready()
        receive(
            Proto.FromRadio.newBuilder().setChannel(
                Proto.Channel.newBuilder().setIndex(1).setRole(2)
                    .setSettings(
                        Proto.ChannelSettings.newBuilder().setName("EHN")
                            .setPsk(ByteString.copyFromUtf8("0123456789abcdef")),
                    ),
            ).build(),
        )
        val before = transport.writes.size
        assertTrue(session.sendChannelText(1, "hello", 42) {}.isSuccess)
        val packet = decodeWrite(transport.writes.last()).packet
        assertEquals(-1, packet.to)
        assertEquals(1, packet.channel)
        assertEquals(1, packet.decoded.portnum)
        assertEquals("hello", packet.decoded.payload.toStringUtf8())
        assertEquals(before + 1, transport.writes.size)
        val expected = "0a1c0dd4c3b2a115ffffffff180122090801120568656c6c6f352a000000"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(expected, transport.writes.last().drop(4).toByteArray())
        assertTrue(session.sendChannelText(0, "next channel", 43) {}.isSuccess)
        assertEquals(0, decodeWrite(transport.writes.last()).packet.channel)
        assertTrue(session.sendDirectText("!1234abcd", 0, "hello", 44) {}.isSuccess)
        assertTrue(session.sendChannelText(1, "again", 45) {}.isSuccess)
        assertEquals(before + 4, transport.writes.size)
    }

    @Test
    fun channelTextRequiresReadyEnabledChannelAndValidPayloadWithoutWriting() {
        assertTrue(session.sendChannelText(0, "hello", 42) { fail() }.isFailure)
        ready()
        val before = transport.writes.size
        assertTrue(session.sendChannelText(7, "hello", 42) { fail() }.isFailure)
        assertTrue(session.sendChannelText(0, " ", 42) { fail() }.isFailure)
        assertTrue(session.sendChannelText(0, "\u00e9".repeat(117), 42) { fail() }.isFailure)
        assertEquals(before, transport.writes.size)
        receive(Proto.FromRadio.newBuilder().setChannel(Proto.Channel.newBuilder().setIndex(0).setRole(0)).build())
        assertTrue(session.sendChannelText(0, "hello", 42) { fail() }.isFailure)
        assertEquals(before, transport.writes.size)
    }

    private fun identity(rebootCount: Int = 1, firmware: String = "2.7.26.54e0d8d") {
        receive(Proto.FromRadio.newBuilder().setMyInfo(
            Proto.MyNodeInfo.newBuilder().setMyNodeNum(0xa1b2c3d4.toInt()).setRebootCount(rebootCount),
        ).build())
        receive(Proto.FromRadio.newBuilder().setMetadata(
            Proto.DeviceMetadata.newBuilder().setFirmwareVersion(firmware).setHwModel(110),
        ).build())
        receive(
            Proto.FromRadio.newBuilder().setChannel(
                Proto.Channel.newBuilder().setIndex(0).setRole(1)
                    .setSettings(Proto.ChannelSettings.newBuilder().setPsk(ByteString.copyFrom(byteArrayOf(1)))),
            ).build(),
        )
    }

    private fun positionChannels(): List<Proto.Channel> = (0..7).map { index ->
        Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else if (index == 1) 2 else 0)
            .setSettings(
                Proto.ChannelSettings.newBuilder()
                    .setName(if (index == 1) "EHN" else "")
                    .setPsk(if (index == 0) ByteString.copyFrom(byteArrayOf(1)) else if (index == 1) transport.groupKey else ByteString.EMPTY)
                    .setModuleSettings(Proto.ModuleSettings.newBuilder().setPositionPrecision(if (index == 0) 13 else 0)),
            ).build()
    }

    private fun nonce(): Int = transport.writes
        .filter { it.first() == 0x94.toByte() }
        .map(::decodeWrite)
        .last { it.payloadVariantCase == Proto.ToRadio.PayloadVariantCase.WANT_CONFIG_ID }
        .wantConfigId

    private fun decodeWrite(bytes: ByteArray): Proto.ToRadio =
        Proto.ToRadio.parseFrom(bytes.copyOfRange(4, bytes.size))

    private fun lastAdminCommand(): Proto.AdminMessage =
        Proto.AdminMessage.parseFrom(decodeWrite(transport.writes.last()).packet.decoded.payload)

    private fun acknowledgeRepair() = receiveRepairAck(decodeWrite(transport.writes.last()).packet.id, 0)

    private fun completePositionChange(rebootCount: Int) {
        var remaining = 12
        while (state.phase == "APPLYING" && remaining-- > 0) {
            val command = lastAdminCommand()
            if (command.hasSetChannel()) {
                transport.controlChannels = requireNotNull(transport.controlChannels).toMutableList().apply {
                    this[command.setChannel.index] = command.setChannel
                }
            }
            if (command.hasSetConfig()) transport.positionConfig = command.setConfig.position
            acknowledgeRepair()
        }
        assertEquals("RESTARTING", state.phase)
        session.connect()
        now += 100
        session.tick()
        identity(rebootCount = rebootCount)
        receive(Proto.FromRadio.newBuilder().setConfigCompleteId(nonce()).build())
    }

    private fun receiveRepairAck(requestId: Int, error: Int) {
        receive(Proto.FromRadio.newBuilder().setPacket(
            Proto.MeshPacket.newBuilder().setFrom(0xa1b2c3d4.toInt()).setDecoded(
                Proto.Data.newBuilder().setPortnum(5).setRequestId(requestId)
                    .setPayload(Proto.Routing.newBuilder().setErrorReason(error).build().toByteString()),
            ),
        ).build())
    }

    private fun receive(message: Proto.FromRadio) {
        session.onBytesReceived(MeshtasticSerialFraming.encode(message.toByteArray()))
    }

    private fun receiveHex(hex: String) {
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        session.onBytesReceived(MeshtasticSerialFraming.encode(bytes))
    }

    private class FakeRepairJournal : MeshtasticRepairJournal {
        var pending: PendingMeshtasticRepair? = null
        var reject = false
        override fun load(): Result<PendingMeshtasticRepair?> = Result.success(pending)
        override fun begin(repair: PendingMeshtasticRepair): Result<Unit> =
            if (reject) Result.failure(IllegalStateException("journal unavailable")) else {
                pending = repair
                Result.success(Unit)
            }
        override fun clear(): Result<Unit> {
            pending = null
            return Result.success(Unit)
        }
    }

    private class FakePositionJournal : MeshtasticPositionJournal {
        var record: Proto.StoredPositionControl? = null
        var reject = false
        override fun load(): Result<Proto.StoredPositionControl?> = Result.success(record)
        override fun save(record: Proto.StoredPositionControl): Result<Unit> {
            if (reject) return Result.failure(IllegalStateException("journal unavailable"))
            this.record = record
            return Result.success(Unit)
        }
        override fun clear(): Result<Unit> {
            record = null
            return Result.success(Unit)
        }
    }

    private class FakeTransport : ByteStreamTransport {
        override val kind = ByteStreamTransportKind.USB_SERIAL
        var listener: ByteStreamListener? = null
        val writes = mutableListOf<ByteArray>()
        val completions = mutableListOf<(Result<Unit>) -> Unit>()
        var reject = false
        var completeImmediately = true
        var closed = false
        var autoRespond = true
        var connectCount = 0
        var groupKey: ByteString = ByteString.copyFromUtf8("0123456789abcdef")
        var owner: Proto.User = Proto.User.newBuilder().setLongName("Gateway").setShortName("EHN").build()
        var lora: Proto.LoRaConfig = Proto.LoRaConfig.newBuilder().setRegion(1).setUsePreset(true).build()
        var positionConfig: Proto.PositionConfig = Proto.PositionConfig.getDefaultInstance()
        var deviceConfig: Proto.DeviceConfig = Proto.DeviceConfig.getDefaultInstance()
        var controlChannels: List<Proto.Channel>? = null

        override fun connect(listener: ByteStreamListener) {
            connectCount++
            this.listener = listener
            change(ByteStreamConnectionPhase.CONNECTED)
        }

        override fun write(bytes: ByteArray, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
            if (reject) return Result.failure(java.io.IOException("rejected"))
            writes.add(bytes)
            completions.add(onComplete)
            if (completeImmediately) onComplete(Result.success(Unit))
            if (autoRespond && bytes.size > 4 && bytes[0] == 0x94.toByte()) {
                val message = Proto.ToRadio.parseFrom(bytes.copyOfRange(4, bytes.size))
                if (message.hasPacket() && message.packet.decoded.portnum == 6) {
                    respond(message.packet)
                }
            }
            return Result.success(Unit)
        }

        private fun respond(packet: Proto.MeshPacket) {
            val request = Proto.AdminMessage.parseFrom(packet.decoded.payload)
            val response = Proto.AdminMessage.newBuilder().setSessionPasskey(ByteString.copyFromUtf8("12345678"))
            when (request.payloadVariantCase) {
                Proto.AdminMessage.PayloadVariantCase.GET_OWNER_REQUEST ->
                    response.setGetOwnerResponse(owner)
                Proto.AdminMessage.PayloadVariantCase.GET_CONFIG_REQUEST ->
                    response.setGetConfigResponse(
                        when (request.getConfigRequest) {
                            0 -> Proto.Config.newBuilder().setDevice(deviceConfig)
                            1 -> Proto.Config.newBuilder().setPosition(positionConfig)
                            else -> Proto.Config.newBuilder().setLora(lora)
                        },
                    )
                Proto.AdminMessage.PayloadVariantCase.GET_CHANNEL_REQUEST -> {
                    val index = request.getChannelRequest - 1
                    response.setGetChannelResponse(controlChannels?.get(index) ?:
                        Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else if (index == 1) 2 else 0)
                            .setSettings(
                                Proto.ChannelSettings.newBuilder()
                                    .setName(if (index == 0) "" else "EHN")
                                    .setPsk(if (index == 0) ByteString.copyFrom(byteArrayOf(1)) else groupKey),
                            ).build(),
                    )
                }
                else -> return
            }
            val reply = Proto.FromRadio.newBuilder().setPacket(
                Proto.MeshPacket.newBuilder().setFrom(0xa1b2c3d4.toInt()).setDecoded(
                    Proto.Data.newBuilder().setPortnum(6).setRequestId(packet.id)
                        .setPayload(response.build().toByteString()),
                ),
            ).build()
            listener?.onBytesReceived(MeshtasticSerialFraming.encode(reply.toByteArray()))
        }

        fun change(phase: ByteStreamConnectionPhase) {
            listener?.onConnectionStateChanged(ByteStreamConnectionState(phase = phase))
        }

        override fun close() {
            closed = true
        }
    }
}
