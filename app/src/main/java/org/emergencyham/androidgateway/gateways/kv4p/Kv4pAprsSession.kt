package org.emergencyham.androidgateway.gateways.kv4p

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.emergencyham.androidgateway.aprs.KissStreamDecoder
import org.emergencyham.androidgateway.aprs.decodeAx25UiFrame
import org.emergencyham.androidgateway.aprs.encodeAx25UiFrame
import org.emergencyham.androidgateway.aprs.encodeKissDataFrame
import org.emergencyham.androidgateway.aprs.formatAprsMessage
import org.emergencyham.androidgateway.aprs.formatAprsPosition
import org.emergencyham.androidgateway.aprs.AprsReceivedPosition
import org.emergencyham.androidgateway.aprs.parseAprsPosition
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.data.AprsInboxRepository
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.DeliveryAttempt
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.messaging.ProximityAprsSubmission
import org.emergencyham.androidgateway.messaging.ProximitySubmission
import kotlin.coroutines.resume
import java.util.concurrent.atomic.AtomicLong
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import org.emergencyham.androidgateway.transport.ByteStreamTransportKind

private const val TAG = "EhnKv4p"

private data class ReceivedPosition(
    val endpoint: String,
    val position: AprsReceivedPosition,
    val receivedAt: Long,
)

private data class AprsTraffic(
    val direction: String,
    val source: String,
    val destination: String,
    val information: String,
    val state: String,
    val time: Long,
    val path: List<String> = emptyList(),
)

data class Kv4pState(
    val connection: String = "Disconnected",
    val detail: String = "KV4P not connected",
    val packetsReceived: Int = 0,
    val decodeErrors: Int = 0,
    val lastPacket: String = "",
    val radio: Kv4pRadioState = Kv4pRadioState(),
    val radioProfileDetected: Boolean = false,
    val radioReadiness: Kv4pRadioReadiness = Kv4pRadioReadiness.WAITING_FOR_STATE,
    val radioValidationDetail: String = "Waiting for fresh KV4P DeviceState",
    val transportKind: ByteStreamTransportKind? = null,
)

class Kv4pAprsSession(
    private val context: Context,
    private val byteTransport: ByteStreamTransport,
    private val genericKiss: Boolean = false,
    private val dao: GatewayDao = GatewayDatabase.get(context).gatewayDao(),
    private val onState: (Kv4pState) -> Unit,
) : AutoCloseable, ByteStreamListener {
    private val inbox = AprsInboxRepository(
        context,
        dao,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val positionQueue = Channel<ReceivedPosition>(capacity = 256)
    private val trafficQueue = Channel<AprsTraffic>(capacity = 1024)
    private val open = AtomicBoolean(false)
    private var radioState = Kv4pRadioStateStore.load(context)
    private var radioProfileDetected = false
    private val lastSubmitAt = AtomicLong(0)
    private var state = Kv4pState()
    private var stationAddress = ""
    private var autoAckEnabled = false
    private var operatorTransmitEnabled = false
    private var kissDecoder = KissStreamDecoder()
    @Volatile private var expectedRadioConfiguration = Kv4pRadioConfiguration()
    @Volatile private var radioReadiness = Kv4pRadioReadiness.WAITING_FOR_STATE
    private var radioValidationDetail = "Waiting for fresh KV4P DeviceState"
    @Volatile private var freshDeviceStateAt = 0L
    private var pendingSequence: Long? = null
    private var repairAttempted = false
    private val validationGeneration = AtomicLong(0)

    init {
        scope.launch {
            for (event in trafficQueue) {
                try {
                    dao.insertConversation(Conversation("log-aprs-traffic", "APRS traffic", createdAt = event.time, updatedAt = event.time))
                    dao.insertMessage(Message(
                        id = newId("aprs-traffic"), conversationId = "log-aprs-traffic",
                        direction = event.direction, sourceTransport = "APRS_FRAME", sourceAddress = event.source,
                        destinationTransport = "APRS", destinationAddress = event.destination,
                        body = "${event.source}>${event.destination}" +
                            (if (event.path.isEmpty()) "" else ",${event.path.joinToString(",")}") + ":${event.information}",
                        state = event.state, createdAt = event.time, updatedAt = event.time,
                    ))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e(TAG, "Could not store APRS traffic", error)
                    update(detail = "Could not store APRS traffic; check the app log.")
                }
            }
        }
        scope.launch {
            for (observation in positionQueue) {
                try {
                    dao.recordAprsPosition(
                        observation.endpoint,
                        observation.position,
                        observation.receivedAt,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e(TAG, "Could not store APRS participant position", error)
                    update(detail = "Could not store an APRS participant position; check the app log.")
                }
            }
        }
    }

    private fun logTraffic(event: AprsTraffic) {
        if (trafficQueue.trySend(event).isFailure) {
            Log.e(TAG, "APRS traffic queue unavailable or full")
            update(detail = "APRS traffic queue unavailable or full.")
        }
    }

    @Synchronized
    fun setAutoAckEnabled(enabled: Boolean) {
        autoAckEnabled = enabled
    }

    @Synchronized
    fun setTransmitEnabled(enabled: Boolean) {
        operatorTransmitEnabled = enabled
        if (!enabled && autoAckEnabled) {
            Log.i(TAG, "APRS transmit disabled; automatic ACK output is blocked")
        }
    }

    @Synchronized
    fun setRadioConfiguration(configuration: Kv4pRadioConfiguration) {
        if (configuration == expectedRadioConfiguration) return
        expectedRadioConfiguration = configuration
        if (open.get() && !genericKiss) {
            beginValidationCycle()
        }
    }

    @Synchronized
    private fun acknowledgeOnce(
        recipient: String,
        protocolMessageId: String,
    ): Result<Unit> {
        if (stationAddress.isBlank()) {
            return Result.failure(IllegalStateException("APRS station address is not configured."))
        }
        val transmitBlock = transmitBlockReason()
        if (transmitBlock != null) return Result.failure(IllegalStateException(transmitBlock))
        val normalizedRecipient = runCatching {
            org.emergencyham.androidgateway.aprs.normalizeAprsAddress(recipient)
        }.getOrElse { return Result.failure(it) }
        val remaining = 30_000 - (System.currentTimeMillis() - lastSubmitAt.get())
        if (remaining > 0) {
            return Result.failure(
                IllegalStateException("ACK throttled; wait ${((remaining + 999) / 1000)} seconds."),
            )
        }
        val information = runCatching { formatAprsMessage(normalizedRecipient, "ack$protocolMessageId", null) }
            .getOrElse { return Result.failure(it) }
        val source = stationAddress
        val frame = runCatching {
            encodeKissDataFrame(
                encodeAx25UiFrame(
                    source = source,
                    destination = "APZEHN",
                    path = emptyList(),
                    information = information,
                ),
            )
        }.getOrElse { return Result.failure(it) }
        val queued = byteTransport.write(frame) { result ->
            logTraffic(AprsTraffic(
                "OUTBOUND", source, "APZEHN", information,
                if (result.isSuccess) "FRAME_TX_TNC" else "FRAME_TX_UNCERTAIN", System.currentTimeMillis(),
            ))
            result.onSuccess {
                Log.i(TAG, "ACK submitted destination=$normalizedRecipient message_id=$protocolMessageId")
            }.onFailure {
                Log.e(TAG, "ACK KISS write failed", it)
            }
        }
        if (queued.isSuccess) {
            lastSubmitAt.set(System.currentTimeMillis())
        }
        return queued
    }

    @Synchronized
    fun connect() {
        byteTransport.connect(this)
    }

    @Synchronized
    fun setStationAddress(address: String) {
        stationAddress = address
    }

    @Synchronized
    fun beaconPositionOnce(position: PhonePosition): Result<Unit> {
        val transmitBlock = transmitBlockReason()
        if (transmitBlock != null) return Result.failure(IllegalStateException(transmitBlock))
        if (stationAddress.isBlank()) {
            return Result.failure(IllegalStateException("APRS station address is not configured."))
        }
        val source = stationAddress
        val information = runCatching { formatAprsPosition(position.latitude, position.longitude) }
            .getOrElse { return Result.failure(it) }
        val frame = runCatching {
            encodeKissDataFrame(
                encodeAx25UiFrame(
                    source = source,
                    destination = "APRS",
                    path = emptyList(),
                    information = information,
                ),
            )
        }.getOrElse { return Result.failure(it) }
        val queued = byteTransport.write(frame) { result ->
            logTraffic(AprsTraffic(
                "OUTBOUND", source, "APRS", information,
                if (result.isSuccess) "POSITION_TX_TNC" else "POSITION_TX_UNCERTAIN", System.currentTimeMillis(),
            ))
            result.onSuccess {
                Log.i(
                    TAG,
                    "position submitted provider=${position.provider} age_minutes=${position.ageMinutes()}",
                )
            }.onFailure {
                Log.e(TAG, "position KISS write failed", it)
            }
        }
        if (queued.isSuccess) {
            lastSubmitAt.set(System.currentTimeMillis())
        }
        return queued
    }

    @Synchronized
    fun messageTransmitBlockReason(): String? {
        transmitBlockReason()?.let { return it }
        if (stationAddress.isBlank()) return "APRS station address is not configured."
        val remaining = 30_000 - (System.currentTimeMillis() - lastSubmitAt.get())
        return if (remaining > 0) "Wait ${((remaining + 999) / 1000)} seconds before transmitting." else null
    }

    internal suspend fun transmitProximity(
        action: ProximityAction, delivery: ProximityDelivery, text: String, mayWrite: suspend () -> Boolean,
    ): ProximitySubmission {
        val prepared = prepareProximityFrame(delivery, text).getOrElse {
            return ProximitySubmission.Retryable(it.message ?: "APRS is unavailable.")
        }
        val (message, frame) = prepared
        return ProximityAprsSubmission(dao).submit(action, delivery, message, mayWrite) {
            writeProximityFrame(frame, delivery.senderHandle, action.expiresAt)
        }
    }

    @Synchronized
    private fun prepareProximityFrame(delivery: ProximityDelivery, text: String): Result<Pair<Message, ByteArray>> {
        messageTransmitBlockReason()?.let { return Result.failure(IllegalStateException(it)) }
        if (stationAddress != delivery.senderHandle) {
            return Result.failure(IllegalStateException("APRS station address changed."))
        }
        val destination = runCatching {
            org.emergencyham.androidgateway.aprs.normalizeAprsAddress(delivery.address)
        }.getOrElse { return Result.failure(it) }
        val now = System.currentTimeMillis()
        val protocolId = ((now / 1000) % 99_999 + 1).toString()
        val frame = runCatching {
            encodeKissDataFrame(
                encodeAx25UiFrame(
                    source = stationAddress, destination = "APZEHN", path = emptyList(),
                    information = formatAprsMessage(destination, text, protocolId),
                ),
            )
        }.getOrElse { return Result.failure(it) }
        val message = Message(
            id = newId("message"), conversationId = "aprs-out:$destination", direction = "OUTBOUND",
            sourceTransport = "APRS", sourceAddress = stationAddress, destinationTransport = "APRS",
            destinationAddress = destination, body = text, protocolMessageId = protocolId, state = "QUEUED",
            createdAt = now, updatedAt = now, conversationScope = if (delivery.groupKey == null) "DIRECT" else "GROUP",
            groupKey = delivery.groupKey, isEhnTraffic = true,
        )
        lastSubmitAt.set(now)
        return Result.success(message to frame)
    }

    private suspend fun writeProximityFrame(frame: ByteArray, sender: String, expiresAt: Long): ProximitySubmission {
        return withTimeoutOrNull(30_000) {
            suspendCancellableCoroutine { continuation ->
                val queued = synchronized(this@Kv4pAprsSession) {
                    val blocked = transmitBlockReason()
                    when {
                        System.currentTimeMillis() >= expiresAt -> {
                            continuation.resume(ProximitySubmission.Expired("Expired before APRS submission."))
                            return@synchronized null
                        }
                        blocked != null -> Result.failure(IllegalStateException(blocked))
                        stationAddress != sender -> Result.failure(IllegalStateException("APRS station address changed."))
                        else -> byteTransport.write(frame) { result ->
                            if (continuation.isActive) {
                                continuation.resume(
                                    if (result.isSuccess) ProximitySubmission.Submitted("Written to TNC; delivery is not confirmed.")
                                    else ProximitySubmission.Uncertain("APRS link write outcome unknown: ${result.exceptionOrNull()?.message}"),
                                )
                            }
                        }
                    }
                }
                if (queued != null && queued.isFailure && continuation.isActive) {
                    continuation.resume(ProximitySubmission.Failed(queued.exceptionOrNull()?.message ?: "APRS write rejected."))
                }
            }
        } ?: ProximitySubmission.Uncertain("Timed out waiting for APRS link write; inspect before retrying.")
    }

    @Synchronized
    fun transmitOnce(
        addressee: String,
        text: String,
        messageId: String,
        groupKey: String? = null,
        groupDeliveryId: String? = null,
    ): Result<Unit> {
        Log.i(TAG, "TX requested while open=${open.get()}")
        val transmitBlock = messageTransmitBlockReason()
        if (transmitBlock != null) return Result.failure(IllegalStateException(transmitBlock))
        val now = System.currentTimeMillis()
        val normalizedAddressee = runCatching {
            org.emergencyham.androidgateway.aprs.normalizeAprsAddress(addressee)
        }.getOrElse { return Result.failure(it) }
        val protocolId = messageId.ifBlank {
            ((System.currentTimeMillis() / 1000) % 99_999 + 1).toString()
        }
        val information = runCatching {
            formatAprsMessage(normalizedAddressee, text, protocolId)
        }.getOrElse { return Result.failure(it) }
        val kissFrame = runCatching {
            encodeKissDataFrame(
                encodeAx25UiFrame(
                    source = stationAddress,
                    destination = "APZEHN",
                    path = emptyList(),
                    information = information,
                ),
            )
        }.getOrElse { return Result.failure(it) }
        val createdAt = System.currentTimeMillis()
        val message = Message(
            id = newId("message"),
            conversationId = "aprs-out:$normalizedAddressee",
            direction = "OUTBOUND",
            sourceTransport = "APRS",
            sourceAddress = stationAddress,
            destinationTransport = "APRS",
            destinationAddress = normalizedAddressee,
            body = text,
            protocolMessageId = protocolId,
            state = "QUEUED",
            createdAt = createdAt,
            updatedAt = createdAt,
            conversationScope = if (groupKey == null) "DIRECT" else "GROUP",
            groupKey = groupKey,
            groupDeliveryId = groupDeliveryId,
            isEhnTraffic = true,
        )
        lastSubmitAt.set(now)
        scope.launch {
            val dao = GatewayDatabase.get(context).gatewayDao()
            try {
                dao.insertConversation(
                    Conversation(
                        id = message.conversationId,
                        title = normalizedAddressee,
                        createdAt = createdAt,
                        updatedAt = createdAt,
                    ),
                )
                dao.insertMessage(message)
                Log.i(
                    TAG,
                    "TX submit bytes=${kissFrame.size} source=$stationAddress destination=$normalizedAddressee message_id=$protocolId",
                )
                val queued = byteTransport.write(kissFrame) { result ->
                    scope.launch {
                        val completedAt = System.currentTimeMillis()
                        val outcome = if (result.isSuccess) "SUBMITTED_TO_TNC" else "UNCERTAIN"
                        dao.updateMessage(message.copy(state = outcome, updatedAt = completedAt))
                        dao.insertDeliveryAttempt(
                            DeliveryAttempt(
                                id = newId("attempt"),
                                messageId = message.id,
                                transport = "APRS",
                                attemptNumber = 1,
                                outcome = outcome,
                                transportReference = protocolId,
                                errorDetail = result.exceptionOrNull()?.message,
                                attemptedAt = completedAt,
                            ),
                        )
                        if (result.isSuccess) {
                            Log.i(TAG, "TX submitted through byte transport")
                            update(
                                connection = "Submitted to TNC",
                                detail = "APRS message written after durable queue; no ACK implied",
                            )
                        } else {
                            Log.e(TAG, "TX write outcome uncertain", result.exceptionOrNull())
                            update(
                                connection = "Error",
                                detail = "APRS write outcome uncertain; check gateway before retry",
                            )
                        }
                    }
                }
                if (queued.isFailure) throw queued.exceptionOrNull()
                    ?: IllegalStateException("Byte transport rejected the APRS frame")
            } catch (exception: Exception) {
                Log.e(TAG, "TX KISS write failed", exception)
                val failedAt = System.currentTimeMillis()
                dao.getMessage(message.id)?.let {
                    dao.updateMessage(
                        it.copy(state = "FAILED", updatedAt = failedAt),
                    )
                }
                dao.insertDeliveryAttempt(
                    DeliveryAttempt(
                        id = newId("attempt"),
                        messageId = message.id,
                        transport = "APRS",
                        attemptNumber = 1,
                        outcome = "FAILED",
                        transportReference = protocolId,
                        errorDetail = exception.message,
                        attemptedAt = failedAt,
                    ),
                )
                update(connection = "Error", detail = "APRS USB write failed: ${exception.message}")
            }
        }
        return Result.success(Unit)
    }

    @Synchronized
    override fun close() {
        open.set(false)
        byteTransport.close()
        positionQueue.close()
        scope.cancel()
    }

    @Synchronized
    override fun onConnectionStateChanged(state: ByteStreamConnectionState) {
        when (state.phase) {
            ByteStreamConnectionPhase.CONNECTED -> {
                if (genericKiss && !GenericKissUsbSelection.hasSelection()) {
                    open.set(false)
                    radioReadiness = Kv4pRadioReadiness.BLOCKED
                    radioValidationDetail = "USB selection expired; APRS TX is blocked"
                    update(
                        connection = "Selection required",
                        detail = "Select the connected generic USB KISS device in Settings.",
                        transportKind = state.kind,
                    )
                    return
                }
                open.set(true)
                radioProfileDetected = !genericKiss
                kissDecoder = KissStreamDecoder()
                freshDeviceStateAt = 0
                if (genericKiss) {
                    radioReadiness = Kv4pRadioReadiness.BLOCKED
                    radioValidationDetail = "Generic KISS: radio configuration is not verified"
                } else {
                    beginValidationCycle()
                }
                update(
                    connection = "Receive ready",
                    detail = state.detail,
                    transportKind = state.kind,
                )
            }
            ByteStreamConnectionPhase.CONNECTING -> {
                open.set(false)
                update(
                    connection = "Connecting",
                    detail = state.detail,
                    transportKind = state.kind,
                )
            }
            ByteStreamConnectionPhase.PERMISSION_REQUIRED -> {
                open.set(false)
                radioReadiness = Kv4pRadioReadiness.BLOCKED
                radioValidationDetail = "Waiting for transport permission"
                update(
                    connection = "Permission required",
                    detail = state.detail,
                    transportKind = state.kind,
                )
            }
            ByteStreamConnectionPhase.DISCONNECTED -> {
                open.set(false)
                validationGeneration.incrementAndGet()
                pendingSequence = null
                radioReadiness = Kv4pRadioReadiness.BLOCKED
                radioValidationDetail = "KV4P disconnected; APRS TX is blocked"
                update(
                    connection = "Disconnected",
                    detail = state.detail,
                    transportKind = state.kind,
                )
            }
            ByteStreamConnectionPhase.ERROR -> {
                open.set(false)
                validationGeneration.incrementAndGet()
                pendingSequence = null
                radioReadiness = Kv4pRadioReadiness.BLOCKED
                radioValidationDetail = "Transport error; APRS TX is blocked"
                Log.e(TAG, "transport error: ${state.detail}")
                update(
                    connection = "Error",
                    detail = state.detail,
                    transportKind = state.kind,
                )
            }
        }
    }

    @Synchronized
    override fun onBytesReceived(bytes: ByteArray) {
        if (!open.get()) return
        val frames = kissDecoder.feed(bytes)
        Log.d(
            TAG,
            "transport_bytes=${bytes.size} kiss_frames=${frames.size} malformed=${kissDecoder.malformedCount}",
        )
        var errors = state.decodeErrors
        var packets = state.packetsReceived
        var lastPacket = state.lastPacket
        frames.filter { it.port == 0 && it.command == 0 }.forEach { frame ->
            val decoded = runCatching { decodeAx25UiFrame(frame.payload) }
            packets++
            decoded
                .onSuccess {
                    Log.d(
                        TAG,
                        "ax25 source=${it.source} destination=${it.destination} info_length=${it.information.length}",
                    )
                    lastPacket = "${it.source}>${it.destination}:${it.information}"
                    val receivedAt = System.currentTimeMillis()
                    val position = parseAprsPosition(it.information)
                    logTraffic(AprsTraffic(
                        "INBOUND", it.source, it.destination, it.information,
                        if (position == null) "FRAME_RX" else "POSITION_RX", receivedAt, it.path,
                    ))
                    position?.let { receivedPosition ->
                        val queued = positionQueue.trySend(
                            ReceivedPosition(it.source, receivedPosition, receivedAt),
                        )
                        if (queued.isFailure) {
                            Log.e(TAG, "APRS position queue unavailable or full")
                            update(detail = "APRS participant position queue unavailable or full.")
                        }
                    }
                    if (stationAddress.isNotBlank()) {
                        scope.launch {
                            val result = inbox.record(it, stationAddress)
                            Log.d(
                                TAG,
                                "inbox inserted=${result.inserted} duplicate=${result.duplicate} filtered=${result.filtered}",
                            )
                            if (
                                result.inserted &&
                                it.information.startsWith(":") &&
                                autoAckEnabled
                            ) {
                                val classified = runCatching {
                                    org.emergencyham.androidgateway.aprs.classifyAprsMessage(
                                        it.information,
                                        stationAddress,
                                    )
                                }.getOrNull()
                                if (
                                    classified?.disposition ==
                                    org.emergencyham.androidgateway.aprs.AprsDisposition.DIRECTED &&
                                    classified.messageId != null
                                ) {
                                    val ack = acknowledgeOnce(it.source, classified.messageId)
                                    if (ack.isFailure) {
                                        Log.w(
                                            TAG,
                                            "automatic ACK not sent: ${ack.exceptionOrNull()?.message}",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                .onFailure {
                    errors++
                    Log.w(TAG, "AX.25 decode failed", it)
                }
        }
        frames.filter { !genericKiss && it.port == 0 && it.command == 6 }.forEach { frame ->
            val vendorCommand = frame.payload.getOrNull(5)?.toInt()?.and(0xFF)
            Log.d(TAG, "KV4P vendor frame bytes=${frame.payload.size} command=$vendorCommand")
            when (val event = Kv4pControlProtocol.decode(frame.payload, radioState)) {
                is Kv4pControlEvent.State -> {
                    radioState = event.state
                    Kv4pRadioStateStore.save(context, radioState)
                    if (
                        vendorCommand == 0x0B ||
                        (
                            vendorCommand == 0x06 &&
                                radioState.txFrequencyMhz != null &&
                                radioState.rxFrequencyMhz != null
                            )
                    ) {
                        freshDeviceStateAt = System.currentTimeMillis()
                        handleFreshRadioState()
                    }
                    Log.d(
                        TAG,
                        "KV4P state sequence=${radioState.appliedSequence} " +
                            "tx=${radioState.txFrequencyMhz} rx=${radioState.rxFrequencyMhz} " +
                            "bw=${radioState.bandwidth} highPower=${radioState.highPower} " +
                            "txAllowed=${radioState.txAllowed}",
                    )
                    update()
                }
                Kv4pControlEvent.Unsupported -> {
                    Log.d(TAG, "unsupported KV4P vendor frame")
                }
            }
        }
        frames.filter { it.port != 0 || it.command != 0 }.forEach {
            Log.d(TAG, "unsupported_kiss port=${it.port} command=${it.command}")
        }
        if (kissDecoder.malformedCount > state.decodeErrors) {
            errors = kissDecoder.malformedCount
        }
        update(
            connection = "Receiving",
            packetsReceived = packets,
            decodeErrors = errors,
            lastPacket = lastPacket,
        )
    }

    @Synchronized
    private fun update(
        connection: String = state.connection,
        detail: String = state.detail,
        packetsReceived: Int = state.packetsReceived,
        decodeErrors: Int = state.decodeErrors,
        lastPacket: String = state.lastPacket,
        transportKind: ByteStreamTransportKind? = state.transportKind,
    ) {
        state = Kv4pState(
            connection,
            detail,
            packetsReceived,
            decodeErrors,
            lastPacket,
            radioState,
            radioProfileDetected,
            radioReadiness,
            radioValidationDetail,
            transportKind,
        )
        scope.launch(Dispatchers.Main.immediate) { onState(state) }
    }

    @Synchronized
    private fun transmitBlockReason(): String? = aprsTransmitBlockReason(
        enabled = operatorTransmitEnabled,
        connected = open.get(),
        genericKiss = genericKiss,
        readiness = radioReadiness,
        radioConfigValid = radioState.radioConfigValid,
        validationDetail = radioValidationDetail,
    )

    @Synchronized
    private fun beginValidationCycle() {
        val generation = validationGeneration.incrementAndGet()
        pendingSequence = null
        repairAttempted = false
        radioReadiness = Kv4pRadioReadiness.WAITING_FOR_STATE
        radioValidationDetail = "Waiting up to 2 seconds for fresh KV4P DeviceState"
        update()
        scope.launch {
            delay(2_000)
            synchronized(this@Kv4pAprsSession) {
                if (
                    validationGeneration.get() == generation &&
                    open.get() &&
                    radioReadiness == Kv4pRadioReadiness.WAITING_FOR_STATE
                ) {
                    if (
                        freshDeviceStateAt > 0 &&
                        Kv4pRadioValidation.validate(
                            radioState,
                            expectedRadioConfiguration,
                        ).ready
                    ) {
                        markRadioReady()
                    } else {
                        submitStoredConfiguration()
                    }
                }
            }
        }
    }

    @Synchronized
    private fun handleFreshRadioState() {
        val validation = Kv4pRadioValidation.validate(radioState, expectedRadioConfiguration)
        val awaitingSequence = pendingSequence
        if (awaitingSequence != null) {
            if (radioState.appliedSequence != awaitingSequence) return
            if (validation.ready) {
                markRadioReady()
            } else {
                radioReadiness = Kv4pRadioReadiness.BLOCKED
                radioValidationDetail =
                    "KV4P applied sequence $awaitingSequence but validation failed: " +
                    validation.mismatches.joinToString()
                update()
            }
            return
        }
        if (validation.ready) {
            markRadioReady()
            return
        }
        submitStoredConfiguration()
    }

    @Synchronized
    private fun markRadioReady() {
        val changed = radioReadiness != Kv4pRadioReadiness.READY
        pendingSequence = null
        repairAttempted = false
        radioReadiness = Kv4pRadioReadiness.READY
        radioValidationDetail = "Fresh DeviceState matches stored gateway radio configuration"
        if (changed) {
            Log.i(TAG, "KV4P radio validated; APRS TX runtime gate is ready")
            update()
        }
    }

    @Synchronized
    private fun submitStoredConfiguration() {
        if (repairAttempted) return
        val rangeError = when {
            radioState.minFrequencyMhz != null &&
                (
                    expectedRadioConfiguration.txFrequencyMhz < radioState.minFrequencyMhz!! ||
                        expectedRadioConfiguration.rxFrequencyMhz < radioState.minFrequencyMhz!!
                    ) -> "Stored frequency is below the radio's supported range"
            radioState.maxFrequencyMhz != null &&
                (
                    expectedRadioConfiguration.txFrequencyMhz > radioState.maxFrequencyMhz!! ||
                        expectedRadioConfiguration.rxFrequencyMhz > radioState.maxFrequencyMhz!!
                    ) -> "Stored frequency is above the radio's supported range"
            else -> null
        }
        if (rangeError != null) {
            radioReadiness = Kv4pRadioReadiness.BLOCKED
            radioValidationDetail = rangeError
            update()
            return
        }
        if (!open.get()) {
            radioReadiness = Kv4pRadioReadiness.BLOCKED
            radioValidationDetail = "KV4P is not connected"
            update()
            return
        }
        repairAttempted = true
        radioReadiness = Kv4pRadioReadiness.CONFIGURING
        radioValidationDetail = "Applying stored gateway radio configuration"
        update()
        val baseSequence = radioState.appliedSequence ?: System.currentTimeMillis()
        val sequence = (baseSequence + 1) and 0xFFFFFFFFL
        pendingSequence = sequence
        val queued = byteTransport.write(
            Kv4pControlProtocol.desiredStateFrame(sequence, expectedRadioConfiguration),
        ) { result ->
            synchronized(this@Kv4pAprsSession) {
                if (result.isFailure && pendingSequence == sequence) {
                    radioReadiness = Kv4pRadioReadiness.BLOCKED
                    radioValidationDetail =
                        "Could not apply stored radio configuration: " +
                        result.exceptionOrNull()?.message
                    Log.e(TAG, radioValidationDetail, result.exceptionOrNull())
                    update()
                }
            }
        }
        if (queued.isFailure) {
            radioReadiness = Kv4pRadioReadiness.BLOCKED
            radioValidationDetail =
                "Could not queue stored radio configuration: ${queued.exceptionOrNull()?.message}"
            Log.e(TAG, radioValidationDetail, queued.exceptionOrNull())
            update()
            return
        }
        radioReadiness = Kv4pRadioReadiness.VERIFYING
        radioValidationDetail = "Waiting for KV4P applied sequence $sequence"
        Log.i(TAG, "Stored radio configuration queued sequence=$sequence")
        update()
        scope.launch {
            delay(3_000)
            if (
                pendingSequence == sequence &&
                radioReadiness == Kv4pRadioReadiness.VERIFYING
            ) {
                radioReadiness = Kv4pRadioReadiness.BLOCKED
                radioValidationDetail =
                    "KV4P did not confirm applied sequence $sequence; APRS TX remains blocked"
                update()
            }
        }
    }
}

