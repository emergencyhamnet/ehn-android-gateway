package org.emergencyham.androidgateway.gateways.meshcore

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.room.withTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import org.emergencyham.androidgateway.MainActivity
import org.emergencyham.androidgateway.R
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.MeshCorePositionRequest
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.messaging.formatManualGroupSms
import org.emergencyham.androidgateway.position.PhonePositionProvider
import org.emergencyham.androidgateway.position.PhonePositionStore
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.sms.SmsGateway
import org.emergencyham.androidgateway.sms.GroupSmsFanout
import org.emergencyham.androidgateway.sms.SmsRuntime
import org.emergencyham.androidgateway.sms.validateSmsMeshRelaySource
import org.emergencyham.androidgateway.transport.usb.UsbSerialByteStreamTransport
import org.emergencyham.androidgateway.transport.usb.UsbSerialDeviceSelector
import org.emergencyham.androidgateway.transport.usb.UsbSerialSettings

object MeshCoreUsbProfile {
    fun selector(vendorId: Int, productId: Int) = UsbSerialDeviceSelector {
        it.vendorId == vendorId && it.productId == productId
    }
    val serialSettings = UsbSerialSettings(baudRate = 115200, dtr = true, rts = false)
}

private data class QueuedMeshCoreAdvert(val frame: ByteArray, val receivedAt: Long, val verificationId: String)
private data class QueuedMeshCorePositionEvent(
    val request: MeshCorePositionRequest,
    val event: MeshCorePositionRequestEvent,
)

internal fun mayImportCurrentGroupKey(settings: StationSettings, state: MeshCoreState, verificationId: String): Boolean =
    settings.activeGateway == "MESHCORE" && settings.meshCoreExpectedGroupKey == null &&
        settings.meshCoreExpectedGroupKeyError == null && settings.meshCoreProfile?.nodePublicKey == state.nodePublicKey &&
        state.phase == "VERIFIED" && state.verificationId == verificationId && state.channelsComplete &&
        state.groupKeyStatus == MeshCoreGroupKeyStatus.MISSING &&
        state.groupKeyChannelIndex == settings.meshCoreGroupChannelIndex &&
        state.groupKeyName.equals(settings.defaultGroup, ignoreCase = true) &&
        state.availableGroupChannel(settings.meshCoreGroupChannelIndex, settings.defaultGroup) != null

internal suspend fun nextMeshCorePollingContact(dao: GatewayDao, state: MeshCoreState, now: Long): String? {
    if (state.phase != "VERIFIED" || !state.contactsComplete || dao.hasActiveMeshCorePositionRequest()) return null
    val globalLast = dao.lastMeshCorePositionRequestAt()
    if (globalLast != null && (now < globalLast || now - globalLast < 60_000L)) return null
    return dao.getMeshCorePollingContacts().mapNotNull { contact ->
        val key = contact.meshCorePublicKey ?: return@mapNotNull null
        val permissionAt = contact.meshCoreRequestsEnabledAt ?: return@mapNotNull null
        val positionEnabledAt = contact.positionEnabledAt ?: return@mapNotNull null
        if (contact.transport != ContactTransport.MESHCORE || now <= permissionAt || now <= positionEnabledAt ||
            !contact.meshCoreRequestsEnabled || !contact.positionEnabled || !contact.enabled ||
            !contact.gatewayEnabled || !contact.verified || contact.reviewStatus != "APPROVED" ||
            contact.meshCorePollingIntervalMinutes !in StationSettingsStore.SUPPORTED_INTERVALS ||
            dao.countMeshCoreContactsForKey(key) != 1 ||
            key == state.nodePublicKey || state.contacts.none { it.publicKey == key } ||
            state.contacts.count { it.publicKey.startsWith(key.take(12)) } != 1
        ) return@mapNotNull null
        val last = dao.lastMeshCorePositionRequestAt(key)
        if (last != null && (now < last || now - last < 300_000L)) return@mapNotNull null
        val scheduledLast = dao.lastScheduledMeshCorePositionRequestAt(contact.id, permissionAt)
        if (scheduledLast != null &&
            (now < scheduledLast || now - scheduledLast < contact.meshCorePollingIntervalMinutes * 60_000L)
        ) return@mapNotNull null
        contact.id to (scheduledLast ?: permissionAt)
    }.minByOrNull { it.second }?.first
}

class MeshCoreService : Service() {
    private data class SmsSource(val id: String, val address: String, val handle: String)
    private val errors = CoroutineExceptionHandler { _, error ->
        Log.e("EhnMeshCore", "MeshCore background task failed", error)
        stateFlow.value = MeshCoreState(phase = "ERROR", detail = "MeshCore service failed: ${error.message}")
        stopSelf()
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
    private val saveJob = SupervisorJob()
    private val saveScope = CoroutineScope(saveJob + Dispatchers.IO)
    private val stopped = CompletableDeferred<Unit>()
    private val registrationMutex = Mutex()
    private val positions = Channel<QueuedMeshCoreAdvert>(256)
    private val requestEvents = Channel<QueuedMeshCorePositionEvent>(64)
    @Volatile private var registrationError: String? = null
    @Volatile private var positionError: String? = null
    @Volatile private var session: MeshCoreSession? = null
    private var phonePositionEnabled = false
    private var phonePositionJob: Job? = null
    private var advertSchedule: Pair<Boolean, Int>? = null
    private var advertScheduleJob: Job? = null
    private var foregroundStarted = false
    private val firmwareMutex = Mutex()
    private var firmwareVerification = ""
    private val groupKeyImportRunning = AtomicBoolean(false)
    @Volatile private var groupKeyImportNode: String? = null

    override fun onCreate() {
        super.onCreate()
        activeService = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "MeshCore USB connection", NotificationManager.IMPORTANCE_LOW),
        )
        saveScope.launch {
            for (queued in positions) {
                try {
                    val position = parseMeshCoreParticipantPosition(queued.frame, queued.receivedAt) ?: continue
                    val database = GatewayDatabase.get(this@MeshCoreService)
                    settingsMutex.withLock {
                        val settings = StationSettingsStore(this@MeshCoreService).settings.first()
                        if (settings.activeGateway != "MESHCORE") return@withLock
                        val current = {
                            val state = stateFlow.value
                            activeService === this@MeshCoreService && state.phase == "VERIFIED" &&
                                state.verificationId == queued.verificationId && state.nodePublicKey != position.endpoint
                        }
                        if (!current()) return@withLock
                        database.withTransaction {
                            if (!current()) throw MeshCoreInventoryChanged()
                            database.gatewayDao().recordMeshCorePosition(position)
                            if (!current()) throw MeshCoreInventoryChanged()
                        }
                    }
                } catch (_: MeshCoreInventoryChanged) {
                    // The observation belongs to an earlier connection.
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e("EhnMeshCore", "Could not store MeshCore participant position", error)
                    positionError = "Could not store a MeshCore participant position."
                    stateFlow.update { it.copy(participantPositionError = positionError) }
                }
            }
        }
        saveScope.launch {
            for (queued in requestEvents) {
                try {
                    val dao = GatewayDatabase.get(this@MeshCoreService).gatewayDao()
                    val request = queued.request
                    when (val event = queued.event) {
                        MeshCorePositionRequestEvent.Submitted ->
                            dao.markMeshCorePositionRequestSubmitted(request, System.currentTimeMillis())
                        is MeshCorePositionRequestEvent.Failed ->
                            dao.failMeshCorePositionRequest(request, event.state, event.detail, System.currentTimeMillis())
                        is MeshCorePositionRequestEvent.Response -> when (val position = parseMeshCorePositionTelemetry(event.data)) {
                            is MeshCorePositionTelemetry.Position ->
                                dao.finishMeshCorePositionResponse(request, position.latitude, position.longitude, event.receivedAt)
                            MeshCorePositionTelemetry.NoPosition ->
                                dao.finishMeshCorePositionResponse(request, null, null, event.receivedAt)
                            MeshCorePositionTelemetry.Invalid ->
                                dao.failMeshCorePositionRequest(
                                    request, "INVALID_RESPONSE", "Position response could not be decoded.",
                                    event.receivedAt,
                                )
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.e("EhnMeshCore", "Could not record MeshCore position request result", error)
                    positionError = "Could not record a MeshCore position request result."
                    stateFlow.update { it.copy(participantPositionError = positionError) }
                }
            }
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                val dao = GatewayDatabase.get(this@MeshCoreService).gatewayDao()
                dao.recoverInterruptedMeshCoreRelays(System.currentTimeMillis())
                dao.recoverInterruptedMeshCorePositionRequests(System.currentTimeMillis())
            }
            scope.launch {
                while (isActive) {
                    pollPositionIfDue()
                    delay(5_000L)
                }
            }
            StationSettingsStore(this@MeshCoreService).settings.collectLatest { settings ->
                groupKeyImportNode = settings.meshCoreProfile?.nodePublicKey
                if (settings.activeGateway != "MESHCORE") {
                    phonePositionJob?.cancel()
                    phonePositionJob = null
                    stopSelf()
                } else if (session == null) {
                    val vendor = settings.meshCoreUsbVendorId
                    val product = settings.meshCoreUsbProductId
                    if (vendor == null || product == null) {
                        stateFlow.value = MeshCoreState(phase = "ERROR", detail = "Select the MeshCore USB device in Settings.")
                        stopSelf()
                    } else {
                        session = MeshCoreSession(
                            UsbSerialByteStreamTransport(
                                this@MeshCoreService, MeshCoreUsbProfile.selector(vendor, product),
                                MeshCoreUsbProfile.serialSettings,
                            ),
                            onState = { next ->
                                stateFlow.update { previous ->
                                    next.copy(
                                        registrationError = registrationError, participantPositionError = positionError,
                                        phonePositionStatus = previous.phonePositionStatus,
                                        scheduledAdvertStatus = previous.scheduledAdvertStatus,
                                        groupKeyImportError = previous.groupKeyImportError,
                                        firmwareStatus = if (previous.verificationId == next.verificationId) {
                                            previous.firmwareStatus
                                        } else null,
                                    )
                                }
                                if (next.phase in setOf("VERIFIED", "ERROR") && next.verificationId.isNotBlank() &&
                                    next.verificationId != firmwareVerification
                                ) {
                                    firmwareVerification = next.verificationId
                                    recordFirmware(next)
                                }
                                if (next.phase == "VERIFIED" && next.channelsComplete &&
                                    next.groupKeyStatus == MeshCoreGroupKeyStatus.MISSING &&
                                    next.nodePublicKey == groupKeyImportNode &&
                                    next.availableGroupChannel(next.groupKeyChannelIndex, next.groupKeyName) != null
                                ) importCurrentGroupKey(next)
                                if (next.phase == "VERIFIED" && (next.contactsComplete || next.channelsComplete)) processInbound()
                            },
                            onRawReceived = { frame, receivedAt, verificationId ->
                                if (positions.trySend(QueuedMeshCoreAdvert(frame, receivedAt, verificationId)).isFailure) {
                                    positionError = "MeshCore position queue is full; a report was lost."
                                    Log.e("EhnMeshCore", requireNotNull(positionError))
                                    stateFlow.update { it.copy(participantPositionError = positionError) }
                                }
                            },
                            repairJournal = PreferencesMeshCoreRepairJournal(this@MeshCoreService),
                            initialProfile = settings.meshCoreProfile,
                            initialProfileError = settings.meshCoreProfileError,
                            initialGroupIndex = settings.meshCoreGroupChannelIndex,
                            initialGroupName = settings.defaultGroup,
                            initialGroupKey = settings.meshCoreExpectedGroupKey,
                            initialGroupKeyError = settings.meshCoreExpectedGroupKeyError,
                            saveMessage = { frame, completed ->
                                val localNodeKey = stateFlow.value.nodePublicKey
                                saveScope.launch {
                                    val result = try {
                                        val event = decodeMeshCoreInbound(frame)
                                        val now = System.currentTimeMillis()
                                        val database = GatewayDatabase.get(this@MeshCoreService)
                                        val settings = StationSettingsStore(this@MeshCoreService).settings.first()
                                        database.withTransaction {
                                            val dao = database.gatewayDao()
                                            val log = MeshCoreRegistration(dao).record(event, localNodeKey, now)
                                            MeshCoreInbox(dao).stage(event, log, localNodeKey)
                                            MeshCoreGroupInbox(dao).stage(
                                                event, localNodeKey, settings.meshCoreGroupChannelIndex,
                                                settings.defaultGroup, now,
                                            )
                                        }
                                        Result.success(Unit)
                                    } catch (error: Exception) {
                                        Log.e("EhnMeshCore", "Could not save received MeshCore message", error)
                                        Result.failure(error)
                                    }
                                    completed(result)
                                    if (result.isSuccess) processInbound()
                                }
                            },
                        ).also { it.connect() }
                    }
                }
                if (settings.activeGateway == "MESHCORE") {
                    session?.updateProfile(settings.meshCoreProfile, settings.meshCoreProfileError)
                    settingsMutex.withLock {
                        updateGroupSettings(StationSettingsStore(this@MeshCoreService).settings.first())
                    }
                }

                if (settings.activeGateway == "MESHCORE" &&
                    phonePositionEnabled != settings.meshCorePhonePositionEnabled
                ) {
                    phonePositionEnabled = settings.meshCorePhonePositionEnabled
                    restartPhonePositionSync()
                }
                if (settings.activeGateway == "MESHCORE") {
                    val schedule = settings.meshCoreScheduledAdvertEnabled to settings.meshCoreAdvertIntervalMinutes
                    if (advertSchedule != schedule) {
                        advertSchedule = schedule
                        restartAdvertSchedule()
                    }
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(1_000)
                session?.tick()
            }
        }
    }

    private fun updateGroupSettings(settings: StationSettings) {
        session?.updateGroupSettings(
            settings.meshCoreGroupChannelIndex, settings.defaultGroup,
            settings.meshCoreExpectedGroupKey, settings.meshCoreExpectedGroupKeyError,
        )
    }

    private fun importCurrentGroupKey(snapshot: MeshCoreState) {
        if (!groupKeyImportRunning.compareAndSet(false, true)) return
        saveScope.launch {
            try {
                settingsMutex.withLock {
                    val store = StationSettingsStore(this@MeshCoreService)
                    val settings = store.settings.first()
                    val current = stateFlow.value
                    if (activeService !== this@MeshCoreService ||
                        !mayImportCurrentGroupKey(settings, current, snapshot.verificationId)
                    ) return@withLock
                    val key = requireNotNull(session).currentGroupKey(current.verificationId)
                    store.saveMeshCoreExpectedGroupKey(key, onlyIfMissing = true)
                    stateFlow.update { it.copy(groupKeyImportError = null) }
                    updateGroupSettings(store.settings.first())
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Log.e("EhnMeshCore", "Could not save the selected MeshCore group key")
                stateFlow.update { it.copy(groupKeyImportError = "Could not save the MeshCore group key; review Config.") }
            } finally {
                groupKeyImportRunning.set(false)
                processInbound()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(open), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        foregroundStarted = true
        if (phonePositionEnabled && phonePositionJob == null) restartPhonePositionSync()
        if (advertSchedule?.first == true && advertScheduleJob == null) restartAdvertSchedule()
        session?.connect()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        session?.close()
        session = null
        scope.cancel()
        positions.close()
        requestEvents.close()
        saveJob.complete()
        if (activeService === this) activeService = null
        super.onDestroy()
        stopped.complete(Unit)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun recordFirmware(state: MeshCoreState) {
        scope.launch {
            firmwareMutex.withLock {
                if (stateFlow.value.verificationId != state.verificationId) return@withLock
                val status = if (state.firmware.isBlank()) {
                    "Firmware version unavailable."
                } else {
                    try {
                        val previous = StationSettingsStore(this@MeshCoreService)
                            .recordMeshCoreFirmware(state.nodePublicKey, state.firmware)
                        when {
                            previous == null -> "Firmware recorded for this node."
                            previous == state.firmware -> "Firmware unchanged."
                            else -> "Firmware changed from $previous to ${state.firmware}."
                        }
                    } catch (error: java.io.IOException) {
                        Log.e("EhnMeshCore", "Could not save MeshCore firmware version", error)
                        "Could not save the firmware version: ${error.message}"
                    } catch (error: IllegalArgumentException) {
                        Log.e("EhnMeshCore", "Invalid MeshCore firmware record", error)
                        "Could not save the firmware version: ${error.message}"
                    }
                }
                stateFlow.update {
                    if (it.verificationId == state.verificationId) it.copy(firmwareStatus = status) else it
                }
            }
        }
    }

    private fun notification(open: PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ehn_app_icon)
        .setContentTitle("EHN MeshCore")
        .setContentText("USB connection and message receiving")
        .setContentIntent(open)
        .setOngoing(true)
        .build()

    private fun restartAdvertSchedule() {
        advertScheduleJob?.cancel()
        advertScheduleJob = null
        val schedule = advertSchedule ?: return
        if (!foregroundStarted) return
        if (!schedule.first) {
            stateFlow.update { it.copy(scheduledAdvertStatus = "Scheduled position reporting is off.") }
            return
        }
        if (schedule.second !in StationSettingsStore.SUPPORTED_INTERVALS) {
            stateFlow.update { it.copy(scheduledAdvertStatus = "Scheduled position reporting has an invalid interval.") }
            return
        }
        stateFlow.update { it.copy(scheduledAdvertStatus = "Scheduled position reporting will start after ${schedule.second} minutes.") }
        advertScheduleJob = scope.launch {
            runMeshCoreAdvertSchedule(schedule.second) {
                settingsMutex.withLock {
                    val store = StationSettingsStore(this@MeshCoreService)
                    val settings = store.settings.first()
                    val current = stateFlow.value
                    val block = meshCoreScheduledAdvertBlockReason(settings, current)
                    if (block != null || activeService !== this@MeshCoreService) {
                        stateFlow.update { it.copy(scheduledAdvertStatus = block ?: "MeshCore service is unavailable.") }
                        return@withLock
                    }
                    val result = submit(
                        MeshCoreTransmit.ZeroHopAdvert, current.verificationId, scheduledAdvert = true,
                        maySubmit = {
                            val latestSettings = store.settings.first()
                            activeService === this@MeshCoreService &&
                                meshCoreScheduledAdvertBlockReason(latestSettings, stateFlow.value) == null &&
                                latestSettings.meshCoreAdvertIntervalMinutes == schedule.second &&
                                stateFlow.value.verificationId == current.verificationId
                        },
                    )
                    stateFlow.update {
                        it.copy(scheduledAdvertStatus = result.fold(
                            { "Scheduled advert accepted by the node; RF reception is not confirmed." },
                            { error -> "Scheduled advert failed or is uncertain: ${error.message}" },
                        ))
                    }
                }
            }
        }
    }

    private fun restartPhonePositionSync() {
        phonePositionJob?.cancel()
        phonePositionJob = null
        if (!foregroundStarted) return
        if (!phonePositionEnabled) {
            stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is off; the node retains its last position.") }
            return
        }
        phonePositionJob = scope.launch {
            val provider = PhonePositionProvider(this@MeshCoreService)
            val store = StationSettingsStore(this@MeshCoreService)
            while (isActive) {
                val node = stateFlow.value
                val journal = store.meshCorePhonePositionJournal()
                val now = System.currentTimeMillis()
                when {
                    journal.third -> stateFlow.update {
                        it.copy(phonePositionStatus = "Phone GPS update needs review. Turn sync off and on to retry after five minutes.")
                    }
                    node.phase != "VERIFIED" -> stateFlow.update {
                        it.copy(phonePositionStatus = "Phone GPS sync is waiting for a verified MeshCore node.")
                    }
                    journal.first != null &&
                        (journal.first!! > now || now - journal.first!! < MESHCORE_PHONE_POSITION_INTERVAL_MS) ->
                        stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is waiting for the five-minute interval.") }
                    !provider.hasPermission() -> stateFlow.update {
                        it.copy(phonePositionStatus = "Phone GPS sync needs precise location permission in General Settings.")
                    }
                    else -> {
                        val position = PhonePositionStore.current(this@MeshCoreService)
                        if (position == null) {
                            stateFlow.update {
                                it.copy(phonePositionStatus = "Phone GPS sync is waiting for the shared phone position.")
                            }
                        } else {
                            val completion = CompletableDeferred<Result<Unit>>()
                            var attemptAt: Long? = null
                            var attemptNode = ""
                            settingsMutex.withLock {
                                val settings = store.settings.first()
                                val current = stateFlow.value
                                val currentSession = session
                                if (activeService !== this@MeshCoreService || settings.activeGateway != "MESHCORE" ||
                                    !settings.meshCorePhonePositionEnabled || current.phase != "VERIFIED" ||
                                    current.verificationId != node.verificationId || currentSession == null
                                ) {
                                    stateFlow.update { it.copy(phonePositionStatus = "Phone GPS sync is waiting for the current node.") }
                                } else if (!provider.hasPermission()) {
                                    stateFlow.update {
                                        it.copy(phonePositionStatus = "Phone GPS sync needs precise location permission in General Settings.")
                                    }
                                } else {
                                    val currentJournal = store.meshCorePhonePositionJournal()
                                    val attemptTime = System.currentTimeMillis()
                                    when (meshCorePhonePositionDecision(
                                        position, current.nodePublicKey, attemptTime,
                                        currentJournal.first, currentJournal.second, currentJournal.third,
                                    )) {
                                        MeshCorePhonePositionDecision.STALE -> stateFlow.update {
                                            it.copy(phonePositionStatus = "Phone GPS fix is invalid or older than two minutes.")
                                        }
                                        MeshCorePhonePositionDecision.WAITING -> stateFlow.update {
                                            it.copy(phonePositionStatus = "Phone GPS sync is waiting for the five-minute interval.")
                                        }
                                        MeshCorePhonePositionDecision.UNCHANGED -> stateFlow.update {
                                            it.copy(phonePositionStatus = "Phone GPS sync is waiting for 100 m of movement.")
                                        }
                                        MeshCorePhonePositionDecision.UNCERTAIN -> stateFlow.update {
                                            it.copy(phonePositionStatus = "Phone GPS update needs review. Turn sync off and on to retry after five minutes.")
                                        }
                                        MeshCorePhonePositionDecision.READY -> {
                                            store.beginMeshCorePhonePositionAttempt(attemptTime)
                                            val queued = currentSession.sendPhonePosition(position, current.verificationId) {
                                                completion.complete(it)
                                            }
                                            if (queued.isFailure) {
                                                store.cancelMeshCorePhonePositionAttempt(attemptTime, currentJournal.first)
                                                stateFlow.update {
                                                    it.copy(phonePositionStatus = "Phone GPS sync waiting: ${queued.exceptionOrNull()?.message}")
                                                }
                                            } else {
                                                attemptAt = attemptTime
                                                attemptNode = current.nodePublicKey
                                            }
                                        }
                                    }
                                }
                            }
                            val started = attemptAt
                            if (started != null) {
                                val result = withTimeoutOrNull(12_000L) { completion.await() }
                                if (result?.isSuccess == true) {
                                    settingsMutex.withLock {
                                        val completed = store.completeMeshCorePhonePositionAttempt(
                                            started, attemptNode, position.latitude, position.longitude,
                                        )
                                        if (completed && store.settings.first().meshCorePhonePositionEnabled) {
                                            stateFlow.update {
                                                it.copy(phonePositionStatus = "Phone GPS accepted by the node; no advert was sent.")
                                            }
                                        }
                                    }
                                } else {
                                    val detail = result?.exceptionOrNull()?.message ?: "Response timed out."
                                    settingsMutex.withLock {
                                        val currentJournal = store.meshCorePhonePositionJournal()
                                        if (currentJournal.first == started && currentJournal.third &&
                                            store.settings.first().meshCorePhonePositionEnabled
                                        ) {
                                            stateFlow.update {
                                                it.copy(phonePositionStatus = "Phone GPS update needs review: $detail Turn sync off and on to retry after five minutes.")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                delay(60_000L)
            }
        }
    }

    private fun processInbound() {
        saveScope.launch {
            registrationMutex.withLock {
                try {
                    val database = GatewayDatabase.get(this@MeshCoreService)
                    val relays = database.withTransaction {
                        val state = stateFlow.value
                        if (state.phase != "VERIFIED" || !state.contactsComplete) {
                            null
                        } else {
                            val inventoryCurrent = {
                                val current = stateFlow.value
                                current.phase == "VERIFIED" && current.contactsComplete &&
                                    current.verificationId == state.verificationId &&
                                    current.nodePublicKey == state.nodePublicKey && current.contacts === state.contacts
                            }
                            val dao = database.gatewayDao()
                            val now = System.currentTimeMillis()
                            MeshCoreRegistration(dao).resolvePending(state, now, inventoryCurrent)
                            MeshCoreInbox(dao).resolvePending(state, now, inventoryCurrent)
                        }
                    }
                    if (relays != null) {
                        registrationError = null
                        relays.forEach {
                            when (it) {
                                is MeshCoreSmsCandidate -> relayMeshCoreSms(it, database)
                                is MeshCoreDirectCandidate -> relayMeshCoreDirect(it, database)
                            }
                        }
                    }
                    processGroupInbound(database)
                } catch (_: MeshCoreInventoryChanged) {
                    // A later complete inventory will retry the saved requests.
                } catch (error: Exception) {
                    Log.e("EhnMeshCore", "Could not process MeshCore incoming messages", error)
                    registrationError = "Incoming message processing failed: ${error.message}"
                }
                stateFlow.update { it.copy(registrationError = registrationError) }
            }
        }
    }

    private suspend fun processGroupInbound(database: GatewayDatabase) {
        settingsMutex.withLock {
            val settings = StationSettingsStore(this).settings.first()
            val state = stateFlow.value
            if (activeService !== this || settings.activeGateway != "MESHCORE" ||
                state.phase != "VERIFIED" || !state.channelsComplete ||
                (state.groupKeyStatus == MeshCoreGroupKeyStatus.MISSING && groupKeyImportRunning.get())
            ) return@withLock
            val dao = database.gatewayDao()
            val messages = database.withTransaction {
                val resolved = MeshCoreGroupInbox(dao).resolve(
                    state, settings.meshCoreGroupChannelIndex, settings.defaultGroup, System.currentTimeMillis(),
                )
                val current = stateFlow.value
                if (current.phase != "VERIFIED" || !current.channelsComplete ||
                    current.verificationId != state.verificationId || current.nodePublicKey != state.nodePublicKey ||
                    current.channels !== state.channels
                ) throw MeshCoreInventoryChanged()
                resolved
            }
            for (message in messages) {
                val current = stateFlow.value
                if (current.phase != "VERIFIED" || !current.channelsComplete ||
                    current.verificationId != state.verificationId ||
                    current.nodePublicKey != state.nodePublicKey || current.channels !== state.channels
                ) {
                    dao.finishMeshCoreRelay(message.id, "RELAY_BLOCKED", System.currentTimeMillis())
                    continue
                }
                if (dao.claimPendingMeshCoreRelay(message.id, System.currentTimeMillis()) != 1) continue
                val outcome = GroupSmsFanout(dao) { number, text, group ->
                    if (!stateFlow.value.groupChannelMatchesSession(
                            settings.meshCoreGroupChannelIndex, settings.defaultGroup, state.verificationId,
                        )
                    ) Result.failure(IllegalStateException("MeshCore group channel is no longer verified."))
                    else SmsGateway(this).sendRelay(number, text, group)
                }.send(message.body, requireNotNull(message.groupKey))
                val detail = "Group relay: ${outcome.submitted} SMS submitted" +
                    if (outcome.failures.isEmpty()) "." else "; ${outcome.failures.joinToString("; ")}"
                dao.finishMeshCoreRelay(
                    message.id, if (outcome.failures.isEmpty()) "RELAY_GROUP_SUBMITTED" else "RELAY_UNCERTAIN",
                    System.currentTimeMillis(),
                )
                val now = System.currentTimeMillis()
                dao.insertMessage(Message(
                    id = newId("meshcore-group-relay-log"), conversationId = "log-meshcore",
                    direction = "INBOUND", sourceTransport = "MESHCORE", sourceAddress = message.sourceAddress,
                    destinationTransport = "SMS", destinationAddress = message.groupKey,
                    body = detail, state = "RELAY_STATUS", createdAt = now, updatedAt = now,
                ))
                SmsRuntime.update { it.copy(lastEvent = detail) }
            }
        }
    }

    private suspend fun relayMeshCoreSms(candidate: MeshCoreSmsCandidate, database: GatewayDatabase) {
        settingsMutex.withLock {
            val dao = database.gatewayDao()
            val started = try {
                if (activeService !== this ||
                    StationSettingsStore(this).settings.first().activeGateway != "MESHCORE"
                ) throw IllegalArgumentException("MeshCore gateway changed before relay.")
                database.withTransaction {
                    validateMeshCoreSmsRelay(dao, stateFlow.value, candidate)
                    dao.claimPendingMeshCoreRelay(candidate.messageId, System.currentTimeMillis()) == 1
                }
            } catch (error: IllegalArgumentException) {
                recordMeshCoreSmsResult(candidate, database, "RELAY_BLOCKED", "SMS relay blocked: ${error.message}")
                return@withLock
            }
            if (!started) return@withLock
            val outcome = SmsGateway(this).sendRelay(candidate.destinationNumber, candidate.text)
            val detail = outcome.fold(
                onSuccess = { "SMS submitted to Android; delivery is not confirmed." },
                onFailure = { "SMS submission is uncertain; inspect before retrying: ${it.message}" },
            )
            recordMeshCoreSmsResult(
                candidate, database, if (outcome.isSuccess) "RELAY_SMS_SUBMITTED" else "RELAY_UNCERTAIN", detail,
            )
        }
    }

    private suspend fun relayMeshCoreDirect(candidate: MeshCoreDirectCandidate, database: GatewayDatabase) {
        val relaySession = session
        val ready = relaySession != null && withTimeoutOrNull(30_000L) {
            while (activeService === this@MeshCoreService && session === relaySession &&
                stateFlow.value.phase == "VERIFIED" && stateFlow.value.verificationId == candidate.verificationId
            ) {
                if (relaySession.readyForTransmit(candidate.verificationId)) return@withTimeoutOrNull true
                delay(100L)
            }
            false
        } == true
        if (!ready) {
            recordMeshCoreDirectResult(
                candidate, database, "RELAY_BLOCKED",
                "Mesh relay blocked: node did not become ready; inspect before retrying.",
            )
            return
        }
        settingsMutex.withLock {
            val dao = database.gatewayDao()
            val started = try {
                if (activeService !== this ||
                    StationSettingsStore(this).settings.first().activeGateway != "MESHCORE"
                ) throw IllegalArgumentException("MeshCore gateway changed before relay.")
                database.withTransaction {
                    validateMeshCoreDirectRelay(dao, stateFlow.value, candidate)
                    dao.claimPendingMeshCoreRelay(candidate.messageId, System.currentTimeMillis()) == 1
                }
            } catch (error: IllegalArgumentException) {
                recordMeshCoreDirectResult(candidate, database, "RELAY_BLOCKED", "Mesh relay blocked: ${error.message}")
                return@withLock
            }
            if (!started) return@withLock
            val outcome = submit(candidate.request, candidate.verificationId, fromInbox = true) {
                validateMeshCoreDirectRelay(dao, stateFlow.value, candidate)
                true
            }
            val detail = outcome.fold(
                onSuccess = { "Mesh relay accepted by the local node; RF delivery is not confirmed." },
                onFailure = { "Mesh relay not confirmed; inspect before retrying: ${it.message}" },
            )
            recordMeshCoreDirectResult(
                candidate, database, if (outcome.isSuccess) "RELAY_ACCEPTED_LOCAL" else "RELAY_UNCERTAIN", detail,
            )
        }
    }

    private suspend fun recordMeshCoreDirectResult(
        candidate: MeshCoreDirectCandidate, database: GatewayDatabase, state: String, detail: String,
    ) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val dao = database.gatewayDao()
            if (dao.finishMeshCoreRelay(candidate.messageId, state, now) == 1) {
                dao.insertConversation(Conversation("log-meshcore", "MeshCore diagnostics", createdAt = now, updatedAt = now))
                dao.insertMessage(Message(
                    id = newId("meshcore-relay-log"), conversationId = "log-meshcore", direction = "INBOUND",
                    sourceTransport = "MESHCORE", sourceAddress = candidate.sourceKey,
                    destinationTransport = "MESHCORE", destinationAddress = candidate.request.publicKey,
                    body = detail, state = "RELAY_STATUS", createdAt = now, updatedAt = now,
                ))
            }
        }
    }

    private suspend fun recordMeshCoreSmsResult(
        candidate: MeshCoreSmsCandidate, database: GatewayDatabase, state: String, detail: String,
    ) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val dao = database.gatewayDao()
            if (dao.finishMeshCoreRelay(candidate.messageId, state, now) == 1) {
                dao.insertConversation(Conversation("log-meshcore", "MeshCore diagnostics", createdAt = now, updatedAt = now))
                dao.insertMessage(Message(
                    id = newId("meshcore-relay-log"), conversationId = "log-meshcore", direction = "INBOUND",
                    sourceTransport = "MESHCORE", sourceAddress = candidate.sourceKey,
                    destinationTransport = "SMS", destinationAddress = candidate.destinationNumber,
                    body = detail, state = "RELAY_STATUS", createdAt = now, updatedAt = now,
                ))
            }
        }
        SmsRuntime.update { it.copy(lastEvent = detail) }
    }

    private suspend fun submit(
        request: MeshCoreTransmit,
        verificationId: String,
        fromInbox: Boolean = false,
        smsSource: SmsSource? = null,
        groupKey: String = "&",
        scheduledAdvert: Boolean = false,
        maySubmit: suspend () -> Boolean = { true },
    ): Result<String> {
        val finished = CompletableDeferred<Result<String>>()
        saveScope.launch {
            try {
                val now = System.currentTimeMillis()
                val (conversation, message) = meshCoreOutboundRecord(request, fromInbox, now, groupKey, scheduledAdvert)
                val database = GatewayDatabase.get(this@MeshCoreService)
                database.withTransaction {
                    database.gatewayDao().insertConversation(conversation)
                    database.gatewayDao().insertMessage(message)
                }

                val completed = CompletableDeferred<Result<String>>()
                val started = if (request is MeshCoreTransmit.Direct) {
                    database.withTransaction {
                        try {
                            if (smsSource != null) {
                                validateSmsMeshRelaySource(
                                    database.gatewayDao().getContact(smsSource.id),
                                    smsSource.id, smsSource.address, smsSource.handle,
                                )
                            }
                            validateMeshCoreDirectoryContact(
                                database.gatewayDao().getContact(request.contactId), request,
                                database.gatewayDao().countMeshCoreContactsForKey(request.publicKey),
                            )
                            require(maySubmit()) { "Message is no longer eligible for submission." }
                            session?.transmit(request, verificationId) { completed.complete(it) }
                                ?: Result.failure(IllegalStateException("MeshCore service is not connected."))
                        } catch (error: IllegalArgumentException) {
                            Result.failure(error)
                        }
                    }
                } else {
                    try {
                        if (smsSource != null) {
                            validateSmsMeshRelaySource(
                                database.gatewayDao().getContact(smsSource.id),
                                smsSource.id, smsSource.address, smsSource.handle,
                            )
                        }
                        require(maySubmit()) { "Message is no longer eligible for submission." }
                        session?.transmit(request, verificationId) { completed.complete(it) }
                            ?: Result.failure(IllegalStateException("MeshCore service is not connected."))
                    } catch (error: IllegalArgumentException) {
                        Result.failure(error)
                    }
                }
                val outcome = started.exceptionOrNull()?.let { Result.failure<String>(it) } ?: completed.await()
                val error = outcome.exceptionOrNull()
                database.gatewayDao().updateMessage(message.copy(
                    state = when (error) {
                        null -> "ACCEPTED_LOCAL"
                        is MeshCoreTransmitUncertain -> "UNCERTAIN"
                        else -> "FAILED"
                    },
                    updatedAt = System.currentTimeMillis(),
                ))
                finished.complete(outcome)
            } catch (error: Exception) {
                Log.e("EhnMeshCore", "Could not record MeshCore transmission", error)
                finished.complete(Result.failure(IllegalStateException(
                    "MeshCore log error; transmission may be uncertain. Check the log before retrying.", error,
                )))
            }
        }.invokeOnCompletion { error ->
            if (error != null) {
                finished.complete(Result.failure(IllegalStateException("MeshCore service stopped before the request completed.", error)))
            }
        }
        return finished.await()
    }

    private suspend fun pollPositionIfDue() {
        val state = stateFlow.value
        val dao = GatewayDatabase.get(this).gatewayDao()
        val now = System.currentTimeMillis()
        val contactId = withContext(Dispatchers.IO) {
            nextMeshCorePollingContact(dao, state, now)
        }
        if (contactId != null) {
            requestPosition(contactId).onFailure {
                Log.w("EhnMeshCore", "Scheduled position request was not started: ${it.message}")
            }
        }
    }

    private suspend fun requestPosition(contactId: String): Result<String> = settingsMutex.withLock {
        val settings = StationSettingsStore(this).settings.first()
        val state = stateFlow.value
        if (activeService !== this || settings.activeGateway != "MESHCORE" ||
            state.phase != "VERIFIED" || !state.contactsComplete
        ) return@withLock Result.failure(IllegalStateException("Connect MeshCore and wait for the complete node inventory."))
        val database = GatewayDatabase.get(this)
        val dao = database.gatewayDao()
        val scheduledContact = dao.getContact(contactId)
        val key = scheduledContact?.meshCorePublicKey
            ?: return@withLock Result.failure(IllegalArgumentException("Select a MeshCore contact."))
        if (key == state.nodePublicKey || state.contacts.none { it.publicKey == key } ||
            state.contacts.count { it.publicKey.startsWith(key.take(12)) } != 1
        ) return@withLock Result.failure(IllegalStateException("The contact must uniquely match the node inventory."))
        val request = try {
            dao.beginMeshCorePositionRequest(contactId, key, System.currentTimeMillis(), scheduled = true)
        } catch (error: IllegalArgumentException) {
            return@withLock Result.failure(error)
        }
        val started = try {
            database.withTransaction {
                val contact = dao.getContact(contactId)
                require(contact != null && contact.transport == ContactTransport.MESHCORE &&
                    contact.meshCorePublicKey == key && contact.enabled && contact.gatewayEnabled &&
                    contact.verified && contact.reviewStatus == "APPROVED" && contact.positionEnabled &&
                    contact.meshCoreRequestsEnabled && contact.meshCoreRequestsEnabledAt == request.permissionAt &&
                    contact.meshCorePollingEnabled &&
                    contact.meshCorePollingIntervalMinutes == scheduledContact.meshCorePollingIntervalMinutes &&
                    dao.countMeshCoreContactsForKey(key) == 1
                ) { "Contact or position request permission changed." }
                val current = stateFlow.value
                require(activeService === this@MeshCoreService && current.verificationId == state.verificationId) {
                    "MeshCore connection changed."
                }
                session?.requestPosition(key, state.verificationId) { event ->
                    if (requestEvents.trySend(QueuedMeshCorePositionEvent(request, event)).isFailure) {
                        positionError = "MeshCore position request result could not be queued."
                        Log.e("EhnMeshCore", requireNotNull(positionError))
                        stateFlow.update { it.copy(participantPositionError = positionError) }
                    }
                } ?: Result.failure(IllegalStateException("MeshCore service is not connected."))
            }
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("EhnMeshCore", "Could not submit MeshCore position request", error)
            Result.failure(MeshCoreTransmitUncertain("Request outcome may be uncertain; check before retrying."))
        }
        val error = started.exceptionOrNull()
        if (error != null) {
            val status = error.message ?: "Position request failed."
            dao.failMeshCorePositionRequest(
                request, if (error is MeshCoreTransmitUncertain) "UNCERTAIN" else "NOT_SENT",
                status, System.currentTimeMillis(),
            )
            return@withLock Result.failure(error)
        }
        Result.success("Submitting position request.")
    }

    companion object {
        private const val CHANNEL_ID = "ehn_meshcore_connection"
        private const val NOTIFICATION_ID = 4103
        private val stateFlow = MutableStateFlow(MeshCoreState())
        private val settingsMutex = Mutex()
        val state: StateFlow<MeshCoreState> = stateFlow
        @Volatile private var activeService: MeshCoreService? = null

        fun start(context: Context) {
            context.startForegroundService(Intent(context, MeshCoreService::class.java))
        }

        internal suspend fun transmit(request: MeshCoreTransmit, verificationId: String): Result<String> {
            return settingsMutex.withLock {
                val service = activeService
                    ?: return@withLock Result.failure(IllegalStateException("MeshCore service is not running."))
                service.updateGroupSettings(StationSettingsStore(service).settings.first())
                service.submit(request, verificationId)
            }
        }

        internal suspend fun transmitFromInbox(
            request: MeshCoreTransmit,
            verificationId: String,
            defaultGroup: String,
        ): Result<String> {
            val service = activeService
                ?: return Result.failure(IllegalStateException("MeshCore service is not running."))
            if (request is MeshCoreTransmit.Direct) return service.submit(request, verificationId, fromInbox = true)
            if (request !is MeshCoreTransmit.Channel) {
                return Result.failure(IllegalArgumentException("Select a MeshCore contact or group."))
            }
            return settingsMutex.withLock {
                val settings = StationSettingsStore(service).settings.first()
                if (activeService !== service || settings.activeGateway != "MESHCORE" ||
                    settings.meshCoreGroupChannelIndex != request.index || settings.defaultGroup != defaultGroup ||
                    stateFlow.value.groupChannel(request.index, defaultGroup)?.name != request.name
                ) return@withLock Result.failure(IllegalStateException("MeshCore group settings changed; review again."))
                val group = defaultGroup.ifBlank { "&" }
                val smsText = formatManualGroupSms(request.text).getOrElse { return@withLock Result.failure(it) }
                val mesh = service.submit(request, verificationId, fromInbox = true, groupKey = group)
                if (stateFlow.value.groupChannel(request.index, defaultGroup)?.name != request.name) {
                    return@withLock Result.failure(IllegalStateException(
                        "MeshCore group channel is no longer verified; no SMS was submitted.",
                    ))
                }
                val sms = GroupSmsFanout(GatewayDatabase.get(service).gatewayDao()) { number, text, key ->
                    if (!stateFlow.value.groupChannelMatchesSession(request.index, defaultGroup, verificationId)) {
                        Result.failure(IllegalStateException("MeshCore group channel is no longer verified."))
                    } else SmsGateway(service).sendRelay(number, text, key)
                }.send(smsText, group)
                val failures = sms.failures.toMutableList()
                mesh.exceptionOrNull()?.let { failures.add("MeshCore: ${it.message}") }
                if (failures.isEmpty()) Result.success("MeshCore accepted locally; ${sms.submitted} SMS submitted.")
                else Result.failure(IllegalStateException(
                    "Group partially submitted (${sms.submitted} SMS): ${failures.joinToString("; ")}. Check before retrying.",
                ))
            }
        }

        internal suspend fun transmitProximityFromInbox(
            request: MeshCoreTransmit,
            verificationId: String,
            expectedSender: String,
            expectedGroup: String,
            maySubmit: suspend () -> Boolean,
        ): Result<String> {
            val service = activeService
                ?: return Result.failure(IllegalStateException("MeshCore service is not running."))
            return settingsMutex.withLock {
                val settings = StationSettingsStore(service).settings.first()
                if (activeService !== service || settings.activeGateway != "MESHCORE" ||
                    settings.gatewayEhnHandle != expectedSender
                ) return@withLock Result.failure(IllegalStateException("MeshCore sender or gateway changed."))
                if (request is MeshCoreTransmit.Channel &&
                    (settings.meshCoreGroupChannelIndex != request.index || settings.defaultGroup != expectedGroup ||
                        stateFlow.value.groupChannel(request.index, expectedGroup)?.name != request.name)
                ) return@withLock Result.failure(IllegalStateException("MeshCore group settings changed."))
                if (request !is MeshCoreTransmit.Direct && request !is MeshCoreTransmit.Channel) {
                    return@withLock Result.failure(IllegalArgumentException("Select a MeshCore contact or group."))
                }
                service.submit(
                    request, verificationId, fromInbox = true, groupKey = expectedGroup.ifBlank { "&" },
                    maySubmit = maySubmit,
                )
            }
        }

        internal suspend fun relaySmsDirect(
            sourceId: String,
            sourceAddress: String,
            sourceHandle: String,
            request: MeshCoreTransmit.Direct,
        ): Result<String> = settingsMutex.withLock {
            val service = activeService
                ?: return@withLock Result.failure(IllegalStateException("MeshCore service is not running."))
            if (StationSettingsStore(service).settings.first().activeGateway != "MESHCORE") {
                return@withLock Result.failure(IllegalStateException("Select the MeshCore gateway before relaying."))
            }
            val verificationId = stateFlow.value.verificationId
            service.submit(request, verificationId, smsSource = SmsSource(sourceId, sourceAddress, sourceHandle))
        }

        internal suspend fun relaySmsGroup(
            sourceId: String,
            sourceAddress: String,
            sourceHandle: String,
            channel: Int?,
            group: String,
            text: String,
        ): Result<String> = settingsMutex.withLock {
            val service = activeService
                ?: return@withLock Result.failure(IllegalStateException("MeshCore service is not running."))
            val settings = StationSettingsStore(service).settings.first()
            if (settings.activeGateway != "MESHCORE" || settings.meshCoreGroupChannelIndex != channel ||
                settings.defaultGroup != group || channel == null
            ) return@withLock Result.failure(IllegalStateException("Select the MeshCore group channel in Settings."))
            val state = stateFlow.value
            val selected = state.groupChannel(channel, group)
                ?: return@withLock Result.failure(IllegalStateException("MeshCore group channel is not available."))
            service.submit(
                MeshCoreTransmit.Channel(channel, selected.name, text), state.verificationId,
                smsSource = SmsSource(sourceId, sourceAddress, sourceHandle),
            )
        }

        suspend fun <T> withSettingsChange(update: suspend () -> T): T = settingsMutex.withLock {
            val result = update()
            activeService?.let { service ->
                service.updateGroupSettings(StationSettingsStore(service).settings.first())
            }
            result
        }

        suspend fun currentGroupKey(verificationId: String): String = settingsMutex.withLock {
            val service = checkNotNull(activeService) { "Connect the MeshCore node first." }
            val settings = StationSettingsStore(service).settings.first()
            val state = stateFlow.value
            require(state.groupKeyChannelIndex == settings.meshCoreGroupChannelIndex &&
                state.groupKeyName.equals(settings.defaultGroup, ignoreCase = true) &&
                state.availableGroupChannel(settings.meshCoreGroupChannelIndex, settings.defaultGroup) != null
            ) {
                "Connect MeshCore and select a private group channel in Settings."
            }
            checkNotNull(service.session) { "Connect the MeshCore node first." }
                .currentGroupKey(verificationId).keyBase64()
        }

        suspend fun saveGroupKey(context: Context, keyBase64: String) = settingsMutex.withLock {
            val service = checkNotNull(activeService) { "Connect the MeshCore node first." }
            val session = checkNotNull(service.session) { "Connect the MeshCore node first." }
            val settings = StationSettingsStore(context).settings.first()
            val state = stateFlow.value
            require(state.groupKeyChannelIndex == settings.meshCoreGroupChannelIndex &&
                state.groupKeyName.equals(settings.defaultGroup, ignoreCase = true)
            ) { "MeshCore group selection changed; review it again." }
            val channel = requireNotNull(state.availableGroupChannel(settings.meshCoreGroupChannelIndex, settings.defaultGroup)) {
                "Connect MeshCore and select a private group channel in Settings."
            }
            val key = MeshCoreExpectedGroupKey(state.nodePublicKey, channel.index, channel.name, keyBase64)
            require(stateFlow.value.verificationId == state.verificationId) { "MeshCore node changed; review again." }
            StationSettingsStore(context).saveMeshCoreExpectedGroupKey(key)
            stateFlow.update { it.copy(groupKeyImportError = null) }
            session.updateGroupSettings(channel.index, settings.defaultGroup, key, null)
        }

        suspend fun saveProfile(context: Context, profile: MeshCoreConfiguration) = settingsMutex.withLock {
            val service = checkNotNull(activeService) { "Connect the MeshCore node first." }
            val session = checkNotNull(service.session) { "Connect the MeshCore node first." }
            require(stateFlow.value.nodePublicKey == profile.nodePublicKey) { "MeshCore node changed; review again." }
            StationSettingsStore(context).saveMeshCoreProfile(profile)
            session.updateProfile(profile, null)
        }

        fun acknowledgeRepair(): Result<Unit> =
            activeService?.session?.acknowledgeRepair()
                ?: Result.failure(IllegalStateException("MeshCore service is not running."))

        suspend fun stop(context: Context) {
            val service = activeService
            context.stopService(Intent(context, MeshCoreService::class.java))
            if (service != null) withTimeout(10_000) { service.stopped.await() }
        }
    }
}
