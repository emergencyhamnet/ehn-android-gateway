package org.emergencyham.androidgateway.gateways.meshtastic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.room.withTransaction
import org.emergencyham.androidgateway.MainActivity
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.MeshtasticInboxRepository
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.sms.MeshtasticSmsRelay
import org.emergencyham.androidgateway.sms.MeshSmsRelayResult
import org.emergencyham.androidgateway.sms.SmsGateway
import org.emergencyham.androidgateway.sms.MeshtasticGroupSmsRelay
import org.emergencyham.androidgateway.sms.MeshGroupSmsResult
import org.emergencyham.androidgateway.sms.GroupSmsFanout
import org.emergencyham.androidgateway.sms.GroupSmsOutcome
import org.emergencyham.androidgateway.transport.usb.UsbSerialByteStreamTransport
import org.emergencyham.androidgateway.position.PhonePositionProvider
import org.emergencyham.androidgateway.position.PhonePositionStore
import kotlin.coroutines.resume

private data class QueuedParticipantPosition(
    val position: MeshtasticParticipantPosition,
    val profile: IntendedMeshtasticConfiguration,
)

class MeshtasticService : Service() {
    private val errors = CoroutineExceptionHandler { _, error ->
        Log.e(TAG, "Meshtastic background task failed", error)
        stateFlow.value = stateFlow.value.copy(
            logError = "Meshtastic background task failed: ${error.message}",
        )
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
    private val logScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errors)
    private val positionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + errors)
    private val events = Channel<MeshLogEvent>(1024)
    private val positions = Channel<QueuedParticipantPosition>(256)
    @Volatile private var session: MeshtasticSession? = null
    private val sendMutex = Mutex()
    private var phonePositionJob: Job? = null
    private var phonePositionEnabled = false
    private var foregroundStarted = false
    @Volatile private var stoppingForUsbSelection = false
    private val stopped = CompletableDeferred<Unit>()

    override fun onCreate() {
        super.onCreate()
        activeServiceRef = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Meshtastic USB connection", NotificationManager.IMPORTANCE_LOW),
        )
        stateFlow.value = MeshtasticState()
        positionScope.launch {
            val dao = GatewayDatabase.get(this@MeshtasticService).gatewayDao()
            val settingsStore = StationSettingsStore(this@MeshtasticService)
            for (queued in positions) {
                try {
                    val position = queued.position
                    val settings = settingsStore.settings.first()
                    if (settings.activeGateway == "MESHTASTIC" &&
                        settings.meshtasticGroupChannelIndex == position.channel &&
                        settings.meshtasticProfile?.encode() == queued.profile.encode() &&
                        session?.hasIntendedConfiguration(
                            settings.meshtasticProfile,
                            settings.meshtasticGroupChannelIndex,
                        ) == true
                    ) {
                        dao.recordMeshtasticPosition(position)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e(TAG, "Could not store Meshtastic participant position", error)
                    stateFlow.update {
                        it.copy(participantPositionError = "Could not store a Meshtastic participant position.")
                    }
                }
            }
        }.invokeOnCompletion { positionScope.cancel() }
        logScope.launch {
            val database = GatewayDatabase.get(this@MeshtasticService)
            val repository = MeshtasticInboxRepository(database.gatewayDao())
            val settingsStore = StationSettingsStore(this@MeshtasticService)
            database.gatewayDao().recoverInterruptedInboundRelays(System.currentTimeMillis())
            for (event in events) {
                val settings = settingsStore.settings.first()
                val inbound = database.withTransaction {
                    val recorded = repository.record(event, settings.meshtasticGroupChannelIndex, settings.defaultGroup)
                    if (recorded != null && settings.activeGateway == "MESHTASTIC" &&
                        (recorded.conversationScope == "GROUP" ||
                            (event.isDirectToLocalNode && event.text?.trim()?.startsWith("@") == true))
                    ) {
                        database.gatewayDao().setMessageState(recorded.id, "RELAY_PENDING", System.currentTimeMillis())
                    }
                    recorded
                }
                if (inbound != null && settings.activeGateway == "MESHTASTIC") {
                    val groupResult = MeshtasticGroupSmsRelay(database.gatewayDao()) { text, groupKey, sourceId ->
                        database.gatewayDao().setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
                        val source = database.gatewayDao().getContact(sourceId)
                        if (source == null || source.transport != ContactTransport.MESHTASTIC ||
                            !source.enabled || !source.gatewayEnabled || !source.verified ||
                            source.reviewStatus != "APPROVED" || source.meshtasticNodeId != inbound.sourceAddress ||
                            text != "@${source.ehnHandle}: ${inbound.body}"
                        ) {
                            GroupSmsOutcome(0, listOf("Mesh sender is no longer authorized."))
                        } else {
                            GroupSmsFanout(database.gatewayDao()) { number, message, group ->
                                SmsGateway(this@MeshtasticService).sendRelay(number, message, group)
                            }.send(text, groupKey, sourceId)
                        }
                    }.relay(event, inbound, settings.meshtasticGroupChannelIndex, settings.defaultGroup)
                    if (groupResult != MeshGroupSmsResult.NotApplicable) {
                        val detail = when (groupResult) {
                            is MeshGroupSmsResult.Blocked -> "Mesh group relay blocked: ${groupResult.reason}"
                            is MeshGroupSmsResult.Submitted ->
                                "Mesh group relay: ${groupResult.outcome.submitted} SMS submitted" +
                                    if (groupResult.outcome.failures.isEmpty()) "."
                                    else "; ${groupResult.outcome.failures.joinToString("; ")}"
                            MeshGroupSmsResult.NotApplicable -> error("Unexpected group relay result")
                        }
                        database.gatewayDao().setMessageState(
                            inbound.id,
                            when (groupResult) {
                                is MeshGroupSmsResult.Blocked -> "RELAY_BLOCKED"
                                is MeshGroupSmsResult.Submitted ->
                                    if (groupResult.outcome.failures.isEmpty()) "RELAY_GROUP_SUBMITTED" else "RELAY_UNCERTAIN"
                                MeshGroupSmsResult.NotApplicable -> error("Unexpected group relay result")
                            },
                            System.currentTimeMillis(),
                        )
                        database.withTransaction {
                            repository.record(
                                MeshLogEvent(
                                    kind = "SMS_RELAY_STATUS", detail = detail,
                                    source = event.source, destination = event.destination,
                                    packetId = event.packetId,
                                ),
                            )
                        }
                        continue
                    }
                    val directResult = MeshtasticDirectRelay(database.gatewayDao()) { sourceId, sourceNode, sourceHandle, contactId, node, text ->
                        database.gatewayDao().setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
                        relayMeshDirect(
                            sourceId, sourceNode, sourceHandle, contactId, node,
                            inbound.destinationAddress.orEmpty().removePrefix("@"), text,
                        )
                    }.relay(event, inbound)
                    if (directResult != MeshtasticDirectRelayResult.NotApplicable) {
                        val detail = when (directResult) {
                            MeshtasticDirectRelayResult.Written -> "Mesh relay USB write completed; RF delivery is not confirmed."
                            is MeshtasticDirectRelayResult.Blocked -> "Mesh relay blocked: ${directResult.reason}"
                            is MeshtasticDirectRelayResult.Uncertain -> "Mesh relay not confirmed: ${directResult.reason}"
                            MeshtasticDirectRelayResult.NotApplicable -> error("Unexpected relay result")
                        }
                        database.gatewayDao().setMessageState(
                            inbound.id,
                            when (directResult) {
                                MeshtasticDirectRelayResult.Written -> "RELAY_USB_WRITTEN"
                                is MeshtasticDirectRelayResult.Blocked -> "RELAY_BLOCKED"
                                else -> "RELAY_UNCERTAIN"
                            },
                            System.currentTimeMillis(),
                        )
                        database.withTransaction {
                            repository.record(MeshLogEvent(
                                kind = "MESH_RELAY_STATUS", detail = detail,
                                source = event.source, destination = event.destination, packetId = event.packetId,
                            ))
                        }
                        continue
                    }
                    val result = MeshtasticSmsRelay(database.gatewayDao()) { number, text ->
                        database.gatewayDao().setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
                        SmsGateway(this@MeshtasticService).sendRelay(number, text)
                    }.relay(event, inbound)
                    if (result == MeshSmsRelayResult.NotApplicable) {
                        if (inbound.conversationScope == "GROUP" ||
                            (event.isDirectToLocalNode && event.text?.trim()?.startsWith("@") == true)
                        ) {
                            database.gatewayDao().setMessageState(inbound.id, "RECEIVED", System.currentTimeMillis())
                        }
                    } else {
                        val detail = when (result) {
                            MeshSmsRelayResult.Submitted -> "SMS submitted to Android; delivery is not yet confirmed."
                            is MeshSmsRelayResult.Blocked -> "Mesh to SMS relay blocked: ${result.reason}"
                            is MeshSmsRelayResult.Uncertain -> "Mesh to SMS relay not confirmed: ${result.reason}"
                            MeshSmsRelayResult.NotApplicable -> error("Unexpected relay result")
                        }
                        database.gatewayDao().setMessageState(
                            inbound.id,
                            when (result) {
                                MeshSmsRelayResult.Submitted -> "RELAY_SMS_SUBMITTED"
                                is MeshSmsRelayResult.Blocked -> "RELAY_BLOCKED"
                                else -> "RELAY_UNCERTAIN"
                            },
                            System.currentTimeMillis(),
                        )
                        database.withTransaction {
                            repository.record(
                                MeshLogEvent(
                                    kind = "SMS_RELAY_STATUS", detail = detail,
                                    source = event.source, destination = event.destination,
                                    packetId = event.packetId,
                                ),
                            )
                        }
                    }
                }
            }
        }.invokeOnCompletion { logScope.cancel() }
        scope.launch {
            StationSettingsStore(this@MeshtasticService).settings.collectLatest { settings ->
                if (stoppingForUsbSelection) return@collectLatest
                if (settings.activeGateway != "MESHTASTIC") {
                    phonePositionJob?.cancel()
                    phonePositionJob = null
                    phonePositionEnabled = false
                    stopSelf()
                } else if (session == null) {
                    val vendor = settings.meshtasticUsbVendorId
                    val product = settings.meshtasticUsbProductId
                    if (vendor == null || product == null) {
                        stateFlow.value = MeshtasticState(
                            phase = "ERROR", detail = "Select the Meshtastic USB device in Settings.",
                        )
                        stopSelf()
                        return@collectLatest
                    }
                    val newSession = MeshtasticSession(
                        transport = UsbSerialByteStreamTransport(
                            this@MeshtasticService,
                            MeshtasticUsbProfile.selector(vendor, product),
                            MeshtasticUsbProfile.serialSettings,
                        ),
                        onState = { next ->
                            stateFlow.update {
                                next.copy(
                                    logError = it.logError,
                                    participantPositionError = it.participantPositionError,
                                    transmitStatus = it.transmitStatus,
                                    phonePositionStatus = it.phonePositionStatus,
                                )
                            }
                        },
                        onEvent = { event ->
                            if (events.trySend(event).isFailure) {
                                val detail = "Meshtastic log queue is full; an event could not be saved."
                                Log.e(TAG, detail)
                                stateFlow.value = stateFlow.value.copy(logError = detail)
                            }
                        },
                        profile = settings.meshtasticProfile,
                        groupChannelIndex = settings.meshtasticGroupChannelIndex,
                        repairJournal = PreferencesMeshtasticRepairJournal(this@MeshtasticService),
                        positionJournal = PreferencesMeshtasticPositionJournal(this@MeshtasticService),
                        onParticipantPosition = { position, verifiedProfile ->
                            if (positions.trySend(QueuedParticipantPosition(position, verifiedProfile)).isFailure) {
                                val detail = "Meshtastic position queue is full; a position could not be saved."
                                Log.e(TAG, detail)
                                stateFlow.update { it.copy(participantPositionError = detail) }
                            }
                        },
                    )
                    session = newSession
                    newSession.connect()
                } else {
                    session?.setIntendedConfiguration(settings.meshtasticProfile, settings.meshtasticGroupChannelIndex)
                }
                if (settings.activeGateway == "MESHTASTIC" &&
                    phonePositionEnabled != settings.meshtasticPhonePositionEnabled
                ) {
                    phonePositionEnabled = settings.meshtasticPhonePositionEnabled
                    restartPhonePositionSync()
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(1_000L)
                session?.tick()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        foregroundStarted = true
        if (phonePositionEnabled && phonePositionJob == null) restartPhonePositionSync()
        if (!stoppingForUsbSelection) session?.connect()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (activeServiceRef === this) activeServiceRef = null
        session?.close()
        session = null
        events.close()
        positions.close()
        scope.cancel()
        super.onDestroy()
        stopped.complete(Unit)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun restartPhonePositionSync() {
        phonePositionJob?.cancel()
        phonePositionJob = null
        if (!foregroundStarted) return
        if (!phonePositionEnabled) {
            stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is off; the node may retain its last position.") }
            return
        }
        phonePositionJob = scope.launch {
            val provider = PhonePositionProvider(this@MeshtasticService)
            while (isActive) {
                val node = stateFlow.value
                if (node.phase != "READY") {
                    stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is waiting for the node to be READY.") }
                    delay(5_000L)
                    continue
                }
                if (node.positionConfiguration == null) {
                    stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is waiting for node position settings.") }
                    delay(5_000L)
                    continue
                }
                if (node.positionConfiguration.fixedPosition) {
                    stateFlow.update { it.copy(phonePositionStatus = "Disable fixed position in the Meshtastic app to use phone GPS.") }
                    delay(30_000L)
                    continue
                }
                if (!provider.hasPermission()) {
                    stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync needs precise location permission in General Settings.") }
                } else {
                    val position = PhonePositionStore.current(this@MeshtasticService)
                    if (position == null) {
                        stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is waiting for the shared phone position.") }
                    } else {
                        val current = session
                        val result = if (current == null) {
                            Result.failure(IllegalStateException("Meshtastic session is unavailable."))
                        } else {
                            withTimeoutOrNull(10_000L) {
                                suspendCancellableCoroutine<Result<Unit>> { continuation ->
                                    val queued = current.sendPhonePosition(position, System.currentTimeMillis()) {
                                        if (continuation.isActive) continuation.resume(it)
                                    }
                                    if (queued.isFailure && continuation.isActive) continuation.resume(queued)
                                }
                            } ?: Result.failure(IllegalStateException("USB position submission timed out."))
                        }
                        stateFlow.update {
                            it.copy(phonePositionStatus = result.fold(
                                onSuccess = { "Phone GPS submitted to the node; the node may broadcast it." },
                                onFailure = { error -> "Phone GPS sync paused: ${error.message}" },
                            ))
                        }
                    }
                }
                delay(60_000L)
            }
        }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("EHN Meshtastic gateway")
            .setContentText("USB session; direct/group message relay active")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()

    companion object {
        private const val TAG = "EhnMeshtastic"
        private const val CHANNEL_ID = "ehn_meshtastic_connection"
        private const val NOTIFICATION_ID = 4102
        private val stateFlow = MutableStateFlow(MeshtasticState())
        @Volatile private var activeServiceRef: MeshtasticService? = null
        val state: StateFlow<MeshtasticState> = stateFlow

        fun start(context: Context) {
            context.startForegroundService(Intent(context, MeshtasticService::class.java))
        }

        suspend fun stopForUsbSelection(context: Context) {
            val service = activeServiceRef ?: run {
                context.stopService(Intent(context, MeshtasticService::class.java))
                return
            }
            service.sendMutex.withLock {
                service.stoppingForUsbSelection = true
                service.session?.pauseForSettingsChange()
                service.session?.close()
                service.session = null
                context.stopService(Intent(context, MeshtasticService::class.java))
                withTimeout(10_000) { service.stopped.await() }
            }
        }

        fun applyPositionSettings(
            enabled: Boolean, interval: Int, smart: Boolean, channel: Int, precision: Int, smartInterval: Int,
        ): Result<Unit> =
            activeServiceRef?.session?.applyPositionSettings(enabled, interval, smart, channel, precision, smartInterval)
                ?: Result.failure(IllegalStateException("Meshtastic session is unavailable."))

        fun discardPositionBackup(): Result<Unit> =
            activeServiceRef?.session?.discardPositionBackup()
                ?: Result.failure(IllegalStateException("Meshtastic session is unavailable."))

        fun acceptPositionInterval(): Result<Unit> =
            activeServiceRef?.session?.acceptPositionInterval()
                ?: Result.failure(IllegalStateException("Meshtastic session is unavailable."))

        suspend fun <T> withSettingsChange(update: suspend () -> T): T {
            val service = activeServiceRef ?: return update()
            return service.sendMutex.withLock {
                service.session?.pauseForSettingsChange()
                try {
                    update()
                } finally {
                    val settings = StationSettingsStore(service).settings.first()
                    if (settings.activeGateway == "MESHTASTIC") {
                        service.session?.resumeAfterSettingsChange(
                            settings.meshtasticProfile, settings.meshtasticGroupChannelIndex,
                        )
                    }
                }
            }
        }

        suspend fun transmitDirect(
            contactId: String,
            expectedNodeId: String,
            channel: Int,
            text: String,
            maySubmit: suspend () -> Boolean = { true },
        ): Result<Unit> = transmit { it.sendDirect(contactId, expectedNodeId, channel, text, maySubmit) }

        suspend fun transmitChannel(
            channel: Int, text: String, maySubmit: suspend () -> Boolean = { true },
        ): Result<Unit> = transmit { it.sendChannel(channel, text, maySubmit) }

        suspend fun relaySmsDirect(
            sourceId: String,
            sourceAddress: String,
            sourceHandle: String,
            contactId: String,
            expectedNodeId: String,
            text: String,
        ): Result<Unit> = transmit { sender ->
            val service = checkNotNull(activeServiceRef) { "Meshtastic service is unavailable." }
            validateSmsRelaySource(service, sourceId, sourceAddress, sourceHandle)
            val channel = checkNotNull(stateFlow.value.channels.singleOrNull { it.role == "PRIMARY" }?.index) {
                "No unique primary Meshtastic channel is available."
            }
            sender.sendDirect(contactId, expectedNodeId, channel, text)
        }

        private suspend fun relayMeshDirect(
            sourceId: String,
            sourceNode: String,
            sourceHandle: String,
            contactId: String,
            expectedNodeId: String,
            destinationHandle: String,
            text: String,
        ): Result<Unit> = transmit { sender ->
            val service = checkNotNull(activeServiceRef) { "Meshtastic service is unavailable." }
            val dao = GatewayDatabase.get(service).gatewayDao()
            val channel = checkNotNull(stateFlow.value.channels.singleOrNull { it.role == "PRIMARY" }?.index) {
                "No unique primary Meshtastic channel is available."
            }
            sender.sendDirect(contactId, expectedNodeId, channel, text) {
                val source = dao.getContact(sourceId)
                source != null && source.transport == ContactTransport.MESHTASTIC && source.enabled &&
                    source.gatewayEnabled && source.verified && source.reviewStatus == "APPROVED" &&
                    source.meshtasticNodeId == sourceNode && source.ehnHandle == sourceHandle &&
                    dao.findRegistrationCandidate(mesh = sourceNode).singleOrNull()?.id == sourceId &&
                    dao.findRegistrationCandidate(mesh = expectedNodeId).singleOrNull()?.id == contactId &&
                    dao.findContactsByRawHandle(destinationHandle).singleOrNull()?.id == contactId
            }
        }

        suspend fun relaySmsGroup(
            sourceId: String,
            sourceAddress: String,
            sourceHandle: String,
            expectedChannel: Int,
            expectedGroup: String,
            text: String,
        ): Result<Unit> = transmit { sender ->
            val service = checkNotNull(activeServiceRef) { "Meshtastic service is unavailable." }
            validateSmsRelaySource(service, sourceId, sourceAddress, sourceHandle)
            val settings = StationSettingsStore(service).settings.first()
            check(settings.meshtasticGroupChannelIndex == expectedChannel && settings.defaultGroup == expectedGroup) {
                "Default group or Mesh channel changed before submission."
            }
            sender.sendChannel(expectedChannel, text)
        }

        private suspend fun validateSmsRelaySource(
            service: MeshtasticService,
            sourceId: String,
            sourceAddress: String,
            sourceHandle: String,
        ) {
            val source = checkNotNull(GatewayDatabase.get(service).gatewayDao().getContact(sourceId)) {
                "SMS sender no longer exists."
            }
            check(
                source.transport == ContactTransport.SMS && source.enabled && source.smsEnabled &&
                    source.verified && source.reviewStatus == "APPROVED" && source.ehnHandle == sourceHandle &&
                    (source.smsNumber == sourceAddress || source.rcsName.equals(sourceAddress, ignoreCase = true))
            ) { "SMS sender is no longer authorized." }
        }

        private suspend fun transmit(
            send: suspend (MeshtasticTextSender) -> Result<Unit>,
        ): Result<Unit> {
            val service = activeServiceRef
                ?: return Result.failure(IllegalStateException("Meshtastic service is unavailable."))
            return service.scope.async(Dispatchers.IO) {
                service.sendMutex.withLock {
                    try {
                        val settings = StationSettingsStore(service).settings.first()
                        check(settings.activeGateway == "MESHTASTIC") {
                            "Select the Meshtastic gateway before sending."
                        }
                        val session = checkNotNull(service.session) { "Meshtastic session is unavailable." }
                        check(settings.meshtasticProfileError == null) { settings.meshtasticProfileError.orEmpty() }
                        check(settings.meshtasticProfile != null &&
                            session.hasIntendedConfiguration(settings.meshtasticProfile, settings.meshtasticGroupChannelIndex)
                        ) { "Meshtastic configuration has changed and must be verified before sending." }
                        check(stateFlow.value.logError == null) { "Resolve the gateway logging error before sending." }
                        stateFlow.update { it.copy(transmitStatus = "Submitting mesh text...") }
                        send(MeshtasticTextSender(GatewayDatabase.get(service).gatewayDao(), session))
                            .also { result ->
                                stateFlow.update {
                                    it.copy(
                                        transmitStatus = result.fold(
                                            onSuccess = { "USB write completed." },
                                            onFailure = { error -> error.message ?: "Mesh send failed." },
                                        ),
                                    )
                                }
                            }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.e(TAG, "Meshtastic text send failed", error)
                        val detail = "Send could not complete; if submission began, delivery may be unknown. " +
                            (error.message ?: error.javaClass.simpleName)
                        stateFlow.update { it.copy(transmitStatus = detail) }
                        Result.failure(IllegalStateException(detail, error))
                    }
                }
            }.await()
        }
    }
}
