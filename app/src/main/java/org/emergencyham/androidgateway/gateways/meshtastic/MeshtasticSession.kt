package org.emergencyham.androidgateway.gateways.meshtastic

import com.google.protobuf.InvalidProtocolBufferException
import com.google.protobuf.ByteString
import org.emergencyham.androidgateway.data.normalizeMeshtasticNodeId
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import kotlin.random.Random
import kotlin.math.roundToInt

data class MeshNode(
    val number: Int,
    val longName: String = "",
    val shortName: String = "",
    val hardwareModel: Int = 0,
    val lastHeardSeconds: Long = 0,
) {
    val id: String get() = meshNodeId(number)
}

data class MeshChannel(
    val index: Int,
    val name: String,
    val role: String,
    val encryption: String,
    val uplinkEnabled: Boolean,
    val downlinkEnabled: Boolean,
)

data class MeshPositionConfiguration(
    val broadcastSeconds: Long,
    val smartBroadcastEnabled: Boolean,
    val fixedPosition: Boolean,
    val smartMinimumSeconds: Long = 0,
)

data class MeshtasticState(
    val phase: String = "DISCONNECTED",
    val detail: String = "Meshtastic is not connected",
    val localNodeNumber: Int? = null,
    val firmware: String = "",
    val hardwareModel: Int = 0,
    val nodes: List<MeshNode> = emptyList(),
    val channels: List<MeshChannel> = emptyList(),
    val receivedPackets: Long = 0,
    val lastActivityMillis: Long? = null,
    val logError: String? = null,
    val participantPositionError: String? = null,
    val transmitStatus: String? = null,
    val observedProfile: IntendedMeshtasticConfiguration? = null,
    val observedProfileIssue: String? = null,
    val positionConfiguration: MeshPositionConfiguration? = null,
    val positionBroadcastEnabled: Boolean? = null,
    val phonePositionStatus: String? = null,
    val positionControlStatus: String? = null,
    val positionBackupConflict: Boolean = false,
    val positionIntervalAcceptance: Long? = null,
    val intendedPositionSettings: MeshPositionSettings? = null,
    val positionChannel: Int? = null,
    val positionPrecisions: Map<Int, Int> = emptyMap(),
    val positionPublicMinimum: Int = 3600,
)

data class MeshLogEvent(
    val kind: String,
    val detail: String,
    val source: String? = null,
    val destination: String? = null,
    val packetId: String? = null,
    val text: String? = null,
    val isDirectToLocalNode: Boolean = false,
    val direction: String = "INBOUND",
    val channelIndex: Int? = null,
    val isFromRemoteNode: Boolean = false,
)

fun meshNodeId(number: Int): String = "!${number.toUInt().toString(16).padStart(8, '0')}"

class MeshtasticSession internal constructor(
    private val transport: ByteStreamTransport,
    private val onState: (MeshtasticState) -> Unit,
    private val onEvent: (MeshLogEvent) -> Unit,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private var profile: IntendedMeshtasticConfiguration? = null,
    private var groupChannelIndex: Int = 1,
    private val repairJournal: MeshtasticRepairJournal = UnavailableMeshtasticRepairJournal,
    private val positionJournal: MeshtasticPositionJournal = UnavailableMeshtasticPositionJournal,
    private val onParticipantPosition: (MeshtasticParticipantPosition, IntendedMeshtasticConfiguration) -> Unit = { _, _ -> },
) : ByteStreamListener, AutoCloseable {
    private var state = MeshtasticState()
    private var connected = false
    private var closed = false
    private var protocolVerified = false
    private var nonce = 0
    private var generation = 0
    private var syncDeadline = 0L
    private var lastHeartbeat = 0L
    private var configRequestDue: Long? = null
    private var textWriteInFlight = false
    private var settingsChangePaused = false
    private enum class AdminRead { OWNER, LORA, PRIMARY, GROUP, POSITION, POSITION_DEVICE, POSITION_LORA, POSITION_CHANNEL }
    private enum class PositionReadMode { APPLY, RECOVER, CHECK }
    private var positionReadMode: PositionReadMode? = null
    private var positionRequest: MeshPositionSettings? = null
    private var positionChecked = false
    private var positionRecord: MeshtasticReceive.StoredPositionControl? = null
    private var positionConfigSnapshot: MeshtasticReceive.Config? = null
    private var positionDeviceSnapshot: MeshtasticReceive.DeviceConfig? = null
    private var acceptedPositionInterval: Int? = null
    private val positionChannelSnapshots = mutableListOf<MeshtasticReceive.Channel>()
    private val observedPositionChannels = mutableMapOf<Int, MeshtasticReceive.Channel>()
    private var adminRead: AdminRead? = null
    private var adminRequestId = 0
    private var adminDeadline = 0L
    private var verifiedOwner: MeshtasticReceive.User? = null
    private var verifiedLoRa: MeshtasticReceive.LoRaConfig? = null
    private var verifiedConfig: MeshtasticReceive.Config? = null
    private var verifiedPrimary: MeshtasticReceive.Channel? = null
    private var verifiedGroup: MeshtasticReceive.Channel? = null
    private var localRebootCount = 0
    private var adminPasskey = ByteString.EMPTY
    private val repairCommands = ArrayDeque<MeshtasticReceive.AdminMessage>()
    private var repairRequestId = 0
    private var repairReconnectDeadline = 0L
    private var repairReconnectDue: Long? = null
    private var repairVerifyDue: Long? = null
    private val nodes = linkedMapOf<Int, MeshNode>()
    private val channels = sortedMapOf<Int, MeshChannel>()
    private val decoder = MeshtasticSerialFraming(
        onFrame = ::receiveFrame,
        onInvalidLength = { log("FRAME_ERROR", "Rejected API frame length $it") },
    )

    @Synchronized
    fun connect() {
        if (closed) return
        if (connected) {
            beginSync()
        } else {
            transport.connect(this)
        }
    }

    @Synchronized
    fun setIntendedConfiguration(next: IntendedMeshtasticConfiguration?, groupIndex: Int) {
        if (profile?.encode() == next?.encode() && groupChannelIndex == groupIndex) return
        profile = next
        groupChannelIndex = groupIndex
        if (connected && !closed) {
            settingsChangePaused = false
            beginSync()
        }
    }

    @Synchronized
    fun resumeAfterSettingsChange(next: IntendedMeshtasticConfiguration?, groupIndex: Int) {
        val changed = profile?.encode() != next?.encode() || groupChannelIndex != groupIndex
        profile = next
        groupChannelIndex = groupIndex
        val needsSync = changed || settingsChangePaused
        settingsChangePaused = false
        if (needsSync && !closed) {
            if (connected) beginSync() else transport.connect(this)
        }
    }

    @Synchronized
    fun hasIntendedConfiguration(expected: IntendedMeshtasticConfiguration?, groupIndex: Int): Boolean =
        profile?.encode() == expected?.encode() && groupChannelIndex == groupIndex

    @Synchronized
    fun pauseForSettingsChange() {
        if (closed) return
        settingsChangePaused = true
        if (!connected) return
        generation++
        nonce = 0
        configRequestDue = null
        adminRead = null
        acceptedPositionInterval = null
        repairCommands.clear()
        publish(state.copy(
            phase = "CONFIG_BLOCKED", detail = "Settings changed; node verification is required.",
            observedProfile = null, observedProfileIssue = null,
        ))
    }

    @Synchronized
    override fun onConnectionStateChanged(state: ByteStreamConnectionState) {
        if (closed) return
        connected = state.phase == ByteStreamConnectionPhase.CONNECTED
        protocolVerified = false
        generation++
        decoder.reset()
        if (connected) {
            repairReconnectDue = null
            beginSync()
        } else {
            nonce = 0
            configRequestDue = null
            adminRead = null
            repairCommands.clear()
            val retrying = state.phase in setOf(ByteStreamConnectionPhase.DISCONNECTED, ByteStreamConnectionPhase.ERROR) &&
                clock() < repairReconnectDeadline
            if (retrying) {
                repairReconnectDue = clock() + 3_000L
            } else if (state.phase == ByteStreamConnectionPhase.PERMISSION_REQUIRED) {
                repairReconnectDue = null
            }
            publish(this.state.copy(
                phase = state.phase.name,
                detail = if (retrying) "${state.detail}; reconnecting to verify configuration repair." else state.detail,
                observedProfile = null, observedProfileIssue = null,
                positionConfiguration = null,
                positionBroadcastEnabled = null,
                positionIntervalAcceptance = null,
            ))
            log(state.phase.name, state.detail)
        }
    }

    @Synchronized
    override fun onBytesReceived(bytes: ByteArray) {
        if (!closed && connected) decoder.accept(bytes)
    }

    @Synchronized
    fun tick() {
        if (closed) return
        val now = clock()
        if (!connected) {
            if (repairReconnectDue?.let { now >= it } == true) {
                if (now >= repairReconnectDeadline) {
                    repairReconnectDue = null
                    publish(state.copy(phase = "ERROR", detail = "Automatic reconnect timed out. Reconnect to verify the node."))
                    log("ERROR", state.detail)
                } else {
                    repairReconnectDue = now + 3_000L
                    transport.connect(this)
                }
            }
            return
        }
        if (state.phase == "SYNCING" && configRequestDue?.let { now >= it } == true) {
            configRequestDue = null
            sendControl(MeshtasticReceive.ToRadio.newBuilder().setWantConfigId(nonce).build())
        }
        if (state.phase == "SYNCING" && now >= syncDeadline) {
            fail("Node configuration download timed out. Tap Reconnect to retry.")
        }
        if (state.phase == "VERIFYING" && now >= adminDeadline) {
            fail("Meshtastic configuration readback timed out. Check local administration and reconnect.")
        }
        if (state.phase == "APPLYING" && now >= adminDeadline) {
            fail("Configuration repair timed out. Reconnect to verify the node.")
        }
        if (state.phase == "RESTARTING" && repairVerifyDue?.let { now >= it } == true) {
            beginSync()
        }
        if (state.phase in setOf("SYNCING", "VERIFYING", "APPLYING", "RESTARTING", "READY", "CONFIG_BLOCKED") && now - lastHeartbeat >= 30_000L) {
            lastHeartbeat = now
            sendControl(
                MeshtasticReceive.ToRadio.newBuilder()
                    .setHeartbeat(MeshtasticReceive.Heartbeat.newBuilder().setNonce(nonce))
                    .build(),
            )
        }
    }

    @Synchronized
    fun validateDirectText(destination: String, channel: Int, text: String): Result<Unit> = runCatching {
        validateText(channel, text)
        val nodeId = normalizeMeshtasticNodeId(destination)
        check(nodeId != state.localNodeNumber?.let(::meshNodeId)) { "Choose another node, not this gateway." }
    }

    @Synchronized
    fun validateChannelText(channel: Int, text: String): Result<Unit> = runCatching {
        validateText(channel, text)
    }

    private fun validateText(channel: Int, text: String) {
        check(!closed && connected && state.phase == "READY") { "Meshtastic must be READY before sending." }
        check(channels.containsKey(channel)) { "Select a currently enabled channel." }
        require(text.isNotBlank()) { "Enter a message." }
        require(text.toByteArray(Charsets.UTF_8).size <= 233) { "Meshtastic text is limited to 233 UTF-8 bytes." }
        check(!textWriteInFlight) { "A Meshtastic USB write is already in progress." }
    }

    @Synchronized
    fun sendDirectText(
        destination: String,
        channel: Int,
        text: String,
        packetId: Int,
        onComplete: (Result<Unit>) -> Unit,
    ): Result<Unit> {
        validateDirectText(destination, channel, text).getOrElse { return Result.failure(it) }
        return sendText(normalizeMeshtasticNodeId(destination).drop(1).toUInt(16).toInt(), channel, text, packetId, onComplete)
    }

    @Synchronized
    fun sendChannelText(
        channel: Int,
        text: String,
        packetId: Int,
        onComplete: (Result<Unit>) -> Unit,
    ): Result<Unit> {
        validateChannelText(channel, text).getOrElse { return Result.failure(it) }
        return sendText(-1, channel, text, packetId, onComplete)
    }

    @Synchronized
    fun sendPhonePosition(
        position: PhonePosition,
        nowMillis: Long,
        onComplete: (Result<Unit>) -> Unit,
    ): Result<Unit> {
        val packet = try {
            check(!closed && connected && state.phase == "READY") { "Meshtastic must be READY before syncing phone GPS." }
            check(state.firmware == "2.7.26.54e0d8d") { "Phone GPS sync is not supported on this node firmware." }
            val config = checkNotNull(state.positionConfiguration) { "Node position settings are unavailable." }
            check(!config.fixedPosition) { "Disable fixed position in the Meshtastic app to use phone GPS." }
            require(position.latitude.isFinite() && position.latitude in -90.0..90.0 &&
                position.longitude.isFinite() && position.longitude in -180.0..180.0
            ) { "Phone GPS coordinates are invalid." }
            require(position.latitude != 0.0 || position.longitude != 0.0) {
                "The node cannot broadcast a position with both coordinates zero."
            }
            require(position.timestamp > 0 && position.timestamp <= nowMillis &&
                nowMillis - position.timestamp <= 120_000L
            ) { "Phone GPS fix is stale or has an invalid timestamp." }
            val latitude = (position.latitude * 10_000_000).roundToInt()
            val longitude = (position.longitude * 10_000_000).roundToInt()
            require(latitude != 0 || longitude != 0) { "Phone GPS coordinates round to zero on the node." }
            val seconds = position.timestamp / 1_000L
            require(seconds in 1..0xffffffffL) { "Phone GPS fix timestamp is outside the node's supported range." }
            val payload = MeshtasticReceive.Position.newBuilder()
                .setLatitudeI(latitude)
                .setLongitudeI(longitude)
                .setTime(seconds.toInt())
                .setTimestamp(seconds.toInt())
                .setLocationSource(3)
                .build()
            MeshtasticReceive.MeshPacket.newBuilder()
                .setTo(requireNotNull(state.localNodeNumber))
                .setId(Random.nextInt(1, Int.MAX_VALUE))
                .setDecoded(MeshtasticReceive.Data.newBuilder().setPortnum(3).setPayload(payload.toByteString()))
                .build()
        } catch (error: IllegalArgumentException) {
            return Result.failure(error)
        } catch (error: IllegalStateException) {
            return Result.failure(error)
        }
        val currentGeneration = generation
        val message = MeshtasticReceive.ToRadio.newBuilder().setPacket(packet).build()
        return transport.write(MeshtasticSerialFraming.encode(message.toByteArray())) { result ->
            synchronized(this) {
                if (closed || currentGeneration != generation) {
                    onComplete(Result.failure(IllegalStateException("USB connection changed; position submission is unknown.")))
                } else {
                    onComplete(result)
                }
            }
        }
    }

    @Synchronized
    fun applyPositionSettings(
        enabled: Boolean, interval: Int, smart: Boolean,
        channel: Int = 0, precision: Int = 13, smartInterval: Int = 300,
    ): Result<Unit> {
        if (closed || !connected || state.phase != "READY") {
            return Result.failure(IllegalStateException("Meshtastic must be READY before changing position settings."))
        }
        if (state.firmware != "2.7.26.54e0d8d") {
            return Result.failure(IllegalStateException("Position control is not supported on this node firmware."))
        }
        if (textWriteInFlight) return Result.failure(IllegalStateException("Wait for the current text write to finish."))
        val settings = MeshPositionSettings(enabled, channel, precision, interval, smart, smartInterval)
        try {
            validatePositionSettings(settings, groupChannelIndex, positionDeviceSnapshot)
        } catch (error: IllegalArgumentException) {
            publish(state.copy(positionControlStatus = error.message))
            return Result.failure(error)
        }
        positionRequest = settings
        positionReadMode = PositionReadMode.APPLY
        positionChannelSnapshots.clear()
        positionConfigSnapshot = null
        publish(state.copy(
            phase = "VERIFYING", detail = "Reading node position settings and all channels.",
            positionControlStatus = null,
        ))
        requestAdminRead(AdminRead.POSITION)
        return Result.success(Unit)
    }

    @Synchronized
    fun discardPositionBackup(): Result<Unit> {
        if (!connected || state.phase != "READY" || !state.positionBackupConflict) {
            return Result.failure(IllegalStateException("No position backup conflict is available to resolve."))
        }
        val saved = positionJournal.load().getOrElse { return Result.failure(it) }
            ?: return Result.failure(IllegalStateException("No saved position backup exists."))
        if (saved.pending || saved.nodeNumber != state.localNodeNumber) {
            return Result.failure(IllegalStateException("The saved position change is pending or belongs to another node."))
        }
        val result = positionJournal.clear()
        if (result.isSuccess) {
            publish(state.copy(
                positionBackupConflict = false,
                positionControlStatus = "Saved channel positions discarded. Node settings were not changed.",
            ))
        }
        return result
    }

    @Synchronized
    fun acceptPositionInterval(): Result<Unit> {
        val interval = state.positionIntervalAcceptance
        if (closed || !connected || state.phase != "CONFIG_BLOCKED" || interval == null) {
            return Result.failure(IllegalStateException("No position interval mismatch is available to accept."))
        }
        beginSync(interval.toInt())
        return Result.success(Unit)
    }

    private fun sendText(
        destination: Int,
        channel: Int,
        text: String,
        packetId: Int,
        onComplete: (Result<Unit>) -> Unit,
    ): Result<Unit> {
        if (packetId == 0) return Result.failure(IllegalArgumentException("Packet ID must be nonzero."))
        val packet = MeshtasticReceive.MeshPacket.newBuilder()
            .setFrom(requireNotNull(state.localNodeNumber))
            .setTo(destination)
            .setChannel(channel)
            .setId(packetId)
            .setDecoded(
                MeshtasticReceive.Data.newBuilder().setPortnum(1)
                    .setPayload(ByteString.copyFromUtf8(text)),
            )
        val bytes = MeshtasticReceive.ToRadio.newBuilder().setPacket(packet).build().toByteArray()
        val currentGeneration = generation
        textWriteInFlight = true
        val queued = transport.write(MeshtasticSerialFraming.encode(bytes)) { result ->
            synchronized(this) {
                if (closed || currentGeneration != generation) {
                    onComplete(Result.failure(IllegalStateException("USB connection changed; delivery is unknown.")))
                } else {
                    textWriteInFlight = false
                    onComplete(result)
                }
            }
        }
        if (queued.isFailure) textWriteInFlight = false
        return queued
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        connected = false
        repairReconnectDue = null
        generation++
        nonce = 0
        configRequestDue = null
        decoder.reset()
        textWriteInFlight = false
        transport.close()
        publish(state.copy(phase = "DISCONNECTED", detail = "Meshtastic service stopped"))
    }

    private fun beginSync(acceptedInterval: Int? = null) {
        generation++
        protocolVerified = false
        repairVerifyDue = null
        textWriteInFlight = false
        decoder.reset()
        nonce = Random.nextInt(1, Int.MAX_VALUE)
        nodes.clear()
        channels.clear()
        observedPositionChannels.clear()
        positionReadMode = null
        positionChecked = false
        positionRequest = null
        positionRecord = null
        positionConfigSnapshot = null
        positionDeviceSnapshot = null
        acceptedPositionInterval = acceptedInterval
        positionChannelSnapshots.clear()
        syncDeadline = clock() + 60_000L
        lastHeartbeat = clock()
        configRequestDue = null
        adminRead = null
        verifiedOwner = null
        verifiedLoRa = null
        verifiedConfig = null
        verifiedPrimary = null
        verifiedGroup = null
        localRebootCount = 0
        adminPasskey = ByteString.EMPTY
        repairCommands.clear()
        publish(MeshtasticState(phase = "SYNCING", detail = "Reading node identity and channels"))
        log("SYNCING", state.detail)
        // Match the stream API wake/resynchronization preamble before requesting config.
        val currentGeneration = generation
        val result = transport.write(ByteArray(32) { 0xc3.toByte() }) { result ->
            synchronized(this) {
                if (!closed && currentGeneration == generation) {
                    result.fold(
                        onSuccess = { configRequestDue = clock() + 100L },
                        onFailure = { fail("Meshtastic wake write failed: ${it.message}") },
                    )
                }
            }
        }
        result.exceptionOrNull()?.let { fail("Meshtastic wake request rejected: ${it.message}") }
    }

    private fun sendControl(message: MeshtasticReceive.ToRadio) {
        val currentGeneration = generation
        val result = transport.write(MeshtasticSerialFraming.encode(message.toByteArray())) {
            synchronized(this) {
                if (!closed && currentGeneration == generation) {
                    it.exceptionOrNull()?.let { error ->
                        fail("Meshtastic API write failed: ${error.message}")
                    }
                }
            }
        }
        result.exceptionOrNull()?.let { fail("Meshtastic API request rejected: ${it.message}") }
    }

    private fun receiveFrame(bytes: ByteArray) {
        val message = try {
            MeshtasticReceive.FromRadio.parseFrom(bytes)
        } catch (_: InvalidProtocolBufferException) {
            log("FRAME_ERROR", "Malformed Meshtastic protobuf (${bytes.size} bytes)")
            return
        }
        publish(state.copy(lastActivityMillis = System.currentTimeMillis()))
        when (message.payloadVariantCase) {
            MeshtasticReceive.FromRadio.PayloadVariantCase.MY_INFO -> {
                localRebootCount = message.myInfo.rebootCount
                publish(state.copy(localNodeNumber = message.myInfo.myNodeNum))
                log("MY_INFO", "Local node ${meshNodeId(message.myInfo.myNodeNum)}")
            }
            MeshtasticReceive.FromRadio.PayloadVariantCase.METADATA -> {
                publish(
                    state.copy(
                        firmware = message.metadata.firmwareVersion,
                        hardwareModel = message.metadata.hwModel,
                    ),
                )
                log("METADATA", "Firmware ${state.firmware}; hardware model ${state.hardwareModel}")
            }
            MeshtasticReceive.FromRadio.PayloadVariantCase.NODE_INFO -> rememberNode(message.nodeInfo)
            MeshtasticReceive.FromRadio.PayloadVariantCase.CHANNEL -> rememberChannel(message.channel)
            MeshtasticReceive.FromRadio.PayloadVariantCase.CONFIG -> {
                if (state.phase in setOf("SYNCING", "READY", "VERIFYING")) {
                    val config = try {
                        MeshtasticReceive.Config.parseFrom(message.config)
                    } catch (_: InvalidProtocolBufferException) {
                        fail("Malformed Meshtastic configuration update.")
                        return
                    }
                    if (config.hasPosition()) {
                        if (state.phase == "VERIFYING" && positionReadMode != null &&
                            positionConfigSnapshot != null && config.position != positionConfigSnapshot?.position
                        ) {
                            fail("Node position settings changed during verification. Reconnect to retry.")
                            return
                        }
                        val position = config.position
                        publish(state.copy(positionConfiguration = MeshPositionConfiguration(
                            broadcastSeconds = position.positionBroadcastSecs.toUInt().toLong(),
                            smartBroadcastEnabled = position.positionBroadcastSmartEnabled,
                            fixedPosition = position.fixedPosition,
                            smartMinimumSeconds = position.broadcastSmartMinimumIntervalSecs.toUInt().toLong(),
                        )))
                        if (state.phase == "READY" && state.intendedPositionSettings?.let {
                                !intendedPositionMatches(it, position, observedPositionChannels.values.sortedBy { channel -> channel.index })
                            } == true
                        ) blockForObservedChange()
                    }
                    if (state.phase == "VERIFYING" && positionReadMode != null && config.hasDevice() &&
                        positionDeviceSnapshot != null && config.device != positionDeviceSnapshot
                    ) {
                        fail("Node role changed during verification. Reconnect to retry.")
                        return
                    }
                    if (state.phase == "READY" && config.hasDevice() &&
                        positionDeviceSnapshot != null && config.device.role != positionDeviceSnapshot?.role
                    ) {
                        blockForObservedChange()
                    }
                    if (state.phase == "VERIFYING" && config.hasLora() && verifiedLoRa != null &&
                        config.lora != verifiedLoRa
                    ) {
                        fail("Node configuration changed during verification. Reconnect to retry.")
                    } else if (state.phase == "READY" && config.hasLora() &&
                        profile?.lora?.matches(config.lora) == false
                    ) {
                        blockForObservedChange()
                    }
                }
            }
            MeshtasticReceive.FromRadio.PayloadVariantCase.CONFIG_COMPLETE_ID -> {
                if (state.phase == "SYNCING" && nonce != 0 && message.configCompleteId == nonce) {
                    if (state.localNodeNumber == null || state.localNodeNumber == 0 ||
                        state.firmware.isBlank() || state.channels.isEmpty()
                    ) {
                        fail("Node configuration is incomplete. Tap Reconnect to retry.")
                    } else {
                        protocolVerified = true
                        beginProfileVerification()
                    }
                } else {
                    log("STALE_CONFIG", "Ignored unmatched configuration completion")
                }
            }
            MeshtasticReceive.FromRadio.PayloadVariantCase.REBOOTED -> {
                if (message.rebooted) {
                    log("REBOOTED", "Node rebooted; reading fresh configuration")
                    beginSync()
                }
            }
            MeshtasticReceive.FromRadio.PayloadVariantCase.PACKET -> {
                if (!protocolVerified) {
                    log("UNVERIFIED_PACKET", "Incoming packet ignored before Meshtastic protocol verification.")
                } else if (!receiveAdminResponse(message.packet)) {
                    receivePacket(message.packet)
                }
            }
            else -> log(message.payloadVariantCase.name, "API event received; payload not retained")
        }
    }

    private fun beginProfileVerification() {
        val intended = profile
        if (groupChannelIndex !in 0..7) {
            publish(state.copy(phase = "CONFIG_BLOCKED", detail = "The group channel index is invalid."))
            log("CONFIG_BLOCKED", state.detail)
            return
        }
        if (intended != null && intended.groupChannelIndex != groupChannelIndex) {
            publish(state.copy(phase = "CONFIG_BLOCKED", detail = "The saved profile and group channel index differ."))
            log("CONFIG_BLOCKED", state.detail)
            return
        }
        verifiedOwner = null
        verifiedLoRa = null
        verifiedConfig = null
        verifiedPrimary = null
        verifiedGroup = null
        publish(state.copy(
            phase = "VERIFYING", detail = "Reading node configuration for verification",
            observedProfile = null, observedProfileIssue = null,
        ))
        requestAdminRead(AdminRead.OWNER)
    }

    private fun requestAdminRead(read: AdminRead) {
        val request = MeshtasticReceive.AdminMessage.newBuilder()
        when (read) {
            AdminRead.OWNER -> request.setGetOwnerRequest(true)
            AdminRead.LORA -> request.setGetConfigRequest(5)
            AdminRead.PRIMARY -> request.setGetChannelRequest(1)
            AdminRead.GROUP -> request.setGetChannelRequest(groupChannelIndex + 1)
            AdminRead.POSITION -> request.setGetConfigRequest(1)
            AdminRead.POSITION_DEVICE -> request.setGetConfigRequest(0)
            AdminRead.POSITION_LORA -> request.setGetConfigRequest(5)
            AdminRead.POSITION_CHANNEL -> request.setGetChannelRequest(positionChannelSnapshots.size + 1)
        }
        val id = Random.nextInt(1, Int.MAX_VALUE)
        val data = MeshtasticReceive.Data.newBuilder()
            .setPortnum(6).setPayload(request.build().toByteString()).setWantResponse(true)
        val packet = MeshtasticReceive.MeshPacket.newBuilder()
            .setTo(requireNotNull(state.localNodeNumber)).setId(id)
            .setWantAck(true).setPkiEncrypted(true).setDecoded(data)
        adminRead = read
        adminRequestId = id
        adminDeadline = clock() + 10_000L
        sendControl(MeshtasticReceive.ToRadio.newBuilder().setPacket(packet).build())
    }

    private fun receiveAdminResponse(packet: MeshtasticReceive.MeshPacket): Boolean {
        if (state.phase == "APPLYING") return receiveRepairResponse(packet)
        val read = adminRead ?: return false
        if (state.phase != "VERIFYING" || !packet.hasDecoded() ||
            packet.decoded.requestId != adminRequestId
        ) return false
        val local = state.localNodeNumber
        if (packet.from != 0 && packet.from != local) return false
        val data = packet.decoded
        if (data.portnum == 5) {
            val routing = try {
                MeshtasticReceive.Routing.parseFrom(data.payload)
            } catch (_: InvalidProtocolBufferException) {
                fail("Malformed Meshtastic administration response.")
                return true
            }
            if (routing.errorReason != 0) fail("Node rejected configuration readback (error ${routing.errorReason}).")
            return true
        }
        if (data.portnum != 6) return false
        val response = try {
            MeshtasticReceive.AdminMessage.parseFrom(data.payload)
        } catch (_: InvalidProtocolBufferException) {
            fail("Malformed Meshtastic administration response.")
            return true
        }
        adminPasskey = response.sessionPasskey
        when (read) {
            AdminRead.OWNER -> {
                if (!response.hasGetOwnerResponse()) return invalidAdminResponse()
                verifiedOwner = response.getOwnerResponse
                requestAdminRead(AdminRead.LORA)
            }
            AdminRead.LORA -> {
                if (!response.hasGetConfigResponse() || !response.getConfigResponse.hasLora()) return invalidAdminResponse()
                verifiedConfig = response.getConfigResponse
                verifiedLoRa = response.getConfigResponse.lora
                requestAdminRead(AdminRead.PRIMARY)
            }
            AdminRead.PRIMARY -> {
                if (!response.hasGetChannelResponse() || response.getChannelResponse.index != 0) return invalidAdminResponse()
                verifiedPrimary = response.getChannelResponse
                rememberChannel(response.getChannelResponse)
                if (groupChannelIndex == 0) {
                    verifiedGroup = verifiedPrimary
                    finishProfileVerification()
                } else {
                    requestAdminRead(AdminRead.GROUP)
                }
            }
            AdminRead.GROUP -> {
                if (!response.hasGetChannelResponse() ||
                    response.getChannelResponse.index != groupChannelIndex
                ) return invalidAdminResponse()
                verifiedGroup = response.getChannelResponse
                rememberChannel(response.getChannelResponse)
                finishProfileVerification()
            }
            AdminRead.POSITION -> {
                if (!response.hasGetConfigResponse() || !response.getConfigResponse.hasPosition()) return invalidAdminResponse()
                positionConfigSnapshot = response.getConfigResponse
                positionChannelSnapshots.clear()
                requestAdminRead(AdminRead.POSITION_DEVICE)
            }
            AdminRead.POSITION_DEVICE -> {
                if (!response.hasGetConfigResponse() || !response.getConfigResponse.hasDevice()) return invalidAdminResponse()
                positionDeviceSnapshot = response.getConfigResponse.device
                requestAdminRead(AdminRead.POSITION_LORA)
            }
            AdminRead.POSITION_LORA -> {
                if (!response.hasGetConfigResponse() || !response.getConfigResponse.hasLora()) return invalidAdminResponse()
                if (response.getConfigResponse.lora != verifiedLoRa) {
                    fail("Node LoRa settings changed during verification. Reconnect to retry.")
                    return true
                }
                requestAdminRead(AdminRead.POSITION_CHANNEL)
            }
            AdminRead.POSITION_CHANNEL -> {
                if (!response.hasGetChannelResponse() ||
                    response.getChannelResponse.index != positionChannelSnapshots.size
                ) return invalidAdminResponse()
                rememberChannel(response.getChannelResponse)
                if (state.phase != "VERIFYING") return true
                positionChannelSnapshots.add(response.getChannelResponse)
                if (positionChannelSnapshots.size < 8) requestAdminRead(AdminRead.POSITION_CHANNEL)
                else finishPositionRead()
            }
        }
        return true
    }

    private fun invalidAdminResponse(): Boolean {
        fail("Node returned an unexpected Meshtastic configuration response.")
        return true
    }

    private fun finishPositionRead() {
        adminRead = null
        val config = requireNotNull(positionConfigSnapshot)
        val device = requireNotNull(positionDeviceSnapshot)
        val current = positionChannelSnapshots.toList()
        val mode = requireNotNull(positionReadMode)
        if (mode == PositionReadMode.RECOVER) {
            val record = requireNotNull(positionRecord)
            publishPositionSnapshot(config.position, current)
            if (record.hasIntended()) {
                try {
                    validatePositionSettings(MeshPositionSettings.fromProto(record.intended), groupChannelIndex, device)
                } catch (error: IllegalArgumentException) {
                    publish(state.copy(phase = "CONFIG_BLOCKED", detail = "Saved position settings are invalid: ${error.message}"))
                    log("CONFIG_BLOCKED", state.detail)
                    return
                }
            }
            val matches = positionControlMatches(record, config.position, current)
            val profileMatches = profile?.mismatches(
                requireNotNull(verifiedOwner), requireNotNull(verifiedLoRa),
                requireNotNull(verifiedPrimary), requireNotNull(verifiedGroup),
            )?.isEmpty() == true
            val intervalOnly = !record.hasIntended() && record.targetInterval != config.position.positionBroadcastSecs &&
                profileMatches && positionControlMatchesExceptInterval(record, config.position, current)
            val accepted = intervalOnly && acceptedPositionInterval == config.position.positionBroadcastSecs
            acceptedPositionInterval = null
            if (!matches && !accepted) {
                val expected = record.expectedChannelsList.joinToString { "${it.index}:${it.precision}" }
                publish(state.copy(
                    phase = "CONFIG_BLOCKED",
                    detail = "Position verification failed. Expected interval ${record.targetInterval.toUInt()} seconds, " +
                        "observed ${config.position.positionBroadcastSecs.toUInt()} seconds, " +
                        "smart ${if (record.targetSmart) "on" else "off"}, channel precisions $expected. " +
                        (if (record.hasIntended()) "Smart minimum expected ${record.intended.smartInterval} seconds, " +
                            "observed ${config.position.broadcastSmartMinimumIntervalSecs.toUInt()} seconds. " else "") +
                        if (intervalOnly) "Review the node interval below." else "Check channel settings in Meshtastic and reconnect.",
                    positionIntervalAcceptance = if (intervalOnly) config.position.positionBroadcastSecs.toUInt().toLong() else null,
                ))
                log("CONFIG_BLOCKED", state.detail)
                return
            }
            val saved = if (record.hasIntended() || (!record.targetEnabled && record.savedChannelsCount != 0)) {
                positionJournal.save(record.toBuilder().setPending(false).build())
            } else {
                positionJournal.clear()
            }
            saved.getOrElse {
                fail("Could not finalize position control record: ${it.message}")
                return
            }
            repairReconnectDue = null
            positionReadMode = null
            positionRecord = null
            positionChecked = true
            publishPositionSnapshot(config.position, current)
            publish(state.copy(
                positionControlStatus = if (accepted) {
                    "Accepted node interval ${config.position.positionBroadcastSecs.toUInt()} seconds; " +
                        "requested ${record.targetInterval.toUInt()} seconds was not applied."
                } else "Position settings verified.",
                positionIntervalAcceptance = null,
                intendedPositionSettings = if (record.hasIntended()) MeshPositionSettings.fromProto(record.intended) else null,
            ))
            if (accepted) log("POSITION_INTERVAL", requireNotNull(state.positionControlStatus))
            finishProfileVerification()
            return
        }

        if (mode == PositionReadMode.CHECK && positionRequest == null) {
            positionReadMode = null
            positionChecked = true
            publishPositionSnapshot(config.position, current)
            finishProfileVerification()
            return
        }
        val request = requireNotNull(positionRequest)
        val saved = positionJournal.load().getOrElse {
            fail("Could not read position control record: ${it.message}")
            return
        }
        val plan = try {
            if (saved != null) {
                require(!saved.pending) { "A position change is unfinished." }
                if (!saved.hasIntended() && saved.savedChannelsCount != 0) {
                    require(saved.nodeNumber == state.localNodeNumber) {
                        "A legacy position backup belongs to another node."
                    }
                    planPositionControl(
                        requireNotNull(state.localNodeNumber), localRebootCount, current, saved,
                        request.enabled, request.interval, request.smart,
                    )
                }
            }
            planSelectedPositionControl(
                requireNotNull(state.localNodeNumber), localRebootCount, current, request,
                groupChannelIndex, device,
            )
        } catch (error: IllegalArgumentException) {
            positionReadMode = null
            positionRequest = null
            publishPositionSnapshot(config.position, current)
            publish(state.copy(
                phase = if (mode == PositionReadMode.CHECK) "CONFIG_BLOCKED" else "READY",
                detail = if (mode == PositionReadMode.CHECK) "Saved position settings cannot be restored: ${error.message}"
                    else "Position settings were not applied; node remains ready.",
                positionControlStatus = error.message,
                positionBackupConflict = error is PositionRestoreConflict,
            ))
            log("POSITION_REJECTED", requireNotNull(state.positionControlStatus))
            return
        }
        val changedChannels = current.zip(plan.channels).filter { (before, after) -> before != after }.map { it.second }
        val changedConfig = config.position.positionBroadcastSecs != request.interval ||
            config.position.positionBroadcastSmartEnabled != request.smart ||
            config.position.broadcastSmartMinimumIntervalSecs != request.smartInterval
        if (changedChannels.isEmpty() && !changedConfig) {
            positionJournal.save(plan.record.toBuilder().setPending(false).build()).getOrElse {
                fail("Could not save intended position settings: ${it.message}")
                return
            }
            positionReadMode = null
            positionRequest = null
            positionChecked = true
            publishPositionSnapshot(config.position, current)
            publish(state.copy(
                positionControlStatus = "Position settings are already current.",
                positionBackupConflict = false,
                intendedPositionSettings = request,
            ))
            finishProfileVerification()
            return
        }
        if (state.firmware != "2.7.26.54e0d8d") {
            positionReadMode = null
            positionRequest = null
            publish(state.copy(
                phase = "CONFIG_BLOCKED",
                detail = "Automatic position restoration is not supported for firmware ${state.firmware}. Correct the node in the Meshtastic app.",
            ))
            log("CONFIG_BLOCKED", state.detail)
            return
        }
        positionJournal.save(plan.record).getOrElse {
            fail("Could not record pending position change: ${it.message}")
            return
        }
        repairReconnectDeadline = clock() + 120_000L
        repairCommands.clear()
        fun command(builder: MeshtasticReceive.AdminMessage.Builder) {
            repairCommands.addLast(builder.setSessionPasskey(adminPasskey).build())
        }
        command(MeshtasticReceive.AdminMessage.newBuilder().setBeginEditSettings(true))
        changedChannels.forEach { command(MeshtasticReceive.AdminMessage.newBuilder().setSetChannel(it)) }
        if (changedConfig) {
            val position = config.position.toBuilder()
                .setPositionBroadcastSecs(request.interval)
                .setPositionBroadcastSmartEnabled(request.smart)
                .setBroadcastSmartMinimumIntervalSecs(request.smartInterval)
            command(MeshtasticReceive.AdminMessage.newBuilder().setSetConfig(config.toBuilder().setPosition(position)))
        }
        command(MeshtasticReceive.AdminMessage.newBuilder().setCommitEditSettings(true))
        positionReadMode = null
        positionRequest = null
        publish(state.copy(
            phase = "APPLYING", detail = "Updating node position settings; messaging is blocked.",
            positionControlStatus = "Applying position settings.",
            positionBackupConflict = false,
            intendedPositionSettings = request,
        ))
        log("APPLYING", "Updating node position settings")
        sendNextRepairCommand()
    }

    private fun publishPositionSnapshot(
        position: MeshtasticReceive.PositionConfig,
        channels: List<MeshtasticReceive.Channel>,
    ) {
        publish(state.copy(
            positionConfiguration = MeshPositionConfiguration(
                position.positionBroadcastSecs.toUInt().toLong(),
                position.positionBroadcastSmartEnabled,
                position.fixedPosition,
                position.broadcastSmartMinimumIntervalSecs.toUInt().toLong(),
            ),
            positionBroadcastEnabled = channels.any { it.settings.moduleSettings.positionPrecision != 0 },
            positionChannel = channels.firstOrNull { it.settings.moduleSettings.positionPrecision != 0 }?.index,
            positionPrecisions = channels.associate { it.index to it.settings.moduleSettings.positionPrecision },
            positionPublicMinimum = if (positionDeviceSnapshot?.role == 2 || positionDeviceSnapshot?.role == 11) 43200 else 3600,
        ))
    }

    private fun finishProfileVerification() {
        adminRead = null
        val owner = requireNotNull(verifiedOwner)
        val lora = requireNotNull(verifiedLoRa)
        val primary = requireNotNull(verifiedPrimary)
        val group = requireNotNull(verifiedGroup)
        val observed = try {
            require(primary.role == 1 && primary.hasSettings() && group.hasSettings() &&
                group.role == if (groupChannelIndex == 0) 1 else 2)
            IntendedMeshtasticConfiguration(
                owner.longName, owner.shortName,
                IntendedLoRa(
                    lora.usePreset, lora.modemPreset, lora.bandwidth, lora.spreadFactor,
                    lora.codingRate, lora.frequencyOffset, lora.region, lora.channelNum,
                    lora.overrideFrequency,
                ),
                primary.settings.name, groupChannelIndex, group.settings.name, group.settings.psk,
            )
        } catch (_: IllegalArgumentException) {
            null
        }
        publish(state.copy(
            observedProfile = observed,
            observedProfileIssue = if (observed == null) "The node has no complete private-group profile to import." else null,
        ))
        val intended = profile
        if (intended == null) {
            publish(state.copy(phase = "CONFIG_BLOCKED", detail = "Review and save an intended Meshtastic profile before sending."))
            log("CONFIG_BLOCKED", state.detail)
            return
        }
        val mismatches = intended.mismatches(owner, lora, primary, group)
        val positionPending = positionJournal.load().getOrElse {
            fail("Could not read position control record: ${it.message}")
            return
        }
        if (positionPending?.pending == true) {
            if (positionPending.hasIntended() && mismatches.isNotEmpty()) {
                publish(state.copy(
                    phase = "CONFIG_BLOCKED",
                    detail = "Node profile differs during position verification: ${mismatches.joinToString()}. " +
                        "Restore the saved profile in Meshtastic and reconnect.",
                ))
                log("CONFIG_BLOCKED", state.detail)
                return
            }
            if (positionPending.nodeNumber != state.localNodeNumber) {
                publish(state.copy(
                    phase = "CONFIG_BLOCKED",
                    detail = "A position change is pending on another node. Reconnect that node to verify it.",
                ))
                log("CONFIG_BLOCKED", state.detail)
                return
            }
            positionRecord = positionPending
            positionReadMode = PositionReadMode.RECOVER
            positionChannelSnapshots.clear()
            publish(state.copy(
                intendedPositionSettings = if (positionPending.hasIntended()) {
                    MeshPositionSettings.fromProto(positionPending.intended)
                } else null,
            ))
            requestAdminRead(AdminRead.POSITION)
            return
        }
        val pending = repairJournal.load().getOrElse {
            fail("Could not read the pending repair record: ${it.message}")
            return
        }
        if (pending != null) {
            if (pending.nodeNumber != state.localNodeNumber) {
                publish(state.copy(
                    phase = "CONFIG_BLOCKED",
                    detail = "A configuration repair is pending on another node. Reconnect that node to verify it.",
                ))
                log("CONFIG_BLOCKED", state.detail)
                return
            }
            repairJournal.clear().getOrElse {
                fail("Could not clear the pending repair record: ${it.message}")
                return
            }
            repairReconnectDue = null
            if (mismatches.isNotEmpty()) {
                publish(state.copy(
                    phase = "CONFIG_BLOCKED",
                    detail = "Configuration still differs after repair: ${mismatches.joinToString()}. Review and reconnect to retry.",
                ))
                log("CONFIG_BLOCKED", state.detail)
                return
            }
        }
        if (mismatches.isNotEmpty()) {
            beginRepair(intended, owner, lora, primary, group, mismatches)
        } else if (!positionChecked && (positionPending == null || !positionPending.pending)) {
            positionRequest = if (positionPending?.hasIntended() == true) {
                MeshPositionSettings.fromProto(positionPending.intended)
            } else null
            positionReadMode = PositionReadMode.CHECK
            positionChannelSnapshots.clear()
            publish(state.copy(
                phase = "VERIFYING", detail = "Checking position settings and broadcast channel.",
                intendedPositionSettings = positionRequest,
            ))
            requestAdminRead(AdminRead.POSITION)
        } else {
            publish(state.copy(phase = "READY", detail = "Node configuration verified; ready for messaging and SMS relay"))
            log("READY", "Node profile verified")
        }
    }

    private fun beginRepair(
        intended: IntendedMeshtasticConfiguration,
        owner: MeshtasticReceive.User,
        lora: MeshtasticReceive.LoRaConfig,
        primary: MeshtasticReceive.Channel,
        group: MeshtasticReceive.Channel,
        mismatches: List<String>,
    ) {
        val node = requireNotNull(state.localNodeNumber)
        if (state.firmware != "2.7.26.54e0d8d") {
            publish(state.copy(
                phase = "CONFIG_BLOCKED",
                detail = "Automatic repair is not supported for firmware ${state.firmware}. Correct the node in the Meshtastic app.",
            ))
            log("CONFIG_BLOCKED", state.detail)
            return
        }
        repairJournal.begin(PendingMeshtasticRepair(node, localRebootCount)).getOrElse {
            fail("Could not record pending configuration repair: ${it.message}")
            return
        }
        repairReconnectDeadline = clock() + 120_000L
        repairCommands.clear()
        fun command(builder: MeshtasticReceive.AdminMessage.Builder) {
            repairCommands.addLast(builder.setSessionPasskey(adminPasskey).build())
        }
        command(MeshtasticReceive.AdminMessage.newBuilder().setBeginEditSettings(true))
        if ("node names" in mismatches) {
            command(MeshtasticReceive.AdminMessage.newBuilder().setSetOwner(intended.updatedOwner(owner)))
        }
        if ("primary channel" in mismatches || (intended.groupChannelIndex == 0 && "group channel" in mismatches)) {
            command(MeshtasticReceive.AdminMessage.newBuilder().setSetChannel(intended.updatedPrimaryChannel(primary)))
        }
        if (intended.groupChannelIndex != 0 && "group channel" in mismatches) {
            command(MeshtasticReceive.AdminMessage.newBuilder().setSetChannel(intended.updatedGroupChannel(group)))
        }
        if ("LoRa settings" in mismatches) {
            val updated = requireNotNull(verifiedConfig).toBuilder().setLora(intended.lora.applyTo(lora))
            command(MeshtasticReceive.AdminMessage.newBuilder().setSetConfig(updated))
        }
        command(MeshtasticReceive.AdminMessage.newBuilder().setCommitEditSettings(true))
        publish(state.copy(phase = "APPLYING", detail = "Correcting node configuration; messaging is blocked."))
        log("APPLYING", "Correcting node configuration: ${mismatches.joinToString()}")
        sendNextRepairCommand()
    }

    private fun sendNextRepairCommand() {
        val command = repairCommands.removeFirstOrNull()
        if (command == null) {
            repairVerifyDue = clock() + 5_000L
            publish(state.copy(phase = "RESTARTING", detail = "Node may restart; waiting to verify its configuration."))
            log("RESTARTING", state.detail)
            return
        }
        repairRequestId = Random.nextInt(1, Int.MAX_VALUE)
        adminDeadline = clock() + 10_000L
        val packet = MeshtasticReceive.MeshPacket.newBuilder()
            .setTo(requireNotNull(state.localNodeNumber)).setId(repairRequestId)
            .setWantAck(true).setPkiEncrypted(true)
            .setDecoded(
                MeshtasticReceive.Data.newBuilder().setPortnum(6)
                    .setPayload(command.toByteString()).setWantResponse(true),
            )
        sendControl(MeshtasticReceive.ToRadio.newBuilder().setPacket(packet).build())
    }

    private fun receiveRepairResponse(packet: MeshtasticReceive.MeshPacket): Boolean {
        if (!packet.hasDecoded() || packet.decoded.requestId != repairRequestId ||
            (packet.from != 0 && packet.from != state.localNodeNumber)
        ) return false
        if (packet.decoded.portnum != 5) {
            fail("Unexpected configuration repair response. Reconnect to verify the node.")
            return true
        }
        val routing = try {
            MeshtasticReceive.Routing.parseFrom(packet.decoded.payload)
        } catch (_: InvalidProtocolBufferException) {
            fail("Malformed configuration repair response. Reconnect to verify the node.")
            return true
        }
        if (routing.errorReason != 0) {
            fail("Node rejected configuration repair (error ${routing.errorReason}). Reconnect to verify the node.")
        } else {
            sendNextRepairCommand()
        }
        return true
    }

    private fun rememberNode(node: MeshtasticReceive.NodeInfo) {
        if (!nodes.containsKey(node.num) && nodes.size >= MAX_NODES) {
            val oldest = nodes.keys.firstOrNull { it != state.localNodeNumber }
            if (oldest != null) nodes.remove(oldest)
        }
        nodes[node.num] = MeshNode(
            number = node.num,
            longName = node.user.longName,
            shortName = node.user.shortName,
            hardwareModel = node.user.hwModel,
            lastHeardSeconds = node.lastHeard.toUInt().toLong(),
        )
        publish(state.copy(nodes = nodes.values.toList()))
        log("NODE_INFO", "Node ${meshNodeId(node.num)} ${node.user.longName}", source = meshNodeId(node.num))
        val intended = profile
        val verified = verifiedOwner
        if (state.phase == "VERIFYING" && node.num == state.localNodeNumber && node.hasUser() &&
            verified != null && (node.user.longName != verified.longName || node.user.shortName != verified.shortName)
        ) {
            fail("Node names changed during verification. Reconnect to retry.")
        } else if (state.phase == "READY" && node.num == state.localNodeNumber && node.hasUser() &&
            intended != null && (node.user.longName != intended.longName || node.user.shortName != intended.shortName)
        ) blockForObservedChange()
    }

    private fun rememberChannel(channel: MeshtasticReceive.Channel) {
        if (channel.index !in 0..7) {
            log("CHANNEL_ERROR", "Invalid channel index ${channel.index}")
            return
        }
        val positionSnapshot = positionChannelSnapshots.getOrNull(channel.index)
        if (state.phase == "VERIFYING" && positionReadMode != null &&
            positionSnapshot != null && positionSnapshot != channel
        ) {
            fail("Node channels changed while reading position settings. Reconnect to retry.")
            return
        }
        observedPositionChannels[channel.index] = channel
        val intendedPosition = state.intendedPositionSettings
        if (state.phase == "READY" && intendedPosition != null &&
            channel.settings.moduleSettings.positionPrecision !=
                if (intendedPosition.enabled && channel.index == intendedPosition.channel) intendedPosition.precision else 0
        ) {
            blockForObservedChange()
        }
        if (observedPositionChannels.size == 8) {
            publish(state.copy(positionBroadcastEnabled = observedPositionChannels.values.any {
                it.settings.moduleSettings.positionPrecision != 0
            }))
        }
        if (channel.role == 0) {
            channels.remove(channel.index)
        } else {
            val key = channel.settings.psk
            channels[channel.index] = MeshChannel(
                index = channel.index,
                name = channel.settings.name.ifBlank { "(default)" },
                role = when (channel.role) {
                    1 -> "PRIMARY"
                    2 -> "SECONDARY"
                    else -> "UNKNOWN (${channel.role})"
                },
                encryption = when {
                    key.isEmpty -> "Unencrypted"
                    key.size() == 1 -> "Preset key (not private)"
                    key.size() in setOf(16, 32) -> "Custom key (${key.size() * 8}-bit); membership not verified"
                    else -> "Unrecognized key format"
                },
                uplinkEnabled = channel.settings.uplinkEnabled,
                downlinkEnabled = channel.settings.downlinkEnabled,
            )
        }
        publish(state.copy(channels = channels.values.toList()))
        log("CHANNEL", "Channel ${channel.index}: ${channels[channel.index]?.name ?: "disabled"}")
        if (state.phase in setOf("READY", "VERIFYING")) {
            val previous = when (channel.index) {
                0 -> verifiedPrimary
                groupChannelIndex -> verifiedGroup
                else -> null
            }
            if (previous != null && (previous.role != channel.role ||
                    previous.settings.name != channel.settings.name || previous.settings.psk != channel.settings.psk)
            ) {
                if (state.phase == "VERIFYING") {
                    fail("Node channels changed during verification. Reconnect to retry.")
                } else {
                    blockForObservedChange()
                }
            }
        }
    }

    private fun receivePacket(packet: MeshtasticReceive.MeshPacket) {
        publish(state.copy(receivedPackets = state.receivedPackets + 1))
        val port = if (packet.hasDecoded()) packet.decoded.portnum else null
        val kind = when (port) {
            1 -> "TEXT_RX"
            3 -> "POSITION_RX"
            4 -> "NODEINFO_RX"
            5 -> "ROUTING_RX"
            67 -> "TELEMETRY_RX"
            null -> "ENCRYPTED_RX"
            else -> "PORT_${port}_RX"
        }
        val payload = packet.decoded.payload
        val text = if (port == 1 && payload.isValidUtf8) {
            payload.toStringUtf8()
        } else {
            null
        }
        val content = text ?:
            "${if (packet.hasDecoded()) payload.size() else packet.encrypted.size()} payload bytes (not retained)"
        val localNode = state.localNodeNumber
        val fromRemote = localNode != null && localNode != 0 && localNode != -1 &&
            packet.from != localNode && packet.from != 0 && packet.from != -1
        val verifiedProfile = profile
        if (state.phase == "READY" && verifiedProfile != null && localNode != null) {
            parseParticipantPosition(packet, localNode, groupChannelIndex, System.currentTimeMillis())
                ?.let { onParticipantPosition(it, verifiedProfile) }
        }
        onEvent(
            MeshLogEvent(
                kind = kind,
                detail = "ch=${packet.channel} RSSI=${packet.rxRssi} SNR=${packet.rxSnr} " +
                    "hopLimit=${packet.hopLimit} viaMQTT=${packet.viaMqtt} | $content",
                source = meshNodeId(packet.from),
                destination = if (packet.to == -1) "broadcast" else meshNodeId(packet.to),
                packetId = packet.id.toUInt().toString(),
                text = text,
                isDirectToLocalNode = fromRemote && packet.to == localNode,
                channelIndex = packet.channel,
                isFromRemoteNode = fromRemote,
            ),
        )
    }

    private fun fail(detail: String) {
        nonce = 0
        configRequestDue = null
        repairVerifyDue = null
        adminRead = null
        repairCommands.clear()
        generation++
        publish(state.copy(
            phase = "ERROR", detail = detail,
            observedProfile = null, observedProfileIssue = null,
            positionConfiguration = null,
        ))
        log("ERROR", detail)
    }

    private fun blockForObservedChange() {
        publish(state.copy(
            phase = "CONFIG_BLOCKED",
            detail = "Node configuration changed. Reconnect to verify before sending.",
            observedProfile = null,
            observedProfileIssue = null,
        ))
        log("CONFIG_BLOCKED", state.detail)
    }

    private fun publish(next: MeshtasticState) {
        state = next
        onState(next)
    }

    private fun log(kind: String, detail: String, source: String? = null) {
        onEvent(MeshLogEvent(kind, detail, source = source))
    }

    companion object {
        private const val MAX_NODES = 512
    }
}
