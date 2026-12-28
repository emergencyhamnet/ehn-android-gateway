package org.emergencyham.androidgateway.usb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.emergencyham.androidgateway.MainActivity
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pAprsSession
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pRadioConfiguration
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pState
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pUsbProfile
import org.emergencyham.androidgateway.gateways.kv4p.GenericKissUsbSelection
import org.emergencyham.androidgateway.messaging.ProximitySubmission
import org.emergencyham.androidgateway.transport.usb.UsbSerialByteStreamTransport
import org.emergencyham.androidgateway.transport.usb.UsbSerialSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.emergencyham.androidgateway.position.PhonePositionStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

class Kv4pService : Service() {
    @Volatile private var session: Kv4pAprsSession? = null
    private val sessionLock = Any()
    private var reconfiguring = false
    private val stopped = CompletableDeferred<Unit>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialSettingsLoaded = AtomicBoolean(false)
    private var connectionConfig: Pair<Boolean, UsbSerialSettings>? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        scope.launch {
            StationSettingsStore(this@Kv4pService).settings.collectLatest {
                synchronized(sessionLock) {
                    if (reconfiguring) return@collectLatest
                    if (it.activeGateway != "APRS") {
                        session?.close()
                        stopSelf()
                        return@collectLatest
                    }
                    val generic = it.aprsDeviceMode == "GENERIC_KISS"
                    val serialSettings = if (generic) UsbSerialSettings(
                        baudRate = it.genericKissBaud,
                        portIndex = it.genericKissPort,
                        dataBits = it.genericKissDataBits,
                        stopBits = it.genericKissStopBits,
                        parity = it.genericKissParity,
                    ) else Kv4pUsbProfile.serialSettings
                    val desiredConfig = generic to serialSettings
                    if (connectionConfig != null && connectionConfig != desiredConfig) {
                        session?.setTransmitEnabled(false)
                        session?.close()
                        session = null
                        stateFlow.value = Kv4pState(
                            connection = "Selection required",
                            detail = "APRS device settings changed; reconnect the configured device.",
                        )
                        stopSelf()
                        return@collectLatest
                    }
                    val initial = initialSettingsLoaded.compareAndSet(false, true)
                    if (initial) {
                        val selector = if (generic) {
                            GenericKissUsbSelection.selectedDeviceSelector()
                        } else {
                            Kv4pUsbProfile.selector
                        }
                        if (selector == null) {
                            Log.w("EhnAprs", "Generic USB KISS device selection expired")
                            stateFlow.value = Kv4pState(
                                connection = "Selection required",
                                detail = "Select the connected generic USB KISS device in Settings.",
                            )
                            stopSelf()
                            return@collectLatest
                        }
                        val usbTransport = UsbSerialByteStreamTransport(
                            context = this@Kv4pService,
                            selector = selector,
                            settings = serialSettings,
                            onSelectedDeviceDetached = {
                                if (generic) GenericKissUsbSelection.clear()
                            },
                            reconnectAfterDetach = !generic,
                        )
                        session = Kv4pAprsSession(this@Kv4pService, usbTransport, generic) { state ->
                            stateFlow.value = state
                        }.also { session -> session.setAutoAckEnabled(true) }
                        connectionConfig = desiredConfig
                    }
                    session?.setStationAddress(it.stationAddress)
                    session?.setTransmitEnabled(it.aprsTransmitEnabled)
                    session?.setRadioConfiguration(
                        Kv4pRadioConfiguration(
                            txFrequencyMhz = it.radioTxFrequencyMhz,
                            rxFrequencyMhz = it.radioRxFrequencyMhz,
                            bandwidth = it.radioBandwidth,
                            ctcssTx = it.radioCtcssTx,
                            ctcssRx = it.radioCtcssRx,
                            squelch = it.radioSquelch,
                            highPower = it.radioHighPower,
                            rssiEnabled = it.radioRssiEnabled,
                            preFilter = it.radioPreFilter,
                            highPassFilter = it.radioHighPassFilter,
                            lowPassFilter = it.radioLowPassFilter,
                            txAllowed = it.radioTxAllowed,
                            statusReportsEnabled = it.radioStatusReportsEnabled,
                        ),
                    )
                    if (initial) {
                        session?.connect()
                    }
                }
                restartPositionScheduler(it)
            }
        }
        scope.launch {
            while (isActive) {
                refreshAprsTimeouts()
                delay(60_000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        when (intent?.action) {
            ACTION_CONNECT -> {
                synchronized(sessionLock) {
                    if (!reconfiguring && initialSettingsLoaded.get()) {
                        session?.connect()
                    }
                }
            }
            ACTION_STOP -> stopSelf()
        }
        return START_NOT_STICKY
    }

    fun refreshAprsTimeouts(now: Long = System.currentTimeMillis()) {
        scope.launch {
            val cutoff = now - 5 * 60_000L
            val dao = GatewayDatabase.get(this@Kv4pService).gatewayDao()
            dao.listTimedOutAprsOutbound(cutoff).forEach {
                dao.setMessageState(it.id, "NO_ACK", now)
            }
        }
    }

    override fun onDestroy() {
        synchronized(sessionLock) {
            reconfiguring = true
            session?.close()
            session = null
        }
        scope.cancel()
        if (activeServiceRef === this) activeServiceRef = null
        if (stateFlow.value.connection != "KV4P not connected" && stateFlow.value.connection != "Selection required") {
            stateFlow.value = Kv4pState(
                connection = "Disconnected",
                detail = "APRS service stopped. Connect the configured device.",
            )
        }
        super.onDestroy()
        stopped.complete(Unit)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("EHN APRS gateway")
            .setContentText("APRS connection active; screen may be locked")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "APRS radio connection",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Keeps the KV4P serial connection active"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private var schedulerGeneration = 0

    private fun restartPositionScheduler(
        settings: org.emergencyham.androidgateway.settings.StationSettings,
    ) {
        val generation = ++schedulerGeneration
        if (
            !settings.positionBeaconEnabled ||
            !settings.positionSharingConfirmed
        ) {
            return
        }
        scope.launch {
            while (isActive && generation == schedulerGeneration) {
                delay(settings.positionBeaconIntervalMinutes * 60_000L)
                val position = PhonePositionStore.current(this@Kv4pService)
                if (
                    position != null &&
                    position.ageMinutes() <= settings.stalePositionMinutes
                ) {
                    val result = session?.beaconPositionOnce(position)
                        ?: Result.failure(IllegalStateException("APRS service is unavailable."))
                    if (result.isFailure) {
                        Log.w(
                            "EhnPosition",
                            "Scheduled beacon skipped: ${result.exceptionOrNull()?.message}",
                        )
                    }
                } else {
                    Log.w("EhnPosition", "Scheduled beacon skipped: shared phone position is unavailable or stale.")
                }
            }
        }
    }

    companion object {
        const val ACTION_CONNECT = "org.emergencyham.androidgateway.CONNECT_KV4P"
        const val ACTION_STOP = "org.emergencyham.androidgateway.STOP_KV4P"
        private const val CHANNEL_ID = "ehn_kv4p_connection"
        private const val NOTIFICATION_ID = 4101

        private val stateFlow = MutableStateFlow(Kv4pState())
        val state: StateFlow<Kv4pState> = stateFlow

        fun start(context: Context) {
            val intent = Intent(context, Kv4pService::class.java).setAction(ACTION_CONNECT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }

        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, Kv4pService::class.java).setAction(ACTION_STOP),
            )
        }

        fun transmitOnce(
            addressee: String,
            text: String,
            groupKey: String? = null,
            groupDeliveryId: String? = null,
        ): Result<Unit> =
            activeServiceRef?.session?.transmitOnce(
                addressee, text, "", groupKey, groupDeliveryId,
            )
                ?: Result.failure(IllegalStateException("APRS service is unavailable."))

        fun messageTransmitBlockReason(): String? {
            val session = activeServiceRef?.session ?: return "APRS service is unavailable."
            return session.messageTransmitBlockReason()
        }

        internal suspend fun transmitProximity(
            action: ProximityAction, delivery: ProximityDelivery, text: String, mayWrite: suspend () -> Boolean,
        ): ProximitySubmission =
            activeServiceRef?.session?.transmitProximity(action, delivery, text, mayWrite)
                ?: ProximitySubmission.Retryable("APRS service is unavailable.")

        fun setAutoAckEnabled(enabled: Boolean) {
            activeServiceRef?.session?.setAutoAckEnabled(enabled)
        }

        fun setTransmitEnabled(enabled: Boolean) {
            activeServiceRef?.session?.setTransmitEnabled(enabled)
        }

        suspend fun stopForReconfiguration(context: Context) {
            val service = activeServiceRef ?: run {
                context.stopService(Intent(context, Kv4pService::class.java))
                return
            }
            synchronized(service.sessionLock) {
                service.reconfiguring = true
                service.session?.setTransmitEnabled(false)
                service.session?.close()
                service.session = null
            }
            context.stopService(Intent(context, Kv4pService::class.java))
            withTimeout(10_000) { service.stopped.await() }
        }

        fun beaconPositionOnce(
            position: org.emergencyham.androidgateway.position.PhonePosition,
        ): Result<Unit> =
            activeServiceRef?.session?.beaconPositionOnce(position)
                ?: Result.failure(IllegalStateException("APRS service is unavailable."))

        @Volatile private var activeServiceRef: Kv4pService? = null
    }

    init {
        activeServiceRef = this
    }
}

