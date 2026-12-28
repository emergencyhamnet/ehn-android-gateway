package org.emergencyham.androidgateway.gateways.meshcore

import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport

data class MeshCoreContact(val publicKey: String, val name: String)
data class MeshCoreChannel(val index: Int, val name: String, val groupEligible: Boolean = false)

enum class MeshCoreGroupKeyStatus { NO_GROUP, CHECKING, MISSING, INVALID, MISMATCH, MATCH }

internal sealed interface MeshCorePositionRequestEvent {
    data object Submitted : MeshCorePositionRequestEvent
    data class Response(val data: ByteArray, val receivedAt: Long) : MeshCorePositionRequestEvent
    data class Failed(val state: String, val detail: String) : MeshCorePositionRequestEvent
}

internal fun meshCoreGroupChannelEligible(name: String, secret: ByteArray): Boolean {
    val publicSecret = byteArrayOf(
        0x8b.toByte(), 0x33, 0x87.toByte(), 0xe9.toByte(), 0xc5.toByte(), 0xcd.toByte(),
        0xea.toByte(), 0x6a, 0xc9.toByte(), 0xe5.toByte(), 0xed.toByte(), 0xba.toByte(),
        0xa1.toByte(), 0x15, 0xcd.toByte(), 0x72,
    )
    return name.matches(Regex("^[A-Za-z0-9_.-]+$")) &&
        !name.equals("Public", ignoreCase = true) &&
        secret.size == 16 && secret.any { it != 0.toByte() } && !secret.contentEquals(publicSecret)
}

data class MeshCoreState(
    val phase: String = "DISCONNECTED",
    val detail: String = "MeshCore is not connected",
    val nodeName: String = "",
    val nodePublicKey: String = "",
    val firmware: String = "",
    val firmwareStatus: String? = null,
    val protocolVersion: Int? = null,
    val advertLocationPolicy: Int? = null,
    val channelCapacity: Int? = null,
    val contacts: List<MeshCoreContact> = emptyList(),
    val contactsStatus: String = "Contacts not loaded.",
    val contactsComplete: Boolean = false,
    val channels: List<MeshCoreChannel> = emptyList(),
    val channelsStatus: String = "Channels not loaded.",
    val channelsComplete: Boolean = false,
    val groupKeyChannelIndex: Int? = null,
    val groupKeyName: String = "",
    val groupKeyStatus: MeshCoreGroupKeyStatus = MeshCoreGroupKeyStatus.NO_GROUP,
    val groupKeyImportError: String? = null,
    val transmitStatus: String = "",
    val verificationId: String = "",
    val registrationError: String? = null,
    val participantPositionError: String? = null,
    val phonePositionStatus: String? = null,
    val scheduledAdvertStatus: String? = null,
    val radioSnapshot: MeshCoreRadioSnapshot? = null,
    val repairReviewRequired: Boolean = false,
)

internal fun MeshCoreState.availableGroupChannel(index: Int?, group: String): MeshCoreChannel? =
    if (phase != "VERIFIED" || !channelsComplete || index == null || group.isBlank()) null
    else channels.singleOrNull { it.index == index && it.groupEligible && it.name.equals(group, ignoreCase = true) }

internal fun MeshCoreState.groupChannel(index: Int?, group: String): MeshCoreChannel? =
    if (groupKeyStatus != MeshCoreGroupKeyStatus.MATCH || groupKeyChannelIndex != index ||
        !groupKeyName.equals(group, ignoreCase = true)
    ) null else availableGroupChannel(index, group)

internal fun MeshCoreState.groupChannelMatchesSession(index: Int?, group: String, verificationId: String): Boolean =
    verificationId.isNotBlank() && this.verificationId == verificationId && groupChannel(index, group) != null

internal class MeshCoreSession(
    private val transport: ByteStreamTransport,
    private val onState: (MeshCoreState) -> Unit,
    private val saveMessage: (ByteArray, (Result<Unit>) -> Unit) -> Unit,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onRawReceived: (ByteArray, Long, String) -> Unit = { _, _, _ -> },
    private val repairJournal: MeshCoreRepairJournal? = null,
    initialProfile: MeshCoreConfiguration? = null,
    initialProfileError: String? = null,
    initialGroupIndex: Int? = null,
    initialGroupName: String = "",
    initialGroupKey: MeshCoreExpectedGroupKey? = null,
    initialGroupKeyError: String? = null,
) : ByteStreamListener, AutoCloseable {
    private var state = MeshCoreState()
    private var connected = false
    private var closed = false
    private var generation = 0
    private var deadline = 0L
    private var awaiting = 0
    private var commandSerial = 0L
    private var profile = initialProfile
    private var profileError = initialProfileError
    private var profileRecheck = false
    private var groupIndex = initialGroupIndex
    private var groupName = initialGroupName
    private var groupKey = initialGroupKey
    private var groupKeyError = initialGroupKeyError
    private var observedGroupKey: MeshCoreExpectedGroupKey? = null
    private val repairCommands = ArrayDeque<ByteArray>()
    private var messagePending = false
    private var savingMessage = false
    private var contactsPending = false
    private var nextChannel: Int? = null
    private val pendingChannels = mutableListOf<MeshCoreChannel>()
    private val channelFingerprints = mutableMapOf<Int, ByteArray>()
    private var transmit: MeshCoreTransmit? = null
    private var transmitCompletion: ((Result<String>) -> Unit)? = null
    private var transmitWritten = false
    private var phonePositionCompletion: ((Result<Unit>) -> Unit)? = null
    private data class PendingPosition(
        val publicKey: String,
        val onEvent: (MeshCorePositionRequestEvent) -> Unit,
        var accepted: Boolean = false,
        var responseDeadline: Long = 0,
    )
    private var pendingPosition: PendingPosition? = null
    private var localKey = ""
    private var expectedContacts: Int? = null
    private val pendingContacts = linkedMapOf<String, MeshCoreContact>()
    private val receivedFrames = mutableListOf<ByteArray>()
    private val decoder = MeshCoreSerialFraming({ receivedFrames.add(it) }) {
        fail("Invalid MeshCore frame length $it.")
    }

    @Synchronized
    fun connect() {
        if (closed) return
        finishUncertainTransmit()
        finishUncertainPhonePosition()
        finishInterruptedPosition()
        if (connected) beginVerification() else transport.connect(this)
    }

    @Synchronized
    override fun onConnectionStateChanged(state: ByteStreamConnectionState) {
        if (closed) return
        finishUncertainTransmit()
        finishUncertainPhonePosition()
        finishInterruptedPosition()
        connected = state.phase == ByteStreamConnectionPhase.CONNECTED
        generation++
        decoder.reset()
        awaiting = 0
        messagePending = false
        contactsPending = false
        nextChannel = null
        pendingChannels.clear()
        channelFingerprints.clear()
        observedGroupKey = null
        localKey = ""
        expectedContacts = null
        pendingContacts.clear()
        if (connected) {
            beginVerification()
        } else {
            publish(MeshCoreState(phase = state.phase.name, detail = state.detail))
        }
    }

    @Synchronized
    override fun onBytesReceived(bytes: ByteArray) {
        if (!connected || closed) return
        receivedFrames.clear()
        decoder.accept(bytes)
        val expected = awaiting
        val expectedCommand = commandSerial
        for (frame in receivedFrames) {
            if ((frame[0].toInt() and 0xff) == 0x83) {
                if (state.phase == "VERIFIED") messagePending = true
            } else if ((frame[0].toInt() and 0xff) == 0x88) {
                if (state.phase == "VERIFIED" && frame.size >= 5 &&
                    (frame[3].toInt() and 0x3c) == 0x10
                ) {
                    onRawReceived(frame.copyOf(), System.currentTimeMillis(), state.verificationId)
                }
            } else if ((frame[0].toInt() and 0xff) == 0x8b) {
                receivePositionResponse(frame)
            } else if ((frame[0].toInt() and 0xff) in setOf(0x80, 0x8a, 0x8f)) {
                if (state.phase == "VERIFIED") {
                    contactsPending = true
                    if (state.contactsComplete) {
                        publish(state.copy(contactsComplete = false, contactsStatus = "Contact inventory refresh pending."))
                    }
                }
            } else if (awaiting == expected && commandSerial == expectedCommand && awaiting != 0) {
                receiveFrame(frame)
            }
        }
        receivedFrames.clear()
        requestMessageIfNeeded()
    }

    @Synchronized
    fun tick() {
        val position = pendingPosition
        if (!closed && position != null && position.accepted && clock() >= position.responseDeadline) {
            finishPosition(MeshCorePositionRequestEvent.Failed("TIMEOUT", "No position response received."))
        }
        if (!closed && connected && awaiting != 0 && clock() >= deadline) {
            val detail = if (awaiting == -1) {
                "MeshCore transmit outcome is uncertain; no automatic retry. Reconnect before another command."
            } else if (awaiting == -2 || awaiting == 18) {
                "MeshCore channel query timed out. Reconnect to retry."
            } else if (awaiting == 10) {
                "MeshCore message retrieval timed out; a message may have been lost. Reconnect to retry."
            } else if (awaiting == 2) {
                "MeshCore contact retrieval timed out. Reconnect to retry."
            } else if (awaiting == -3) {
                "Position request submission is uncertain. Reconnect before another command."
            } else if (awaiting == -4) {
                "Phone GPS update outcome is uncertain. Reconnect before another command."
            } else if (awaiting == -5) {
                "MeshCore configuration update outcome is uncertain. Review the node before retrying."
            } else {
                "MeshCore verification timed out. Check the selected gateway and reconnect."
            }
            fail(detail)
        }
    }

    private fun beginVerification() {
        generation++
        finishUncertainTransmit()
        finishUncertainPhonePosition()
        finishInterruptedPosition()
        repairCommands.clear()
        decoder.reset()
        messagePending = false
        contactsPending = false
        nextChannel = null
        pendingChannels.clear()
        channelFingerprints.clear()
        observedGroupKey = null
        expectedContacts = null
        pendingContacts.clear()
        publish(MeshCoreState(phase = "VERIFYING", detail = "Checking MeshCore companion protocol"))
        send(byteArrayOf(1, 3, 0, 0, 0, 0, 0, 0) + "EHN Gateway".toByteArray(), 5)
    }

    private fun send(payload: ByteArray, response: Int) {
        awaiting = response
        deadline = clock() + 10_000L
        val current = generation
        val command = ++commandSerial
        val result = transport.write(MeshCoreSerialFraming.encode(payload)) { completion ->
            synchronized(this) {
                if (!closed && current == generation && command == commandSerial && awaiting != 0) {
                    completion.exceptionOrNull()?.let { fail("MeshCore USB write failed: ${it.message}") }
                }
            }
        }
        if (current == generation && command == commandSerial && awaiting != 0) {
            result.exceptionOrNull()?.let { fail("MeshCore USB request rejected: ${it.message}") }
        }
    }

    private fun receiveFrame(frame: ByteArray) {
        if (awaiting == 0) return
        val type = frame[0].toInt() and 0xff
        if (type == 1) {
            if (awaiting == -5) {
                fail("MeshCore rejected a configuration update; review the node before retrying.")
                return
            }
            if (awaiting == -4) {
                finishPhonePosition(Result.failure(IllegalStateException("MeshCore rejected the phone GPS update.")))
                return
            }
            if (awaiting == -3) {
                awaiting = 0
                finishPosition(MeshCorePositionRequestEvent.Failed("REJECTED", "MeshCore rejected the position request."))
                return
            }
            if (awaiting == -1 || awaiting == -2) {
                finishTransmit(Result.failure(IllegalStateException("MeshCore node rejected the request.")))
                return
            }
            val request = when (awaiting) { 10 -> "message"; 2 -> "contact"; else -> "verification" }
            fail("MeshCore device rejected the $request request.")
            return
        }
        if (awaiting == -5) {
            if (type == 0) {
                awaiting = 0
                if (repairCommands.isEmpty()) beginVerification()
                else send(repairCommands.removeFirst(), -5)
            }
            return
        }
        if (awaiting == -4) {
            if (type == 0) finishPhonePosition(Result.success(Unit))
            return
        }
        if (awaiting == -3) {
            if (type != 6) return
            if (frame.size < 10) {
                fail("Incomplete position request response; submission is uncertain.")
                return
            }
            val position = pendingPosition ?: return
            var estimatedMillis = 0L
            for (i in 0..3) estimatedMillis = estimatedMillis or ((frame[6 + i].toLong() and 0xff) shl (8 * i))
            position.accepted = true
            position.responseDeadline = clock() + (estimatedMillis + 5_000).coerceIn(15_000, 120_000)
            awaiting = 0
            position.onEvent(MeshCorePositionRequestEvent.Submitted)
            return
        }
        if (awaiting == -2) {
            verifyTransmitChannel(frame, type)
            return
        }
        if (awaiting == -1) {
            val request = transmit ?: return
            val expected = if (request is MeshCoreTransmit.Direct) 6 else 0
            if (type != expected) return
            if (type == 6 && frame.size < 10) {
                fail("Incomplete MeshCore send response; outcome is uncertain. Reconnect before retrying.")
                return
            }
            finishTransmit(Result.success("Accepted by the local node; RF reception is not confirmed."))
            return
        }
        if (awaiting == 18) {
            receiveChannelFrame(frame, type)
            return
        }
        if (awaiting == 2) {
            receiveContactFrame(frame, type)
            return
        }
        if (awaiting == 10) {
            when (type) {
                10 -> awaiting = 0
                7, 8, 16, 17, 27 -> {
                    awaiting = 0
                    savingMessage = true
                    val message = frame.copyOf()
                    saveMessage(message) { result ->
                        synchronized(this) {
                            savingMessage = false
                            result.fold(
                                onSuccess = {
                                    messagePending = true
                                    if (!closed) requestMessageIfNeeded()
                                },
                                onFailure = {
                                    if (!closed) fail("MeshCore message could not be saved; receiving stopped: ${it.message}")
                                },
                            )
                        }
                    }
                }
            }
            return
        }
        if (type != awaiting) return
        if (type == 5) {
            if (frame.size < 58 || frame.copyOfRange(4, 36).all { it == 0.toByte() }) {
                fail("Incomplete MeshCore node identity.")
                return
            }
            val name = frame.copyOfRange(58, frame.size).toString(Charsets.UTF_8).trimEnd('\u0000')
            localKey = frame.copyOfRange(4, 36).joinToString("") { "%02x".format(it.toInt() and 0xff) }
            publish(state.copy(
                nodeName = name, nodePublicKey = localKey,
                advertLocationPolicy = frame[45].toInt() and 0xff,
                radioSnapshot = meshCoreRadioSnapshot(frame),
            ))
            decoder.reset()
            send(byteArrayOf(0x16, 3), 13)
        } else {
            if (frame.size < 2) {
                fail("Incomplete MeshCore device information.")
                return
            }
            val version = frame[1].toInt() and 0xff
            if (version == 0) {
                fail("Invalid MeshCore companion protocol version.")
                return
            }
            if (version >= 3 && frame.size < 76) {
                fail("Incomplete MeshCore device information.")
                return
            }
            val firmware = if (version >= 3) {
                frame.copyOfRange(56, 76).toString(Charsets.UTF_8).trimEnd('\u0000')
            } else ""
            val repeat = if (version >= 9 && frame.size > 76 && frame[76].toInt() in 0..1) {
                frame[76].toInt() == 1
            } else null
            awaiting = 0
            publish(state.copy(
                firmware = firmware, protocolVersion = version,
                channelCapacity = if (version >= 3) frame[3].toInt() and 0xff else null,
                verificationId = UUID.randomUUID().toString(),
                radioSnapshot = state.radioSnapshot?.copy(clientRepeat = repeat),
            ))
            if (!checkProfile()) return
            profileRecheck = false
            publish(state.copy(
                phase = "VERIFIED", detail = "MeshCore companion verified; receiving into the MeshCore log.",
            ))
            messagePending = true
            contactsPending = true
            if (version >= 3 && (frame[3].toInt() and 0xff) > 0) {
                nextChannel = 0
            } else {
                publish(state.copy(channelsStatus = "Channel inventory unavailable."))
            }
        }
    }

    @Synchronized
    fun updateProfile(next: MeshCoreConfiguration?, error: String?) {
        if (profile == next && profileError == error) return
        profile = next
        profileError = error
        profileRecheck = true
        if (!connected || closed) return
        publish(state.copy(phase = "VERIFYING", detail = "Checking the saved MeshCore profile."))
        requestMessageIfNeeded()
    }

    @Synchronized
    fun updateGroupSettings(index: Int?, name: String, expected: MeshCoreExpectedGroupKey?, error: String?) {
        val selectionChanged = groupIndex != index || !groupName.equals(name, ignoreCase = true)
        if (!selectionChanged && groupKey?.encode() == expected?.encode() && groupKeyError == error) return
        groupIndex = index
        groupName = name
        groupKey = expected
        groupKeyError = error
        if (selectionChanged) {
            observedGroupKey = null
            if (connected && !closed && state.phase == "VERIFIED") {
                profileRecheck = true
                publish(state.copy(phase = "VERIFYING", detail = "Checking the selected MeshCore channel."))
                requestMessageIfNeeded()
                return
            }
        }
        publish(state)
    }

    @Synchronized
    fun currentGroupKey(verificationId: String): MeshCoreExpectedGroupKey {
        require(state.phase == "VERIFIED" && state.channelsComplete && state.verificationId == verificationId) {
            "Connect MeshCore and wait for the channel inventory."
        }
        val observed = requireNotNull(observedGroupKey) { "Reconnect to read the selected private channel key." }
        require(observed.nodePublicKey == state.nodePublicKey && observed.channelIndex == groupIndex &&
            observed.channelName.equals(groupName, ignoreCase = true)
        ) { "MeshCore group selection changed; reconnect and review it again." }
        return observed
    }

    @Synchronized
    fun acknowledgeRepair(): Result<Unit> {
        if (closed || !connected || state.phase != "ERROR" || awaiting != 0) {
            return Result.failure(IllegalStateException("MeshCore is not awaiting repair review."))
        }
        val journal = repairJournal
            ?: return Result.failure(IllegalStateException("MeshCore repair tracking is unavailable."))
        val pending = journal.load().getOrElse { return Result.failure(it) }
        if (pending == null || pending != localKey) {
            return Result.failure(IllegalStateException("Reconnect the node with the pending update."))
        }
        journal.clear().getOrElse { return Result.failure(it) }
        profileRecheck = false
        beginVerification()
        return Result.success(Unit)
    }

    private fun checkProfile(): Boolean {
        profileError?.let {
            fail(it)
            return false
        }
        val journal = repairJournal
        val pending = if (journal == null) null else journal.load().getOrElse {
            fail("Could not read the MeshCore repair record: ${it.message}")
            return false
        }
        val intended = profile
        if (pending != null) {
            if (intended != null && pending == localKey && intended.matches(state)) {
                journal!!.clear().getOrElse {
                    fail("Could not clear the MeshCore repair record: ${it.message}")
                    return false
                }
            } else {
                state = state.copy(repairReviewRequired = pending == localKey)
                fail("An earlier MeshCore configuration update is uncertain. Review the node before retrying.")
                return false
            }
        }
        if (intended == null) return true
        if (intended.nodePublicKey != localKey) {
            fail("Saved MeshCore profile belongs to a different node.")
            return false
        }
        if (intended.matches(state)) return true
        if (journal == null) {
            fail("Persistent MeshCore repair tracking is unavailable.")
            return false
        }
        val commands = try {
            intended.repairCommands(state)
        } catch (error: IllegalArgumentException) {
            fail(error.message ?: "MeshCore configuration cannot be repaired.")
            return false
        }
        if (commands.isEmpty()) {
            fail("MeshCore configuration could not be verified.")
            return false
        }
        journal.begin(localKey).getOrElse {
            fail("Could not record the MeshCore configuration update: ${it.message}")
            return false
        }
        repairCommands.addAll(commands)
        publish(state.copy(phase = "VERIFYING", detail = "Restoring the saved MeshCore profile."))
        send(repairCommands.removeFirst(), -5)
        return false
    }

    private fun receiveContactFrame(frame: ByteArray, type: Int) {
        when (type) {
            2 -> {
                if (expectedContacts != null || frame.size < 5) {
                    fail("Invalid MeshCore contact-list header.")
                    return
                }
                var count = 0L
                for (i in 0..3) count = count or ((frame[i + 1].toLong() and 0xff) shl (8 * i))
                if (count > 2000) {
                    fail("MeshCore contact list exceeds the supported limit.")
                    return
                }
                expectedContacts = count.toInt()
                deadline = clock() + 10_000L
            }
            3 -> {
                val count = expectedContacts
                if (count == null || frame.size < 148 || pendingContacts.size >= 2000) {
                    fail("Invalid MeshCore contact record.")
                    return
                }
                val key = frame.copyOfRange(1, 33).joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (key.all { it == '0' } || pendingContacts.containsKey(key)) {
                    fail("Invalid or duplicate MeshCore contact key.")
                    return
                }
                val name = frame.copyOfRange(100, 132).toString(Charsets.UTF_8).trimEnd('\u0000')
                pendingContacts[key] = MeshCoreContact(key, name)
                deadline = clock() + 10_000L
            }
            4 -> {
                val count = expectedContacts
                if (frame.size < 5 || count == null) {
                    fail("Incomplete MeshCore contact list.")
                    return
                }
                awaiting = 0
                val status = if (pendingContacts.size == count) {
                    "Contact inventory loaded."
                } else {
                    "Partial contact inventory: received ${pendingContacts.size}, device reported $count."
                }
                publish(state.copy(
                    contacts = pendingContacts.values.toList(), contactsStatus = status,
                    contactsComplete = pendingContacts.size == count && !contactsPending,
                ))
                expectedContacts = null
                pendingContacts.clear()
            }
        }
    }

    private fun receiveChannelFrame(frame: ByteArray, type: Int) {
        if (type != 18) return
        val index = nextChannel
        if (index == null || frame.size < 50 || (frame[1].toInt() and 0xff) != index) {
            fail("Invalid MeshCore channel response.")
            return
        }
        val name = frame.copyOfRange(2, 34).toString(Charsets.UTF_8).substringBefore('\u0000')
        val configured = name.isNotEmpty() || (34 until 50).any { frame[it] != 0.toByte() }
        if (configured) channelFingerprints[index] = channelFingerprint(frame)
        val secret = frame.copyOfRange(34, 50)
        val groupEligible = configured && meshCoreGroupChannelEligible(name, secret)
        if (groupEligible && index == groupIndex && name.equals(groupName, ignoreCase = true)) {
            observedGroupKey = MeshCoreExpectedGroupKey(
                localKey, index, name, Base64.getEncoder().encodeToString(secret),
            )
        }
        secret.fill(0)
        frame.fill(0, 34, 50)
        if (configured) pendingChannels.add(MeshCoreChannel(index, name, groupEligible))
        awaiting = 0
        if (index + 1 >= requireNotNull(state.channelCapacity)) {
            nextChannel = null
            publish(state.copy(
                channels = pendingChannels.toList(), channelsComplete = true,
                channelsStatus = "Channel inventory loaded.",
            ))
            pendingChannels.clear()
        } else {
            nextChannel = index + 1
        }
    }

    @Synchronized
    fun readyForTransmit(verificationId: String): Boolean =
        !closed && connected && state.phase == "VERIFIED" && awaiting == 0 && !savingMessage &&
            !messagePending && !contactsPending && nextChannel == null && verificationId == state.verificationId

    @Synchronized
    fun transmit(request: MeshCoreTransmit, verificationId: String, complete: (Result<String>) -> Unit): Result<Unit> {
        if (!readyForTransmit(verificationId)) {
            return Result.failure(IllegalStateException("MeshCore is busy or not verified; try again when ready."))
        }
        when (request) {
            is MeshCoreTransmit.Direct -> {
                val prefix = request.publicKey.take(12)
                if (!state.contactsComplete || request.publicKey == localKey ||
                    state.contacts.none { it.publicKey == request.publicKey } ||
                    state.contacts.count { it.publicKey.startsWith(prefix) } != 1
                ) return Result.failure(IllegalStateException("Select a unique contact from a complete node inventory."))
            }

            is MeshCoreTransmit.Channel -> {
                if (!state.channelsComplete || state.channels.none { it.index == request.index && it.name == request.name }) {
                    return Result.failure(IllegalStateException("Select a configured MeshCore channel."))
                }
                if (request.index == groupIndex && state.groupChannel(groupIndex, groupName) == null) {
                    return Result.failure(IllegalStateException("MeshCore group channel key is not verified."))
                }
            }
            MeshCoreTransmit.ZeroHopAdvert -> Unit
        }
        val payload = try {
            meshCoreTransmitPayload(request, System.currentTimeMillis() / 1000)
        } catch (error: IllegalArgumentException) {
            return Result.failure(error)
        }
        transmit = request
        transmitCompletion = complete
        transmitWritten = request !is MeshCoreTransmit.Channel
        if (request is MeshCoreTransmit.Channel) {
            send(byteArrayOf(0x1f, request.index.toByte()), -2)
        } else {
            send(payload, -1)
        }
        return Result.success(Unit)
    }

    @Synchronized
    fun sendPhonePosition(
        position: PhonePosition, verificationId: String, complete: (Result<Unit>) -> Unit,
    ): Result<Unit> {
        if (closed || !connected || state.phase != "VERIFIED" || awaiting != 0 || savingMessage ||
            messagePending || contactsPending || nextChannel != null || verificationId != state.verificationId
        ) return Result.failure(IllegalStateException("MeshCore is busy or not verified."))
        val payload = try {
            meshCorePhonePositionPayload(position)
        } catch (error: IllegalArgumentException) {
            return Result.failure(error)
        }
        phonePositionCompletion = complete
        send(payload, -4)
        return Result.success(Unit)
    }

    private fun finishPhonePosition(result: Result<Unit>) {
        awaiting = 0
        val complete = phonePositionCompletion
        phonePositionCompletion = null
        complete?.invoke(result)
    }

    private fun finishUncertainPhonePosition() {
        if (phonePositionCompletion != null) {
            finishPhonePosition(Result.failure(IllegalStateException("Phone GPS update outcome is uncertain.")))
        }
    }

    @Synchronized
    fun requestPosition(
        publicKey: String,
        verificationId: String,
        onEvent: (MeshCorePositionRequestEvent) -> Unit,
    ): Result<Unit> {
        if (closed || !connected || state.phase != "VERIFIED" || awaiting != 0 || savingMessage ||
            messagePending || contactsPending || nextChannel != null || verificationId != state.verificationId
        ) return Result.failure(IllegalStateException("MeshCore is busy or not verified; try again when ready."))
        if (pendingPosition != null) {
            return Result.failure(IllegalStateException("A position request is already waiting for a response."))
        }
        if (!publicKey.matches(Regex("[0-9a-f]{64}")) || !state.contactsComplete || publicKey == localKey ||
            state.contacts.none { it.publicKey == publicKey } ||
            state.contacts.count { it.publicKey.startsWith(publicKey.take(12)) } != 1
        ) return Result.failure(IllegalStateException("Select a unique contact from the complete node inventory."))
        val key = ByteArray(32) { publicKey.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        pendingPosition = PendingPosition(publicKey, onEvent)
        send(byteArrayOf(39, 0, 0, 0) + key, -3)
        return if (pendingPosition != null) Result.success(Unit)
        else Result.failure(MeshCoreTransmitUncertain("Position request submission is uncertain. Check its status."))
    }

    private fun receivePositionResponse(frame: ByteArray) {
        val position = pendingPosition ?: return
        if (!position.accepted || frame.size < 8) return
        val prefix = frame.copyOfRange(2, 8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (prefix != position.publicKey.take(12)) return
        if (!state.contactsComplete || state.contacts.count { it.publicKey.startsWith(prefix) } != 1 ||
            state.contacts.none { it.publicKey == position.publicKey }
        ) {
            finishPosition(MeshCorePositionRequestEvent.Failed(
                "IDENTITY_CHANGED", "Node inventory changed; position response discarded.",
            ))
            return
        }
        finishPosition(MeshCorePositionRequestEvent.Response(frame.copyOfRange(8, frame.size), System.currentTimeMillis()))
    }

    private fun finishPosition(event: MeshCorePositionRequestEvent) {
        val position = pendingPosition ?: return
        pendingPosition = null
        position.onEvent(event)
    }

    private fun finishInterruptedPosition() {
        val position = pendingPosition ?: return
        val detail = if (position.accepted) "Connection lost before a position response."
            else "Position request submission is uncertain; do not retry automatically."
        finishPosition(MeshCorePositionRequestEvent.Failed("UNCERTAIN", detail))
    }

    private fun verifyTransmitChannel(frame: ByteArray, type: Int) {
        if (type != 18) return
        val request = transmit as? MeshCoreTransmit.Channel ?: return
        if (frame.size < 50 || (frame[1].toInt() and 0xff) != request.index) {
            fail("Invalid MeshCore channel response; request was not transmitted.")
            return
        }
        val fingerprint = channelFingerprint(frame)
        frame.fill(0, 34, 50)
        if (request.index == groupIndex && state.groupChannel(groupIndex, groupName) == null) {
            finishTransmit(Result.failure(IllegalStateException("MeshCore group channel key is not verified.")))
            return
        }
        if (!fingerprint.contentEquals(channelFingerprints[request.index])) {
            publish(state.copy(channelsComplete = false, channelsStatus = "Channel changed; reconnect to refresh."))
            finishTransmit(Result.failure(IllegalStateException("Channel changed; request was not transmitted.")))
            return
        }
        val payload = try {
            meshCoreTransmitPayload(request, System.currentTimeMillis() / 1000)
        } catch (error: IllegalArgumentException) {
            finishTransmit(Result.failure(error))
            return
        }
        transmitWritten = true
        send(payload, -1)
    }

    private fun channelFingerprint(frame: ByteArray): ByteArray {
        val nameEnd = (2 until 34).firstOrNull { frame[it] == 0.toByte() } ?: 34
        return MessageDigest.getInstance("SHA-256").apply {
            update(frame, 2, nameEnd - 2)
            update(frame, 34, 16)
        }.digest()
    }

    private fun finishTransmit(result: Result<String>) {
        awaiting = 0
        transmit = null
        transmitWritten = false
        val complete = transmitCompletion
        transmitCompletion = null
        publish(state.copy(transmitStatus = result.fold({ it }, { it.message ?: "MeshCore transmit failed." })))
        complete?.invoke(result)
    }

    private fun finishUncertainTransmit() {
        if (transmitCompletion != null) {
            val detail = if (transmitWritten) "Transmit outcome is uncertain; no automatic retry."
                else "Channel check failed; request was not transmitted."
            finishTransmit(Result.failure(if (transmitWritten) MeshCoreTransmitUncertain(detail) else IllegalStateException(detail)))
        }
    }

    private fun requestMessageIfNeeded() {
        if (profileRecheck && connected && !closed && awaiting == 0 && !savingMessage) {
            profileRecheck = false
            beginVerification()
            return
        }
        if (closed || !connected || state.phase != "VERIFIED" ||
            awaiting != 0 || savingMessage
        ) return
        if (messagePending) {
            messagePending = false
            send(byteArrayOf(10), 10)
        } else if (contactsPending) {
            contactsPending = false
            expectedContacts = null
            pendingContacts.clear()
            publish(state.copy(contactsStatus = "Loading contact inventory.", contactsComplete = false))
            send(byteArrayOf(4), 2)
        } else if (nextChannel != null) {
            publish(state.copy(channelsStatus = "Loading channel inventory."))
            send(byteArrayOf(0x1f, requireNotNull(nextChannel).toByte()), 18)
        }
    }

    private fun fail(detail: String) {
        if (awaiting == -5) state = state.copy(repairReviewRequired = true)
        generation++
        finishUncertainTransmit()
        finishUncertainPhonePosition()
        finishInterruptedPosition()
        awaiting = 0
        messagePending = false
        contactsPending = false
        nextChannel = null
        observedGroupKey = null
        publish(state.copy(phase = "ERROR", detail = detail))
    }

    private fun publish(next: MeshCoreState) {
        val expected = groupKey
        val status = when {
            groupIndex == null || groupName.isBlank() -> MeshCoreGroupKeyStatus.NO_GROUP
            groupKeyError != null -> MeshCoreGroupKeyStatus.INVALID
            expected == null -> MeshCoreGroupKeyStatus.MISSING
            next.phase != "VERIFIED" || !next.channelsComplete -> MeshCoreGroupKeyStatus.CHECKING
            expected.nodePublicKey != next.nodePublicKey || expected.channelIndex != groupIndex ||
                !expected.channelName.equals(groupName, ignoreCase = true) -> MeshCoreGroupKeyStatus.MISMATCH
            next.availableGroupChannel(groupIndex, groupName) == null ||
                !expected.fingerprint().contentEquals(channelFingerprints[groupIndex]) -> MeshCoreGroupKeyStatus.MISMATCH
            else -> MeshCoreGroupKeyStatus.MATCH
        }
        state = next.copy(groupKeyChannelIndex = groupIndex, groupKeyName = groupName, groupKeyStatus = status)
        onState(state)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        finishUncertainTransmit()
        finishUncertainPhonePosition()
        finishInterruptedPosition()
        closed = true
        connected = false
        generation++
        awaiting = 0
        observedGroupKey = null
        transport.close()
        publish(MeshCoreState())
    }
}
