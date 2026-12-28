package org.emergencyham.androidgateway

import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialProber
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pState
import org.emergencyham.androidgateway.data.GatewayDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.TimeoutCancellationException
import org.emergencyham.androidgateway.usb.Kv4pService
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticService
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticState
import org.emergencyham.androidgateway.gateways.meshtastic.meshNodeId
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticUsbProfile
import org.emergencyham.androidgateway.gateways.meshtastic.IntendedMeshtasticConfiguration
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreService
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreState
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreUsbProfile
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreTransmit
import org.emergencyham.androidgateway.gateways.meshcore.isEligibleMeshCoreDirect
import org.emergencyham.androidgateway.gateways.meshcore.meshCoreText
import org.emergencyham.androidgateway.gateways.meshcore.prepareMeshCoreInboxSend
import org.emergencyham.androidgateway.gateways.meshcore.availableGroupChannel
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pUsbProfile
import org.emergencyham.androidgateway.gateways.kv4p.GenericKissUsbSelection
import org.emergencyham.androidgateway.transport.usb.UsbSerialSettings
import org.emergencyham.androidgateway.transport.usb.UsbSerialPermissionGate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ParticipantPosition
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.isVisibleForGateway
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.data.transportAddress
import org.emergencyham.androidgateway.data.withTransportEndpoint
import org.emergencyham.androidgateway.data.validateSingleTransport
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.aprs.normalizeAprsAddress
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.messaging.MessageComposer
import org.emergencyham.androidgateway.messaging.DestinationResolution
import org.emergencyham.androidgateway.messaging.RouteResolution
import org.emergencyham.androidgateway.messaging.MeshInboxSend
import org.emergencyham.androidgateway.data.GroupDelivery
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.messaging.parseEhnMessage
import org.emergencyham.androidgateway.messaging.formatManualGroupSms
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import org.emergencyham.androidgateway.position.PhonePositionProvider
import org.emergencyham.androidgateway.position.PhonePositionService
import org.emergencyham.androidgateway.position.PhonePositionStore
import org.emergencyham.androidgateway.position.phonePositionNeeded
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pRadioState
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pRadioConfiguration
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pRadioReadiness
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.logs.TransportLogExporter
import org.emergencyham.androidgateway.logs.DailyLogWorker
import org.emergencyham.androidgateway.sms.SmsGateway
import org.emergencyham.androidgateway.sms.SmsRuntime

class MainActivity : ComponentActivity() {
    private var usbPermissionGate: UsbSerialPermissionGate? = null
    private val gatewayReconfigurationInProgress = AtomicBoolean(false)
    private val gatewayStartMutex = Mutex()
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startGateway()
    }
    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            refreshPhonePosition()
            lifecycleScope.launch { startPhonePositionIfNeeded() }
        } else {
            PhonePositionStore.permissionMissing()
        }
    }
    private val smsPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        SmsRuntime.update {
            it.copy(
                receiveEnabled = permissions[Manifest.permission.RECEIVE_SMS] == true,
                sendEnabled = permissions[Manifest.permission.SEND_SMS] == true,
                lastEvent = "SMS permissions updated",
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                combine(
                    StationSettingsStore(this@MainActivity).settings,
                    GatewayDatabase.get(this@MainActivity).gatewayDao().observePhonePositionNeeded(),
                    ::phonePositionNeeded,
                ).distinctUntilChanged().collect { needed ->
                    if (needed) startPhonePositionMonitoring()
                    else if (!PhonePositionProvider(this@MainActivity).hasPermission()) PhonePositionStore.permissionMissing()
                }
            }
        }
        usbPermissionGate = UsbSerialPermissionGate(this) { result ->
            result.fold(
                onSuccess = { startGateway() },
                onFailure = ::showConnectionError,
            )
        }
        SmsRuntime.update {
            it.copy(
                receiveEnabled = checkSelfPermission(Manifest.permission.RECEIVE_SMS) ==
                    PackageManager.PERMISSION_GRANTED,
                sendEnabled = checkSelfPermission(Manifest.permission.SEND_SMS) ==
                    PackageManager.PERMISSION_GRANTED,
                lastEvent = if (
                    checkSelfPermission(Manifest.permission.RECEIVE_SMS) ==
                    PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(Manifest.permission.SEND_SMS) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    "SMS permissions enabled"
                } else {
                    "Complete one-time SMS setup in Settings"
                },
            )
        }
        setContent {
            val settingsStore = remember { StationSettingsStore(this) }
            LaunchedEffect(Unit) {
                startGateway()
            }
            val stationSettings by settingsStore.settings
                .collectAsState(initial = StationSettings())
            val phonePosition by PhonePositionStore.state.collectAsState()
            val usbState by Kv4pService.state.collectAsState()
            val meshState by MeshtasticService.state.collectAsState()
            val meshCoreState by MeshCoreService.state.collectAsState()
            val messages by remember { GatewayDatabase.get(this).gatewayDao().observeRecentMessages() }
                .collectAsState(initial = emptyList())
            val contacts by remember { GatewayDatabase.get(this).gatewayDao().observeContacts() }
                .collectAsState(initial = emptyList())
            val groupDeliveries by remember {
                GatewayDatabase.get(this).gatewayDao().observeGroupDeliveries()
            }.collectAsState(initial = emptyList())
            val smsState by SmsRuntime.state.collectAsState()
            val smsLog by remember {
                GatewayDatabase.get(this).gatewayDao().observeTransportMessages("SMS")
            }.collectAsState(initial = emptyList())
            val aprsLog by remember {
                GatewayDatabase.get(this).gatewayDao().observeTransportMessages("APRS")
            }.collectAsState(initial = emptyList())
            val meshLog by remember {
                GatewayDatabase.get(this).gatewayDao().observeTransportMessages("MESHTASTIC")
            }.collectAsState(initial = emptyList())
            val meshCoreLog by remember {
                GatewayDatabase.get(this).gatewayDao().observeTransportMessages("MESHCORE")
            }.collectAsState(initial = emptyList())
            val meshCoreChannelLog by remember {
                GatewayDatabase.get(this).gatewayDao().observeMeshCoreChannelMessages()
            }.collectAsState(initial = emptyList())
            val meshChannelLog by remember {
                GatewayDatabase.get(this).gatewayDao().observeMeshtasticChannelMessages()
            }.collectAsState(initial = emptyList())
            EhnGatewayApp(
                usbState = usbState,
                meshState = meshState,
                meshCoreState = meshCoreState,
                meshCoreLog = meshCoreLog,
                meshCoreChannelLog = meshCoreChannelLog,
                meshLog = meshLog,
                meshChannelLog = meshChannelLog,
                messages = messages,
                contacts = contacts,
                groupDeliveries = groupDeliveries,
                resolveDestination = { recipient ->
                    MessageComposer(
                        GatewayDatabase.get(this@MainActivity).gatewayDao(),
                    ).resolve(recipient)
                },
                onSaveContact = { contact ->
                    require(contact.ehnHandle.matches(Regex("^[a-z0-9_.-]+$"))) {
                        "EHN identity contains invalid characters."
                    }
                    contact.validateSingleTransport()
                    require(
                        GatewayDatabase.get(this@MainActivity)
                            .gatewayDao()
                            .findContactsByRawHandle(contact.ehnHandle)
                            .isEmpty()
                    ) { "EHN identity @${contact.ehnHandle} already exists." }
                    GatewayDatabase.get(this@MainActivity).gatewayDao().insertContact(contact)
                },
                onUpdateContact = { contact ->
                    val dao = GatewayDatabase.get(this@MainActivity).gatewayDao()
                    require(contact.ehnHandle.matches(Regex("^[a-z0-9_.-]+$"))) {
                        "EHN identity contains invalid characters."
                    }
                    require(
                        dao.findContactsByRawHandle(contact.ehnHandle)
                            .none { it.id != contact.id }
                    ) { "EHN identity @${contact.ehnHandle} already exists." }
                    contact.validateSingleTransport()
                    dao.updateContactWithPositionPolicy(contact)
                },
                onDeleteContact = { contact ->
                    GatewayDatabase.get(this@MainActivity).gatewayDao().deleteContact(contact)
                },
                activeGateway = stationSettings.activeGateway,
                onResolveRoute = { recipient ->
                    MessageComposer(
                        GatewayDatabase.get(this@MainActivity).gatewayDao(),
                    ).resolveRoute(recipient, stationSettings.activeGateway)
                },
                onResolveGroup = { token ->
                    MessageComposer(
                        GatewayDatabase.get(this@MainActivity).gatewayDao(),
                    ).resolveGroupRoutes(token, stationSettings.activeGateway)
                },
                onResolveMeshSend = { recipient, text ->
                    if (meshState.phase != "READY" || meshState.logError != null) {
                        Result.failure(IllegalStateException("Meshtastic must be READY with a healthy log before sending."))
                    } else {
                        MessageComposer(GatewayDatabase.get(this@MainActivity).gatewayDao())
                            .resolveMeshInboxSend(
                                recipient, text, stationSettings.meshtasticGroupChannelIndex,
                                stationSettings.defaultGroup,
                                meshState.channels.singleOrNull { it.role == "PRIMARY" }?.index,
                                meshState.channels.map { it.index },
                                meshState.localNodeNumber?.let(::meshNodeId),
                            )
                    }
                },
                onSendMeshInbox = { send ->
                    when (send) {
                        is MeshInboxSend.Direct -> MeshtasticService.transmitDirect(
                            send.contact.id, requireNotNull(send.contact.meshtasticNodeId),
                            send.channel, send.text,
                        )
                        is MeshInboxSend.Group -> {
                            val formatted = formatManualGroupSms(send.text)
                            if (formatted.isFailure) {
                                Result.failure(requireNotNull(formatted.exceptionOrNull()))
                            } else {
                                val mesh = MeshtasticService.transmitChannel(send.channel, send.text)
                                val sms = withContext(Dispatchers.IO) {
                                    org.emergencyham.androidgateway.sms.GroupSmsFanout(
                                        GatewayDatabase.get(this@MainActivity).gatewayDao(),
                                    ) { number, text, group ->
                                        SmsGateway(this@MainActivity).sendRelay(number, text, group)
                                    }.send(formatted.getOrThrow(), stationSettings.defaultGroup.ifBlank { "&" })
                                }
                                val failures = sms.failures.toMutableList()
                                mesh.exceptionOrNull()?.let { failures.add("Meshtastic: ${it.message}") }
                                if (failures.isEmpty()) Result.success(Unit) else Result.failure(
                                    IllegalStateException(
                                        "Group partly submitted (${sms.submitted} SMS); " +
                                            "${failures.joinToString("; ")}. Check results before retrying.",
                                    ),
                                )
                            }
                        }
                    }
                },
                onResolveMeshCoreSend = { recipient, text, state ->
                    prepareMeshCoreInboxSend(
                        GatewayDatabase.get(this@MainActivity).gatewayDao(), state, recipient, text,
                        stationSettings.meshCoreGroupChannelIndex, stationSettings.defaultGroup,
                    )
                },
                onSendMeshCoreInbox = { request, verificationId ->
                    MeshCoreService.transmitFromInbox(request, verificationId, stationSettings.defaultGroup)
                },
                onSendRouted = { route, text, groupKey, groupDeliveryId ->
                    when (route.route) {
                        "SMS" -> {
                            val smsText = if (groupKey != null) formatManualGroupSms(text) else Result.success(text)
                            smsText.fold(
                                onSuccess = { SmsGateway(this@MainActivity).send(route.endpointAddress, it, groupKey, groupDeliveryId) },
                                onFailure = { Result.failure(it) },
                            )
                        }
                        "APRS" -> Kv4pService.transmitOnce(
                            route.endpointAddress, text, groupKey, groupDeliveryId,
                        )
                        else -> Result.failure(
                            IllegalStateException("${route.route} gateway is not implemented yet."),
                        )
                    }
                },
                onCreateGroupDelivery = { groupKey, body, recipients ->
                    val now = System.currentTimeMillis()
                    val delivery = GroupDelivery(
                        id = newId("group-delivery"),
                        groupKey = groupKey,
                        body = body,
                        recipientCount = recipients,
                        createdAt = now,
                        updatedAt = now,
                    )
                    GatewayDatabase.get(this@MainActivity).gatewayDao()
                        .insertGroupDelivery(delivery)
                    delivery.id
                },
                stationAddress = stationSettings.stationAddress,
                stationSettings = stationSettings,
                onSaveSettings = { address, group, beacon, interval, stale, confirmed,
                    smsLogEnabled, gatewayLogEnabled, dailyLogExportEnabled, logRetentionDays,
                    activeGateway, meshGroupChannel, gatewayEhnHandle, meshCoreGroupChannel ->
                    MeshCoreService.withSettingsChange {
                        MeshtasticService.withSettingsChange {
                            if (activeGateway == "MESHCORE" && meshCoreGroupChannel != null &&
                                (meshCoreGroupChannel != stationSettings.meshCoreGroupChannelIndex ||
                                    !group.equals(stationSettings.defaultGroup, ignoreCase = true))
                            ) {
                                require(MeshCoreService.state.value.availableGroupChannel(meshCoreGroupChannel, group) != null) {
                                    "MeshCore group channel changed; reconnect and select it again."
                                }
                            }
                            settingsStore.save(
                                address,
                                group,
                                beacon,
                                interval,
                                stale,
                                confirmed,
                                activeGateway,
                                smsLogEnabled,
                                gatewayLogEnabled,
                                dailyLogExportEnabled,
                                logRetentionDays,
                                meshtasticGroupChannelIndex = meshGroupChannel,
                                gatewayEhnHandle = gatewayEhnHandle,
                                meshCoreGroupChannelIndex = meshCoreGroupChannel,
                            )
                        }
                    }
                    DailyLogWorker.configure(
                        this@MainActivity,
                        true,
                    )
                    startGateway()
                },
                onAprsTransmitEnabledChange = { enabled ->
                    settingsStore.setAprsTransmitEnabled(enabled)
                    Kv4pService.setTransmitEnabled(enabled)
                },
                onSaveAprsDevice = { mode, device, serial ->
                    if (mode == "GENERIC_KISS") {
                        requireNotNull(device) { "Select a connected USB serial device." }
                        val manager = getSystemService(UsbManager::class.java)
                        require(manager.deviceList.values.any { it.deviceId == device.deviceId && it.deviceName == device.deviceName }) {
                            "Selected USB device is no longer connected; refresh and select it again."
                        }
                        require(UsbSerialProber.getDefaultProber().probeDevice(device) != null) {
                            "This USB device has no supported serial driver."
                        }
                    }
                    StationSettingsStore.validateAprsDevice(
                        mode, serial.baudRate, serial.portIndex, serial.dataBits,
                        serial.stopBits, serial.parity,
                    )
                    check(gatewayReconfigurationInProgress.compareAndSet(false, true)) {
                        "APRS device configuration is already being saved."
                    }
                    try {
                        Kv4pService.stopForReconfiguration(this@MainActivity)
                        settingsStore.saveAprsDevice(
                            mode, serial.baudRate, serial.portIndex, serial.dataBits,
                            serial.stopBits, serial.parity,
                        )
                        if (mode == "GENERIC_KISS") GenericKissUsbSelection.select(this@MainActivity, requireNotNull(device))
                        else GenericKissUsbSelection.clear()
                    } finally {
                        gatewayReconfigurationInProgress.set(false)
                    }
                    if (settingsStore.settings.first().activeGateway == "APRS") startGateway()
                },
                onSaveMeshtasticUsb = { device ->
                    validateMeshUsbDevice(device)
                    check(gatewayReconfigurationInProgress.compareAndSet(false, true)) {
                        "Gateway device configuration is already being saved."
                    }
                    try {
                        MeshtasticService.stopForUsbSelection(this@MainActivity)
                        settingsStore.saveMeshtasticUsbDevice(device.vendorId, device.productId)
                    } finally {
                        gatewayReconfigurationInProgress.set(false)
                    }
                    if (settingsStore.settings.first().activeGateway == "MESHTASTIC") startGateway()
                },
                onSaveMeshCoreUsb = { device ->
                    validateMeshUsbDevice(device)
                    check(gatewayReconfigurationInProgress.compareAndSet(false, true)) {
                        "Gateway device configuration is already being saved."
                    }
                    try {
                        MeshCoreService.stop(this@MainActivity)
                        settingsStore.saveMeshCoreUsbDevice(device.vendorId, device.productId)
                    } finally {
                        gatewayReconfigurationInProgress.set(false)
                    }
                    if (settingsStore.settings.first().activeGateway == "MESHCORE") startGateway()
                },
                onSaveRadioConfiguration = { configuration ->
                    settingsStore.saveRadioConfiguration(
                        configuration.txFrequencyMhz,
                        configuration.rxFrequencyMhz,
                        configuration.bandwidth,
                        configuration.ctcssTx,
                        configuration.ctcssRx,
                        configuration.squelch,
                        configuration.highPower,
                        configuration.txAllowed,
                    )
                },
                onSaveMeshtasticProfile = { profile ->
                    MeshtasticService.withSettingsChange { settingsStore.saveMeshtasticProfile(profile) }
                },
                onConnect = ::startGateway,
                onTransmit = { address, text, confirmed ->
                    if (!confirmed) {
                        Result.failure(IllegalStateException("Operator confirmation is required."))
                    } else {
                        Kv4pService.transmitOnce(address, text)
                    }
                },
                onAutoAckChange = Kv4pService::setAutoAckEnabled,
                smsState = smsState,
                onRequestSmsPermissions = {
                    smsPermissions.launch(
                        arrayOf(
                            Manifest.permission.RECEIVE_SMS,
                            Manifest.permission.SEND_SMS,
                        ),
                    )
                },
                onSendSms = { number, text ->
                    SmsGateway(this).send(number, text)
                },
                onOpenNotificationAccess = {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onExportLog = { transport ->
                    TransportLogExporter(this@MainActivity)
                        .export(transport, System.currentTimeMillis() - 86_400_000L)
                },
                smsLog = smsLog,
                aprsLog = aprsLog,
                latestPosition = phonePosition.position,
                positionStatus = phonePosition.status + if (phonePosition.monitoring) {
                    " Automatic phone position updates are active."
                } else {
                    " Automatic phone position updates are off."
                },
                positionRefreshing = phonePosition.refreshing,
                onRefreshPosition = ::refreshPhonePosition,
                onBeaconPosition = { position ->
                    if (!stationSettings.positionSharingConfirmed) {
                        Result.failure(
                            IllegalStateException("Confirm position sharing in Settings first."),
                        )
                    } else if (position.ageMinutes() > stationSettings.stalePositionMinutes) {
                        Result.failure(IllegalStateException("The saved GPS fix is too old."))
                    } else {
                        Kv4pService.beaconPositionOnce(position)
                    }
                },
            )
        }
    }

    private fun refreshPhonePosition() {
        if (PhonePositionStore.state.value.refreshing) return
        if (!PhonePositionProvider(this).hasPermission()) {
            PhonePositionStore.permissionMissing()
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        lifecycleScope.launch {
            PhonePositionStore.refresh(this@MainActivity)
        }
    }

    private suspend fun startPhonePositionIfNeeded() {
        val settings = StationSettingsStore(this).settings.first()
        val ruleEnabled = GatewayDatabase.get(this).gatewayDao().observePhonePositionNeeded().first()
        if (phonePositionNeeded(settings, ruleEnabled)) startPhonePositionMonitoring()
    }

    private fun startPhonePositionMonitoring() {
        if (!PhonePositionProvider(this).hasPermission()) {
            PhonePositionStore.permissionMissing()
            return
        }
        try {
            PhonePositionService.start(this)
        } catch (error: IllegalStateException) {
            PhonePositionStore.reportError("Open the app to resume phone position: ${error.message}")
        } catch (error: SecurityException) {
            PhonePositionStore.reportError("Cannot start phone position: ${error.message}")
        }
    }

    private fun validateMeshUsbDevice(device: UsbDevice) {
        val candidates = getSystemService(UsbManager::class.java).deviceList.values.filter {
            it.vendorId == device.vendorId && it.productId == device.productId
        }
        require(candidates.any { it.deviceId == device.deviceId && it.deviceName == device.deviceName }) {
            "Selected USB device is no longer connected; refresh and select it again."
        }
        require(candidates.size == 1) {
            "Multiple devices share these USB IDs. Disconnect the others before selecting this device."
        }
        require(UsbSerialProber.getDefaultProber().probeDevice(device) != null) {
            "This USB device has no supported serial driver."
        }
    }

    private fun startGateway() {
        if (gatewayReconfigurationInProgress.get()) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        lifecycleScope.launch {
            try {
                connectSelectedGateway()
            } catch (error: TimeoutCancellationException) {
                showConnectionError(IllegalStateException("Previous gateway did not stop; connection cancelled.", error))
            }
        }
    }

    private suspend fun connectSelectedGateway() {
        gatewayStartMutex.withLock {
            val settings = StationSettingsStore(this@MainActivity).settings.first()
            if (gatewayReconfigurationInProgress.get()) return@withLock
            val gateway = settings.activeGateway
            val selector = when (gateway) {
                "APRS" -> {
                    MeshCoreService.stop(this@MainActivity)
                    MeshtasticService.stopForUsbSelection(this@MainActivity)
                    if (settings.aprsDeviceMode == "GENERIC_KISS") {
                        if (!GenericKissUsbSelection.hasSelection()) {
                            showConnectionError(IllegalStateException("Select the connected generic USB KISS device in Settings."))
                            return@withLock
                        }
                        GenericKissUsbSelection.selector
                    } else Kv4pUsbProfile.selector
                }
                "MESHTASTIC" -> {
                    MeshCoreService.stop(this@MainActivity)
                    Kv4pService.stopForReconfiguration(this@MainActivity)
                    val vendor = settings.meshtasticUsbVendorId
                    val product = settings.meshtasticUsbProductId
                    if (vendor == null || product == null) {
                        showConnectionError(IllegalStateException("Select the Meshtastic USB device in Settings."))
                        return@withLock
                    }
                    MeshtasticUsbProfile.selector(vendor, product)
                }
                "MESHCORE" -> {
                    MeshtasticService.stopForUsbSelection(this@MainActivity)
                    Kv4pService.stopForReconfiguration(this@MainActivity)
                    val vendor = settings.meshCoreUsbVendorId
                    val product = settings.meshCoreUsbProductId
                    if (vendor == null || product == null) {
                        showConnectionError(IllegalStateException("Select the MeshCore USB device in Settings."))
                        return@withLock
                    }
                    MeshCoreUsbProfile.selector(vendor, product)
                }
                else -> {
                    MeshCoreService.stop(this@MainActivity)
                    Kv4pService.stopForReconfiguration(this@MainActivity)
                    MeshtasticService.stopForUsbSelection(this@MainActivity)
                    return@withLock
                }
            }
            if (gatewayReconfigurationInProgress.get() ||
                StationSettingsStore(this@MainActivity).settings.first().activeGateway != gateway
            ) return@withLock
            usbPermissionGate?.request(selector)?.fold(
                onSuccess = { authorized ->
                    if (authorized) {
                        when (gateway) {
                            "APRS" -> Kv4pService.start(this@MainActivity)
                            "MESHTASTIC" -> MeshtasticService.start(this@MainActivity)
                            "MESHCORE" -> MeshCoreService.start(this@MainActivity)
                        }
                    }
                },
                onFailure = ::showConnectionError,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            startGateway()
        }
    }

    override fun onDestroy() {
        usbPermissionGate?.close()
        usbPermissionGate = null
        super.onDestroy()
    }

    private fun showConnectionError(error: Throwable) {
        android.util.Log.w("EhnGateway", "Gateway connection blocked", error)
        android.widget.Toast.makeText(this, error.message, android.widget.Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun EhnGatewayApp(
    usbState: Kv4pState,
    meshState: MeshtasticState,
    meshCoreState: MeshCoreState,
    meshCoreLog: List<Message>,
    meshCoreChannelLog: List<Message>,
    meshLog: List<Message>,
    meshChannelLog: List<Message>,
    messages: List<Message>,
    contacts: List<Contact>,
    groupDeliveries: List<GroupDelivery>,
    resolveDestination: suspend (String) -> DestinationResolution,
    stationAddress: String,
    stationSettings: StationSettings,
    onSaveSettings: suspend (String, String, Boolean, Int, Int, Boolean, Boolean, Boolean, Boolean, Int, String, Int, String, Int?) -> Unit,
    onAprsTransmitEnabledChange: suspend (Boolean) -> Unit,
    onSaveAprsDevice: suspend (String, UsbDevice?, UsbSerialSettings) -> Unit,
    onSaveMeshtasticUsb: suspend (UsbDevice) -> Unit,
    onSaveMeshCoreUsb: suspend (UsbDevice) -> Unit,
    onSaveRadioConfiguration: suspend (Kv4pRadioConfiguration) -> Unit,
    onSaveMeshtasticProfile: suspend (IntendedMeshtasticConfiguration) -> Unit,
    onConnect: () -> Unit,
    onTransmit: (String, String, Boolean) -> Result<Unit>,
    onAutoAckChange: (Boolean) -> Unit,
    onSaveContact: suspend (Contact) -> Unit,
    onUpdateContact: suspend (Contact) -> Unit,
    onDeleteContact: suspend (Contact) -> Unit,
    activeGateway: String,
    smsState: org.emergencyham.androidgateway.sms.SmsState,
    onRequestSmsPermissions: () -> Unit,
    onSendSms: (String, String) -> Result<Unit>,
    onOpenNotificationAccess: () -> Unit,
    smsLog: List<Message>,
    latestPosition: PhonePosition?,
    positionStatus: String,
    positionRefreshing: Boolean,
    onRefreshPosition: () -> Unit,
    onBeaconPosition: (PhonePosition) -> Result<Unit>,
    aprsLog: List<Message>,
    onExportLog: suspend (String) -> String,
    onResolveRoute: suspend (String) -> Result<org.emergencyham.androidgateway.messaging.RouteResolution>,
    onResolveGroup: suspend (String) -> Result<List<org.emergencyham.androidgateway.messaging.RouteResolution>>,
    onResolveMeshSend: suspend (String, String) -> Result<MeshInboxSend>,
    onSendMeshInbox: suspend (MeshInboxSend) -> Result<Unit>,
    onResolveMeshCoreSend: suspend (String, String, MeshCoreState) -> Result<MeshCoreTransmit>,
    onSendMeshCoreInbox: suspend (MeshCoreTransmit, String) -> Result<String>,
    onSendRouted: (RouteResolution, String, String?, String?) -> Result<Unit>,
    onCreateGroupDelivery: suspend (String, String, Int) -> String,
) {
    var addressee by remember { mutableStateOf("N2DH-12") }
    var message by remember { mutableStateOf("EHN TX TEST 1") }
    var showConfirm by remember { mutableStateOf(false) }
    var transmitResult by remember { mutableStateOf("") }
    var autoAckEnabled by remember { mutableStateOf(true) }
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.INBOX) }
    var pendingRoute by remember {
        mutableStateOf<org.emergencyham.androidgateway.messaging.RouteResolution?>(null)
    }
    var pendingGroupRoutes by remember {
        mutableStateOf<List<org.emergencyham.androidgateway.messaging.RouteResolution>>(emptyList())
    }
    var pendingGroupDeliveryId by remember { mutableStateOf<String?>(null) }
    var pendingMeshSend by remember { mutableStateOf<MeshInboxSend?>(null) }
    var pendingMeshCoreSend by remember { mutableStateOf<Pair<MeshCoreTransmit, String>?>(null) }
    var meshSending by remember { mutableStateOf(false) }
    LaunchedEffect(activeGateway, meshState.phase, meshState.channels, meshState.logError, stationSettings.meshtasticGroupChannelIndex, stationSettings.gatewayEhnHandle) {
        pendingMeshSend = null
    }
    LaunchedEffect(activeGateway, meshCoreState.phase, meshCoreState.verificationId, stationSettings.gatewayEhnHandle,
        stationSettings.meshCoreGroupChannelIndex, stationSettings.defaultGroup) {
        pendingMeshCoreSend = null
    }
    val coroutineScope = rememberCoroutineScope()
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF7A22E6),
            secondary = Color(0xFFF000B8),
            background = Color(0xFFF6F7FB),
            surface = Color.White,
            onPrimary = Color.White,
            onSurface = Color(0xFF20212A),
        ),
    ) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            label = { Text(tab.title) },
                            icon = {},
                        )
                    }
                }
            },
        ) { padding ->
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ehn_logo),
                        contentDescription = "Emergency Ham Network",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    when (selectedTab) {
                        AppTab.INBOX -> InboxScreen(
                            messages = messages,
                            contacts = contacts,
                            activeGateway = activeGateway,
                            groupDeliveries = groupDeliveries,
                            onCompose = { recipient, text ->
                                coroutineScope.launch {
                                    if (meshSending) {
                                        transmitResult = "A mesh send is already in progress."
                                        return@launch
                                    }
                                    pendingRoute = null
                                    pendingGroupRoutes = emptyList()
                                    pendingMeshSend = null
                                    pendingMeshCoreSend = null
                                    val attributedText = org.emergencyham.androidgateway.messaging.formatManualEhnMessage(
                                        stationSettings.gatewayEhnHandle, text,
                                    ).getOrElse {
                                        transmitResult = it.message.orEmpty()
                                        return@launch
                                    }
                                    val recipientTransport = contacts.singleOrNull {
                                        it.ehnHandle.equals(recipient.removePrefix("@"), ignoreCase = true)
                                    }?.transport
                                    if (activeGateway == "MESHTASTIC" &&
                                        (recipient.startsWith("&") || recipientTransport == ContactTransport.MESHTASTIC)) {
                                        withContext(Dispatchers.IO) { onResolveMeshSend(recipient, attributedText) }.fold(
                                            onSuccess = { pendingMeshSend = it; transmitResult = "" },
                                            onFailure = { transmitResult = it.message.orEmpty() },
                                        )
                                        return@launch
                                    }
                                    if (activeGateway == "MESHCORE" &&
                                        (recipient.startsWith("&") || recipientTransport == ContactTransport.MESHCORE)) {
                                        val state = meshCoreState
                                        withContext(Dispatchers.IO) { onResolveMeshCoreSend(recipient, attributedText, state) }.fold(
                                            onSuccess = { pendingMeshCoreSend = it to state.verificationId; transmitResult = "" },
                                            onFailure = { transmitResult = it.message.orEmpty() },
                                        )
                                        return@launch
                                    }
                                    val resolved: Any = withContext(Dispatchers.IO) {
                                        if (recipient.startsWith("&")) {
                                            onResolveGroup(recipient) as Any
                                        } else {
                                            onResolveRoute(recipient) as Any
                                        }
                                    }
                                    if (recipient.startsWith("&")) {
                                        @Suppress("UNCHECKED_CAST")
                                        val routed = resolved as Result<List<RouteResolution>>
                                        routed.fold(
                                            onSuccess = {
                                                pendingGroupRoutes = it
                                                addressee = recipient
                                                message = attributedText
                                                val groupDeliveryId = withContext(Dispatchers.IO) {
                                                    onCreateGroupDelivery(
                                                        recipient,
                                                        attributedText,
                                                        it.size,
                                                    )
                                                }
                                                pendingGroupDeliveryId = groupDeliveryId
                                                if (it.all { route -> route.route == "SMS" }) {
                                                    val failed = it.map { route ->
                                                        onSendRouted(
                                                            route,
                                                            attributedText,
                                                            recipient,
                                                            groupDeliveryId,
                                                        )
                                                    }.firstOrNull { result -> result.isFailure }
                                                    transmitResult = failed?.fold(
                                                        onSuccess = { "Submitted" },
                                                        onFailure = { error ->
                                                            "Send blocked: ${error.message}"
                                                        },
                                                    ) ?: "SMS group submitted"
                                                } else {
                                                    showConfirm = true
                                                }
                                            },
                                            onFailure = { transmitResult = it.message.orEmpty() },
                                        )
                                    } else {
                                        @Suppress("UNCHECKED_CAST")
                                        val routed = resolved as Result<RouteResolution>
                                        routed.fold(
                                            onSuccess = {
                                                pendingRoute = it
                                                addressee = it.endpointAddress
                                                message = attributedText
                                                if (it.route == "SMS") {
                                                    transmitResult = onSendRouted(
                                                        it,
                                                        attributedText,
                                                        null,
                                                        null,
                                                    ).fold(
                                                        onSuccess = { "SMS submitted" },
                                                        onFailure = { error ->
                                                            "Send blocked: ${error.message}"
                                                        },
                                                    )
                                                } else {
                                                    showConfirm = true
                                                }
                                            },
                                            onFailure = { transmitResult = it.message.orEmpty() },
                                        )
                                    }
                                }
                            },
                            composeError = transmitResult,
                        )
                        AppTab.GATEWAY -> if (activeGateway == "MESHTASTIC") {
                            MeshtasticGatewayScreen(
                                meshState, meshLog, onConnect, onExportLog,
                                contacts, MeshtasticService::transmitDirect,
                                MeshtasticService::transmitChannel, stationSettings, onSaveMeshtasticProfile,
                                channelLog = meshChannelLog,
                            )
                        } else if (activeGateway == "APRS") {
                            GatewayScreen(
                            usbState = usbState,
                            stationAddress = stationAddress,
                            autoAckEnabled = autoAckEnabled,
                            addressee = addressee,
                            message = message,
                            transmitResult = transmitResult,
                            onConnect = onConnect,
                            onAutoAckEnabledChange = {
                                autoAckEnabled = it
                                onAutoAckChange(it)
                            },
                            onAddresseeChange = { addressee = it },
                            onMessageChange = { message = it },
                            onPrepareTransmit = { showConfirm = true },
                            latestPosition = latestPosition,
                            positionStatus = positionStatus,
                            positionRefreshing = positionRefreshing,
                            onRefreshPosition = onRefreshPosition,
                            onBeaconPosition = onBeaconPosition,
                            stationSettings = stationSettings,
                            onAprsTransmitEnabledChange = onAprsTransmitEnabledChange,
                            onSaveRadioConfiguration = onSaveRadioConfiguration,
                            aprsLog = aprsLog,
                            onExportLog = onExportLog,
                            )
                        } else {
                            MeshCoreGatewayScreen(
                                meshCoreState, meshCoreLog, contacts, stationSettings, onConnect, onExportLog,
                                channelLog = meshCoreChannelLog,
                            )
                        }
                        AppTab.SMS -> SmsScreen(
                            state = smsState,
                            onRequestPermissions = onRequestSmsPermissions,
                            onSend = onSendSms,
                            onOpenNotificationAccess = onOpenNotificationAccess,
                            log = smsLog,
                            onExportLog = onExportLog,
                        )
                        AppTab.CONTACTS -> ContactsScreen(
                            contacts = contacts,
                            activeGateway = activeGateway,
                            onSaveContact = onSaveContact,
                            onUpdateContact = onUpdateContact,
                            onDeleteContact = onDeleteContact,
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            settings = stationSettings,
                            meshCoreState = meshCoreState,
                            onSave = onSaveSettings,
                            onSaveAprsDevice = onSaveAprsDevice,
                            onSaveMeshtasticUsb = onSaveMeshtasticUsb,
                            onSaveMeshCoreUsb = onSaveMeshCoreUsb,
                            latestPosition = latestPosition,
                            positionStatus = positionStatus,
                            positionRefreshing = positionRefreshing,
                            onRefreshPosition = onRefreshPosition,
                            onRequestSmsPermissions = onRequestSmsPermissions,
                            onOpenNotificationAccess = onOpenNotificationAccess,
                        )
                    }

                }
            }
        }
        if (showConfirm) {
            AlertDialog(
                onDismissRequest = { showConfirm = false },
                title = { Text("Transmit one APRS message") },
                text = {
                    Text(
                        "Confirm the Radio TX safety state is READY and this transmission is " +
                            "authorized. Route: " +
                            if (pendingGroupRoutes.isNotEmpty()) {
                                "${pendingGroupRoutes.size} group recipients"
                            } else {
                                "${pendingRoute?.route ?: "unknown"} to " +
                                    (pendingRoute?.contact?.displayName ?: addressee)
                            } +
                            ".",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showConfirm = false
                            val sendResult = if (pendingGroupRoutes.isNotEmpty()) {
                                pendingGroupRoutes
                                    .map { onSendRouted(it, message, addressee, pendingGroupDeliveryId) }
                                    .firstOrNull { it.isFailure }
                                    ?: Result.success(Unit)
                            } else pendingRoute?.let { route ->
                                onSendRouted(route, message, null, null)
                            } ?: onTransmit(addressee, message, true)
                            transmitResult = sendResult.fold(
                                onSuccess = { "Submitted; no transport receipt confirmed." },
                                onFailure = { "Send blocked: ${it.message}" },
                            )
                        },
                    ) {
                        Text("Confirm and transmit")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirm = false }) {
                        Text("Cancel")
                    }
                },
            )
        }
        pendingMeshSend?.let { send ->
            AlertDialog(
                onDismissRequest = { pendingMeshSend = null },
                title = { Text(if (send is MeshInboxSend.Group) "Broadcast one Meshtastic group message" else "Transmit one Meshtastic direct message") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            when (send) {
                                is MeshInboxSend.Direct -> "To @${send.contact.ehnHandle}: ${send.contact.meshtasticNodeId}"
                                is MeshInboxSend.Group -> "One Mesh group broadcast and SMS messages to eligible group contacts."
                            },
                        )
                        Text("Channel ${send.channel}: ${meshState.channels.firstOrNull { it.index == send.channel }?.name}")
                        Text(meshState.channels.firstOrNull { it.index == send.channel }?.encryption.orEmpty())
                        Text("${send.text.toByteArray(Charsets.UTF_8).size} UTF-8 bytes\n\n${send.text}")
                        if (send is MeshInboxSend.Group) {
                            formatManualGroupSms(send.text).fold(
                                onSuccess = { Text("SMS: $it") },
                                onFailure = { Text("SMS formatting error: ${it.message}") },
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingMeshSend = null
                        meshSending = true
                        coroutineScope.launch {
                            try {
                                transmitResult = onSendMeshInbox(send).fold(
                                    onSuccess = {
                                        if (send is MeshInboxSend.Group) "Mesh USB write completed; group SMS submitted."
                                        else "USB write completed."
                                    },
                                    onFailure = { it.message.orEmpty().ifBlank { "Meshtastic send failed." } },
                                )
                            } finally {
                                meshSending = false
                            }
                        }
                    }, enabled = !meshSending) { Text("Transmit once") }
                },
                dismissButton = { TextButton(onClick = { pendingMeshSend = null }) { Text("Cancel") } },
            )
        }
        pendingMeshCoreSend?.let { (request, verificationId) ->
            AlertDialog(
                onDismissRequest = { pendingMeshCoreSend = null },
                title = { Text(if (request is MeshCoreTransmit.Channel) "Send MeshCore group message" else "Transmit one MeshCore direct message") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        when (request) {
                            is MeshCoreTransmit.Direct -> {
                                Text("To ${request.name} (@${request.handle})")
                                Text(request.publicKey)
                                Text("${request.text.length} ASCII bytes\n\n${request.text}")
                            }
                            is MeshCoreTransmit.Channel -> {
                                Text("Channel ${request.index}: ${request.name}; SMS to eligible group contacts")
                                Text("${request.text.length} ASCII bytes\n\n${request.text}")
                                formatManualGroupSms(request.text).fold(
                                    onSuccess = { Text("SMS: $it") },
                                    onFailure = { Text("SMS formatting error: ${it.message}") },
                                )
                            }
                            MeshCoreTransmit.ZeroHopAdvert -> error("Advert cannot be sent from Inbox")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingMeshCoreSend = null
                        meshSending = true
                        coroutineScope.launch {
                            try {
                                transmitResult = onSendMeshCoreInbox(request, verificationId).fold(
                                    onSuccess = { it },
                                    onFailure = { it.message.orEmpty().ifBlank { "MeshCore send failed." } },
                                )
                            } finally {
                                meshSending = false
                            }
                        }
                    }, enabled = !meshSending) { Text("Transmit once") }
                },
                dismissButton = { TextButton(onClick = { pendingMeshCoreSend = null }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun UsbSerialDevicePicker(selected: UsbDevice?, onSelect: (UsbDevice?) -> Unit) {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(UsbManager::class.java) }
    var devices by remember { mutableStateOf(emptyList<UsbDevice>()) }
    var status by remember { mutableStateOf("") }
    Button(onClick = {
        devices = manager.deviceList.values.filter {
            UsbSerialProber.getDefaultProber().probeDevice(it) != null
        }.sortedBy { it.deviceName }
        onSelect(null)
        status = if (devices.isEmpty()) "No supported USB serial devices found." else "Select a device below."
    }) { Text("Refresh USB devices") }
    devices.forEach { device ->
        val label = "${device.productName ?: "USB serial device"} " +
            "%04X:%04X (%s)".format(Locale.US, device.vendorId, device.productId, device.deviceName)
        RadioChoice(label, selected?.deviceId == device.deviceId) { onSelect(device) }
    }
    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun AprsDeviceSettings(
    settings: StationSettings,
    onSave: suspend (String, UsbDevice?, UsbSerialSettings) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var mode by remember(settings.aprsDeviceMode) { mutableStateOf(settings.aprsDeviceMode) }
    var selected by remember { mutableStateOf<UsbDevice?>(null) }
    var baud by remember(settings.genericKissBaud) { mutableStateOf(settings.genericKissBaud.toString()) }
    var port by remember(settings.genericKissPort) { mutableStateOf(settings.genericKissPort.toString()) }
    var dataBits by remember(settings.genericKissDataBits) { mutableStateOf(settings.genericKissDataBits.toString()) }
    var stopBits by remember(settings.genericKissStopBits) { mutableStateOf(settings.genericKissStopBits.toString()) }
    var parity by remember(settings.genericKissParity) { mutableStateOf(settings.genericKissParity.toString()) }
    var status by remember { mutableStateOf("") }
    Text("APRS device", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
    RadioChoice("KV4P (verified radio)", mode == "KV4P") { mode = "KV4P" }
    RadioChoice("Generic USB serial KISS", mode == "GENERIC_KISS") { mode = "GENERIC_KISS" }
    if (mode == "GENERIC_KISS") {
        Text(
            "The TNC and radio must already be configured. The app cannot verify frequency, " +
                "TX, RX, or KISS mode. Automatic ACKs and scheduled beacons can transmit when enabled. " +
                "The generic TX setting is remembered.",
            style = MaterialTheme.typography.bodySmall,
        )
        UsbSerialDevicePicker(selected) { selected = it }
        Text("Select again after unplugging or restarting the app. USB IDs alone do not identify a TNC.")
        OutlinedTextField(baud, { baud = it }, label = { Text("Serial baud rate") }, singleLine = true)
        OutlinedTextField(port, { port = it }, label = { Text("USB serial port index (0-based)") }, singleLine = true)
        OutlinedTextField(dataBits, { dataBits = it }, label = { Text("Data bits (5–8)") }, singleLine = true)
        OutlinedTextField(stopBits, { stopBits = it }, label = { Text("Stop bits (1 or 2)") }, singleLine = true)
        OutlinedTextField(parity, { parity = it }, label = { Text("Parity (0=none, 1=odd, 2=even)") }, singleLine = true)
    }
    Button(onClick = {
        scope.launch {
            status = runCatching {
                val serial = if (mode == "GENERIC_KISS") {
                    StationSettingsStore.validateAprsDevice(
                        mode, baud.toInt(), port.toInt(), dataBits.toInt(), stopBits.toInt(), parity.toInt(),
                    )
                    UsbSerialSettings(
                        baudRate = baud.toInt(), portIndex = port.toInt(), dataBits = dataBits.toInt(),
                        stopBits = stopBits.toInt(), parity = parity.toInt(),
                    )
                } else {
                    UsbSerialSettings(
                        baudRate = settings.genericKissBaud, portIndex = settings.genericKissPort,
                        dataBits = settings.genericKissDataBits, stopBits = settings.genericKissStopBits,
                        parity = settings.genericKissParity,
                    )
                }
                onSave(mode, selected, serial)
            }.exceptionOrNull()?.message ?: "APRS device settings saved."
        }
    }) { Text("Save APRS device") }
    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun MeshCoreGatewayScreen(
    state: MeshCoreState, log: List<Message>, contacts: List<Contact>,
    settings: StationSettings,
    onConnect: () -> Unit, onExportLog: suspend (String) -> String,
    channelLog: List<Message> = emptyList(),
) {
    var selected by rememberSaveable { mutableStateOf(2) }
    var selectedLog by rememberSaveable { mutableStateOf(1) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var positionSettingError by remember { mutableStateOf<String?>(null) }
    var advertSettingError by remember { mutableStateOf<String?>(null) }
    var advertInterval by remember(settings.meshCoreAdvertIntervalMinutes) {
        mutableStateOf(settings.meshCoreAdvertIntervalMinutes.toString())
    }
    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selected) {
            listOf("Status", "Config", "Logs").forEachIndexed { index, title ->
                Tab(selected == index, onClick = { selected = index }, text = { Text(title) })
            }
        }
        Text(
            "MeshCore USB",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        if (selected == 0) {
            Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("${state.phase}: ${state.detail}")
                if (state.nodeName.isNotBlank()) Text("Node: ${state.nodeName}")
                state.protocolVersion?.let { Text("Companion protocol: $it") }
                if (state.firmware.isNotBlank()) Text("Firmware: ${state.firmware}")
                state.firmwareStatus?.let { Text(it) }
                state.channelCapacity?.let { Text("Channel capacity: $it") }
                Text("Contacts: ${state.contacts.size}. ${state.contactsStatus}")
                Text("Channels: ${state.channels.size}. ${state.channelsStatus}")
                Text(meshCoreGroupKeyStatusText(state.groupKeyStatus))
                state.registrationError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.participantPositionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(
                    "Inbox and SMS relay support direct and selected-channel group messages. " +
                        "Senders have not been verified.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = onConnect) { Text("Reconnect / refresh") }
                Spacer(Modifier.height(12.dp))
                MeshCoreSendPanel(state, contacts)
            }
        } else if (selected == 1) {
            Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text("Configured channels", style = MaterialTheme.typography.titleMedium)
                Text(state.channelsStatus)
                state.channels.forEach { channel ->
                    Text("${channel.index}: ${channel.name.ifBlank { "Unnamed channel" }}")
                }
                Spacer(Modifier.height(16.dp))
                MeshCoreGroupKeyPanel(state, settings)
                Spacer(Modifier.height(16.dp))
                MeshCoreProfilePanel(state, settings.meshCoreProfile, settings.meshCoreProfileError)
                Spacer(Modifier.height(16.dp))
                Text("Phone GPS", style = MaterialTheme.typography.titleMedium)
                Text("Use phone GPS for this node")
                Switch(
                    checked = settings.meshCorePhonePositionEnabled,
                    modifier = Modifier.semantics { contentDescription = "Use phone GPS for this node" },
                    onCheckedChange = { enabled ->
                        scope.launch {
                            try {
                                MeshCoreService.withSettingsChange {
                                    StationSettingsStore(context).setMeshCorePhonePositionEnabled(enabled)
                                }
                                positionSettingError = null
                            } catch (error: java.io.IOException) {
                                positionSettingError = "Could not save phone GPS setting: ${error.message}"
                            }
                        }
                    },
                )
                Text(
                    "After the first update, the node is updated at most every five minutes and after 100 m of movement. " +
                        "Updating the node does not itself send an advert. " +
                        "Sync may overwrite the node's own GPS position. Turning it off does not clear the stored position.",
                )
                Text(
                    when (state.advertLocationPolicy) {
                        0 -> "Node advert location sharing at connection: off. Configure the node to include its position in adverts."
                        1 -> "Node advert location sharing at connection: on."
                        null -> "Node advert location sharing: unavailable until verification."
                        else -> "Node advert location sharing: unrecognized setting."
                    },
                )
                state.phonePositionStatus?.let { Text(it) }
                positionSettingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(16.dp))
                Text("Scheduled position reporting", style = MaterialTheme.typography.titleMedium)
                Text("Send scheduled zero-hop adverts")
                Switch(
                    checked = settings.meshCoreScheduledAdvertEnabled,
                    modifier = Modifier.semantics { contentDescription = "Send scheduled zero-hop adverts" },
                    onCheckedChange = { enabled ->
                        scope.launch {
                            try {
                                MeshCoreService.withSettingsChange {
                                    StationSettingsStore(context).setMeshCoreScheduledAdvertEnabled(enabled)
                                }
                                advertSettingError = null
                            } catch (error: java.io.IOException) {
                                advertSettingError = "Could not save position reporting setting: ${error.message}"
                            }
                        }
                    },
                )
                OutlinedTextField(
                    value = advertInterval,
                    onValueChange = { advertInterval = it },
                    label = { Text("Position reporting interval minutes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Allowed: ${StationSettingsStore.SUPPORTED_INTERVALS.joinToString()}")
                Button(onClick = {
                    scope.launch {
                        try {
                            val minutes = requireNotNull(advertInterval.toIntOrNull()) { "Enter a valid reporting interval." }
                            MeshCoreService.withSettingsChange {
                                StationSettingsStore(context).setMeshCoreAdvertIntervalMinutes(minutes)
                            }
                            advertSettingError = null
                        } catch (error: IllegalArgumentException) {
                            advertSettingError = error.message
                        } catch (error: java.io.IOException) {
                            advertSettingError = "Could not save position reporting interval: ${error.message}"
                        }
                    }
                }) { Text("Save reporting interval") }
                Text(
                    "Uses the node's position, including its own GPS; phone GPS sync is optional. " +
                        "The node must share its location in adverts. Its fix may be old or unavailable. " +
                        "Reports may be delayed while disconnected and are not proof of RF reception.",
                )
                state.scheduledAdvertStatus?.let { Text(it) }
                advertSettingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        } else {
            TabRow(selectedTabIndex = selectedLog) {
                listOf("Nodes", "Log", "Channels").forEachIndexed { index, title ->
                    Tab(selectedLog == index, onClick = { selectedLog = index }, text = { Text(title) })
                }
            }
            if (selectedLog == 0) {
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        Text("Node contacts from the companion; an entry does not prove reachability or EHN approval.")
                        Text(state.contactsStatus)
                    }
                    items(state.contacts, key = { it.publicKey }) { contact ->
                        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(contact.name.ifBlank { "Unnamed node" })
                                Text(contact.publicKey, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            } else if (selectedLog == 1) {
                Text("${state.phase}: ${state.detail}", style = MaterialTheme.typography.bodySmall)
                ExportLogButton("MESHCORE", onExportLog)
                if (log.isEmpty()) Text("No messages received.")
                TransportLog(log, Modifier.weight(1f), followLatest = true)
            } else {
                ChannelMessageLog(channelLog, Modifier.weight(1f)) {
                    it.destinationAddress?.removePrefix("channel ")?.toIntOrNull()?.takeIf { index -> index in 0..255 }
                }
            }
        }
    }
}

@Composable
private fun ChannelMessageLog(
    channelLog: List<Message>, modifier: Modifier = Modifier, channelIndex: (Message) -> Int?,
) {
    val channels = channelLog.groupBy(channelIndex).toList().sortedBy { it.first ?: Int.MAX_VALUE }
    if (channels.isEmpty()) Text("No received channel messages.")
    LazyColumn(modifier) {
        channels.forEach { (channel, messages) ->
            item(key = "header-$channel") {
                Text("Channel ${channel ?: "unknown"}", style = MaterialTheme.typography.titleSmall)
            }
            items(messages, key = { "message-${it.id}" }) { message -> TransportLogEntry(message) }
        }
    }
}

// The channel is retained in the diagnostic prefix, including for older log entries.
private val meshtasticLogChannel = Regex("^ch=(\\d+)(?:\\s|$)")

internal fun meshtasticChannelIndex(message: Message): Int? =
    meshtasticLogChannel.find(message.body)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..7 }

@Composable
private fun MeshCoreSendPanel(state: MeshCoreState, contacts: List<Contact>) {
    var broadcast by remember { mutableStateOf(false) }
    var selectedContactId by remember { mutableStateOf<String?>(null) }
    var nodeSearch by remember { mutableStateOf("") }
    var selectedChannel by remember { mutableStateOf<Int?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<MeshCoreTransmit, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val eligible = contacts.filter { it.isEligibleMeshCoreDirect() }
    val contact = eligible.firstOrNull { it.id == selectedContactId }
    val channel = state.channels.firstOrNull { it.index == selectedChannel }
    val key = contact?.meshCorePublicKey
    val uniqueContact = key != null && state.contactsComplete &&
        state.contacts.any { it.publicKey == key } &&
        state.contacts.count { it.publicKey.startsWith(key.take(12)) } == 1 &&
        contacts.count { it.meshCorePublicKey == key } == 1
    val validText = runCatching { meshCoreText(text) }.isSuccess
    val ready = state.phase == "VERIFIED" && !busy
    val canSend = ready && validText && if (broadcast) state.channelsComplete && channel != null else uniqueContact
    Column(Modifier.fillMaxWidth()) {
        Text("Send", style = MaterialTheme.typography.titleMedium)
        RadioChoice("Direct contact", !broadcast) { if (!busy) { broadcast = false; menuOpen = false } }
        RadioChoice("Channel broadcast", broadcast) { if (!busy) { broadcast = true; menuOpen = false } }
        if (!broadcast) {
            Text("Only approved, enabled MeshCore directory contacts can receive direct messages.")
            if (eligible.isEmpty()) Text("Add a MeshCore contact under Contacts first.")
            if (!state.contactsComplete) Text(state.contactsStatus)
            OutlinedTextField(
                value = nodeSearch, onValueChange = { nodeSearch = it }, enabled = !busy,
                label = { Text("Find contact by name, handle or key") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val matchingContacts = eligible.filter {
                it.displayName.contains(nodeSearch.trim(), ignoreCase = true) ||
                    it.ehnHandle.contains(nodeSearch.trim(), ignoreCase = true) ||
                    it.meshCorePublicKey.orEmpty().contains(nodeSearch.trim(), ignoreCase = true)
            }
            Box {
                Button(onClick = { menuOpen = true }, enabled = ready && state.contactsComplete && matchingContacts.isNotEmpty()) {
                    Text(contact?.let { "${it.displayName} (@${it.ehnHandle})" } ?: "Select contact")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    matchingContacts.forEach { option ->
                        DropdownMenuItem(
                            text = { Text("${option.displayName} - @${option.ehnHandle}") },
                            onClick = { selectedContactId = option.id; menuOpen = false },
                        )
                    }
                }
            }
            if (nodeSearch.isNotBlank() && matchingContacts.isEmpty()) Text("No matching contacts.")
            if (contact != null && !uniqueContact) Text("This contact must have a unique key in the directory and complete node inventory.")
        } else {
            Text("One broadcast to nodes able to receive this channel.")
            if (!state.channelsComplete) Text(state.channelsStatus)
            state.channels.forEach { option ->
                RadioChoice("${option.index}: ${option.name.ifBlank { "Unnamed channel" }}", selectedChannel == option.index) {
                    if (!busy) selectedChannel = option.index
                }
            }
            if (state.channelsComplete && state.channels.isEmpty()) Text("No configured channels found.")
        }
        OutlinedTextField(
            value = text, onValueChange = { text = it }, enabled = !busy,
            label = { Text(if (broadcast) "Channel message" else "Direct message") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("ASCII plaintext, 1-133 bytes. ${text.length} characters entered.")
        Button(enabled = canSend, onClick = {
            val request = if (broadcast) {
                val destination = requireNotNull(channel)
                MeshCoreTransmit.Channel(destination.index, destination.name, meshCoreText(text))
            } else {
                val destination = requireNotNull(contact)
                MeshCoreTransmit.Direct(
                    destination.id, requireNotNull(destination.meshCorePublicKey),
                    destination.displayName, destination.ehnHandle, meshCoreText(text),
                )
            }
            result = ""
            pending = request to state.verificationId
        }) { Text(if (broadcast) "Review channel broadcast" else "Review direct send") }
        Button(enabled = ready, onClick = {
            result = ""
            pending = MeshCoreTransmit.ZeroHopAdvert to state.verificationId
        }) { Text("Review zero-hop advert") }
        if (result.isNotBlank()) Text(result)
        else if (state.transmitStatus.isNotBlank()) Text(state.transmitStatus)
    }
    pending?.let { (request, verificationId) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (request is MeshCoreTransmit.ZeroHopAdvert) "Send zero-hop advert" else "Transmit one MeshCore message") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when (request) {
                        is MeshCoreTransmit.Direct -> {
                            Text("Directory contact: ${request.name} (@${request.handle})")
                            Text(request.publicKey)
                            Text("\n${request.text}")
                        }
                        is MeshCoreTransmit.Channel -> {
                            Text("Broadcast on channel ${request.index}: ${request.name.ifBlank { "Unnamed channel" }}")
                            Text("Nodes able to receive the channel can read this message.")
                            Text("\n${request.text}")
                        }
                        MeshCoreTransmit.ZeroHopAdvert -> Text(
                            "Send one zero-hop advert. It may include the node's configured name and position. " +
                                "This does not request a flood advert.",
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    busy = true
                    scope.launch {
                        try {
                            result = MeshCoreService.transmit(request, verificationId).fold(
                                onSuccess = { it },
                                onFailure = { it.message ?: "MeshCore request failed." },
                            )
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Transmit once") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MeshUsbSettings(name: String, vendor: Int?, product: Int?, onSave: suspend (UsbDevice) -> Unit) {
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<UsbDevice?>(null) }
    var status by remember { mutableStateOf("") }
    Text("$name USB device", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
    Text(
        if (vendor != null && product != null) {
            "Saved USB IDs: %04X:%04X".format(Locale.US, vendor, product)
        } else {
            "Select the USB device before connecting for the first time."
        },
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "USB IDs identify an interface, not its firmware. The selected gateway protocol must verify the node. " +
            "Disconnect other devices with the same USB IDs before connecting.",
        style = MaterialTheme.typography.bodySmall,
    )
    UsbSerialDevicePicker(selected) { selected = it }
    Button(onClick = {
        scope.launch {
            status = runCatching {
                onSave(requireNotNull(selected) { "Select a connected USB serial device." })
            }.exceptionOrNull()?.message ?: "$name USB device saved."
        }
    }) { Text("Save $name USB device") }
    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SettingsScreen(
    settings: StationSettings,
    meshCoreState: MeshCoreState,
    onSave: suspend (String, String, Boolean, Int, Int, Boolean, Boolean, Boolean, Boolean, Int, String, Int, String, Int?) -> Unit,
    onSaveAprsDevice: suspend (String, UsbDevice?, UsbSerialSettings) -> Unit,
    onSaveMeshtasticUsb: suspend (UsbDevice) -> Unit,
    onSaveMeshCoreUsb: suspend (UsbDevice) -> Unit,
    latestPosition: PhonePosition?,
    positionStatus: String,
    positionRefreshing: Boolean,
    onRefreshPosition: () -> Unit,
    onRequestSmsPermissions: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
) {
    var stationAddress by remember(settings.stationAddress) {
        mutableStateOf(settings.stationAddress)
    }
    var gatewayEhnHandles by remember(settings.gatewayEhnHandles) {
        mutableStateOf(settings.gatewayEhnHandles)
    }
    var defaultGroup by remember(settings.defaultGroup) {
        mutableStateOf(settings.defaultGroup)
    }
    var beaconEnabled by remember(settings.positionBeaconEnabled) {
        mutableStateOf(settings.positionBeaconEnabled)
    }
    var interval by remember(settings.positionBeaconIntervalMinutes) {
        mutableStateOf(settings.positionBeaconIntervalMinutes.toString())
    }
    var staleMinutes by remember(settings.stalePositionMinutes) {
        mutableStateOf(settings.stalePositionMinutes.toString())
    }
    var sharingConfirmed by remember(settings.positionSharingConfirmed) {
        mutableStateOf(settings.positionSharingConfirmed)
    }
    var status by remember { mutableStateOf("") }
    var smsLogEnabled by remember(settings.smsLogEnabled) { mutableStateOf(settings.smsLogEnabled) }
    var gatewayLogEnabled by remember(settings.gatewayLogEnabled) { mutableStateOf(settings.gatewayLogEnabled) }
    var dailyLogExportEnabled by remember(settings.dailyLogExportEnabled) {
        mutableStateOf(settings.dailyLogExportEnabled)
    }
    var logRetentionDays by remember(settings.logRetentionDays) {
        mutableStateOf(settings.logRetentionDays.toString())
    }
    var activeGateway by remember(settings.activeGateway) {
        mutableStateOf(settings.activeGateway)
    }
    var meshGroupChannel by remember(settings.meshtasticGroupChannelIndex) {
        mutableStateOf(settings.meshtasticGroupChannelIndex.toString())
    }
    var meshCoreGroupChannel by remember(settings.meshCoreGroupChannelIndex) {
        mutableStateOf(settings.meshCoreGroupChannelIndex)
    }
    var meshCoreGroupMenuOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        Text("Local station", style = MaterialTheme.typography.titleMedium)
        Text("Active gateway", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RadioChoice("APRS", activeGateway == "APRS") { activeGateway = "APRS" }
            RadioChoice("MeshCore", activeGateway == "MESHCORE") { activeGateway = "MESHCORE" }
            RadioChoice("Meshtastic", activeGateway == "MESHTASTIC") { activeGateway = "MESHTASTIC" }
        }
        Text(
            when (activeGateway) {
                "APRS" -> "APRS is available"
                "MESHTASTIC" -> "Meshtastic Inbox and direct/group SMS relay are available."
                else -> "MeshCore supports direct and group Inbox messages and SMS relay."
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (activeGateway == "APRS") {
                Color(0xFF148A45)
            } else {
                Color(0xFFE87500)
            },
        )
        if (activeGateway == "APRS") {
            AprsDeviceSettings(settings, onSaveAprsDevice)
            OutlinedTextField(
                value = stationAddress,
                onValueChange = { stationAddress = it },
                label = { Text("APRS station callsign/SSID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text("The APRS station callsign/SSID identifies this gateway in Inbox messages.")
        } else {
            OutlinedTextField(
                value = gatewayEhnHandles[activeGateway].orEmpty(),
                onValueChange = { gatewayEhnHandles = gatewayEhnHandles + (activeGateway to it) },
                label = { Text("${if (activeGateway == "MESHTASTIC") "Meshtastic" else "MeshCore"} EHN handle (without @)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Save this gateway's EHN handle for Inbox messages. Each mesh gateway remembers its own handle.")
        }
        if (activeGateway == "MESHCORE") {
            val eligible = if (meshCoreState.phase == "VERIFIED" && meshCoreState.channelsComplete) {
                meshCoreState.channels.filter { it.groupEligible }
            } else emptyList()
            val selected = eligible.singleOrNull { it.index == meshCoreGroupChannel && it.name.equals(defaultGroup, ignoreCase = true) }
            Text("Default group (&)", modifier = Modifier.padding(top = 8.dp))
            Box {
                Button(onClick = { meshCoreGroupMenuOpen = true }) {
                    Text(selected?.name ?: if (meshCoreGroupChannel == null) "Select group channel" else "$defaultGroup (unavailable)")
                }
                DropdownMenu(expanded = meshCoreGroupMenuOpen, onDismissRequest = { meshCoreGroupMenuOpen = false }) {
                    DropdownMenuItem(text = { Text("None") }, onClick = {
                        meshCoreGroupChannel = null
                        meshCoreGroupMenuOpen = false
                    })
                    eligible.forEach { channel ->
                        DropdownMenuItem(text = { Text(channel.name) }, onClick = {
                            meshCoreGroupChannel = channel.index
                            defaultGroup = channel.name
                            meshCoreGroupMenuOpen = false
                        })
                    }
                }
            }
            if (!meshCoreState.channelsComplete) Text("Connect MeshCore to choose a group channel.")
            else if (eligible.isEmpty()) Text("No eligible private group channels found.")
        } else {
            OutlinedTextField(
                value = defaultGroup,
                onValueChange = { defaultGroup = it },
                label = { Text("Default group (&)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        if (activeGateway == "MESHTASTIC") {
            MeshUsbSettings("Meshtastic", settings.meshtasticUsbVendorId, settings.meshtasticUsbProductId, onSaveMeshtasticUsb)
            OutlinedTextField(
                value = meshGroupChannel,
                onValueChange = { meshGroupChannel = it },
                label = { Text("EHN Meshtastic group channel (0-7)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text("Plain text and & messages on this channel are group traffic. Inbox & sends one Mesh broadcast and SMS to group contacts.")
            Text("Meshtastic short/long names belong to the radio node. Changing the gateway EHN handle does not change them.")
        } else if (activeGateway == "MESHCORE") {
            MeshUsbSettings("MeshCore", settings.meshCoreUsbVendorId, settings.meshCoreUsbProductId, onSaveMeshCoreUsb)
            Text("Messages on the selected group channel can be forwarded automatically to SMS group contacts.")
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text("Basestation Settings", style = MaterialTheme.typography.titleLarge)
        Text("Phone GPS", style = MaterialTheme.typography.titleMedium)
        PhonePositionStatus(
            latestPosition, positionStatus, positionRefreshing, onRefreshPosition,
        )
        Text("Refreshing the phone location does not send it over radio.", style = MaterialTheme.typography.bodySmall)
        ProximityRulesScreen(contactId = null)
        if (activeGateway == "APRS") {
            Spacer(modifier = Modifier.height(20.dp))
            Text("APRS position beacon", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Enable scheduled APRS beacon", modifier = Modifier.weight(1f))
                Switch(checked = beaconEnabled, onCheckedChange = { beaconEnabled = it })
            }
            OutlinedTextField(
                value = interval,
                onValueChange = { interval = it },
                label = { Text("APRS beacon interval minutes") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Allowed: ${StationSettingsStore.SUPPORTED_INTERVALS.joinToString()}",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = staleMinutes,
                onValueChange = { staleMinutes = it },
                label = { Text("Maximum APRS position age in minutes") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("I confirm that APRS position sharing is intentional", modifier = Modifier.weight(1f))
                Switch(checked = sharingConfirmed, onCheckedChange = { sharingConfirmed = it })
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text("Local transport logs", style = MaterialTheme.typography.titleMedium)
        Text("Gateway snapshots include APRS messages and both mesh logs. Recording and retention are separate.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Daily SMS snapshot", modifier = Modifier.weight(1f))
            Switch(checked = smsLogEnabled, onCheckedChange = { smsLogEnabled = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Daily gateway snapshot", modifier = Modifier.weight(1f))
            Switch(checked = gatewayLogEnabled, onCheckedChange = { gatewayLogEnabled = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Save daily log snapshots locally", modifier = Modifier.weight(1f))
            Switch(
                checked = dailyLogExportEnabled,
                onCheckedChange = { dailyLogExportEnabled = it },
            )
        }
        OutlinedTextField(
            value = logRetentionDays,
            onValueChange = { logRetentionDays = it },
            label = { Text("Log retention days") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text(
            "Allowed: ${StationSettingsStore.SUPPORTED_RETENTION_DAYS.joinToString()}",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text("One-time setup", style = MaterialTheme.typography.titleMedium)
        Text(
            "These Android permissions normally need to be enabled only after installation.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = onRequestSmsPermissions,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Enable SMS permissions")
        }
        Button(
            onClick = onOpenNotificationAccess,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Enable SMS/RCS notification access")
        }
        Button(
            onClick = {
                scope.launch {
                    status = runCatching {
                        onSave(
                            stationAddress,
                            defaultGroup,
                            if (activeGateway == "APRS") beaconEnabled else settings.positionBeaconEnabled,
                            if (activeGateway == "APRS") interval.toInt() else settings.positionBeaconIntervalMinutes,
                            if (activeGateway == "APRS") staleMinutes.toInt() else settings.stalePositionMinutes,
                            if (activeGateway == "APRS") sharingConfirmed else settings.positionSharingConfirmed,
                            smsLogEnabled,
                            gatewayLogEnabled,
                            dailyLogExportEnabled,
                            logRetentionDays.toInt(),
                            activeGateway,
                            meshGroupChannel.toInt(),
                            gatewayEhnHandles[activeGateway].orEmpty(),
                            meshCoreGroupChannel,
                        )
                    }.exceptionOrNull()?.message ?: "Settings saved"
                }
            },
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text("Save settings")
        }
        if (status.isNotBlank()) Text(status, modifier = Modifier.padding(top = 8.dp))
    }
}

private enum class AppTab(val title: String) {
    INBOX("Inbox"),
    SMS("SMS"),
    GATEWAY("Gateway"),
    CONTACTS("Contacts"),
    SETTINGS("Settings"),
}

@Composable
private fun SmsScreen(
    state: org.emergencyham.androidgateway.sms.SmsState,
    onRequestPermissions: () -> Unit,
    onSend: (String, String) -> Result<Unit>,
    onOpenNotificationAccess: () -> Unit,
    log: List<Message>,
    onExportLog: suspend (String) -> String,
) {
    var selectedSubtab by rememberSaveable { mutableStateOf(0) }
    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedSubtab) {
        Tab(
            selected = selectedSubtab == 0,
            onClick = { selectedSubtab = 0 },
            text = { Text("Status") },
        )
        Tab(
            selected = selectedSubtab == 1,
            onClick = { selectedSubtab = 1 },
            text = { Text("Log") },
        )
        }
        if (selectedSubtab == 1) {
            ExportLogButton("SMS", onExportLog)
            TransportLog(log, Modifier.weight(1f))
            return
        }
        var number by remember { mutableStateOf("") }
        var message by remember { mutableStateOf("") }
        var result by remember { mutableStateOf("") }
        Text(
            "Permissions: receive=${state.receiveEnabled} send=${state.sendEnabled}",
            style = MaterialTheme.typography.titleSmall,
        )
        Text(state.lastEvent, modifier = Modifier.padding(top = 4.dp))
        Text(
            "Received: ${state.receivedCount} · Submitted: ${state.sentCount}",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = number,
            onValueChange = { number = it },
            label = { Text("SMS number") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        )
        OutlinedTextField(
            value = message,
            onValueChange = { message = it },
            label = { Text("Test SMS") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Button(
            onClick = {
                result = onSend(number, message).fold(
                    onSuccess = { "Queued for Android SMS submission" },
                    onFailure = { "SMS blocked: ${it.message}" },
                )
            },
            enabled = state.sendEnabled && number.isNotBlank() && message.isNotBlank(),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Send test SMS")
        }
        if (result.isNotBlank()) Text(result, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun TransportLog(
    messages: List<Message>,
    modifier: Modifier = Modifier,
    followLatest: Boolean = false,
    showDirection: Boolean = false,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.firstOrNull()?.id, followLatest) {
        if (followLatest && messages.isNotEmpty() &&
            listState.firstVisibleItemIndex <= 1 && !listState.isScrollInProgress
        ) {
            listState.scrollToItem(0)
        }
    }
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(messages, key = Message::id) { message ->
            TransportLogEntry(message, showDirection)
        }
    }
}

@Composable
private fun TransportLogEntry(message: Message, showDirection: Boolean = false) {
    Text(
        "${formatTime(message.createdAt)} · ${if (showDirection) "${message.direction} · " else ""}${message.sourceAddress ?: message.destinationAddress} · " +
            "${message.body} · ${message.state}",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
internal fun ParticipantPositionSummary(transport: ContactTransport, observation: ParticipantPosition) {
    Text(
        String.format(
            Locale.US, "Last %s position: %.6f, %.6f",
            transport.label, observation.latitude, observation.longitude,
        ),
    )
    observation.precisionBits?.let {
        Text("Reported precision: $it bits. Coordinates may be approximate.")
    }
    Text("Received: ${formatTime(observation.receivedAt)}")
    observation.acquiredAt?.let { Text("Fix time: ${formatTime(it)}") }
}

@Composable
private fun ExportLogButton(
    transport: String,
    export: suspend (String) -> String,
) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("") }
    Button(
        onClick = {
            scope.launch {
                result = runCatching { export(transport) }
                    .fold(
                        onSuccess = { "Saved $it to Downloads/EHN Gateway Logs" },
                        onFailure = { "Export failed: ${it.message}" },
                    )
            }
        },
    ) {
        Text("Save last 24 hours")
    }
    if (result.isNotBlank()) Text(result)
}

@Composable
private fun InboxScreen(
    messages: List<Message>,
    contacts: List<Contact>,
    activeGateway: String,
    groupDeliveries: List<GroupDelivery>,
    onCompose: (String, String) -> Unit,
    composeError: String,
) {
    var composeInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.firstOrNull()?.id) {
        if (listState.firstVisibleItemIndex <= 1) {
            listState.animateScrollToItem(0)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = composeInput,
            onValueChange = { composeInput = it },
            label = { Text("@contact, #sink, or &group message") },
            placeholder = { Text("@steve arrived safely") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val availableContacts = contacts.filter { it.enabled && it.isVisibleForGateway(activeGateway) }
        if (availableContacts.isNotEmpty()) {
            Text(
                "Contacts: " + availableContacts
                    .joinToString(", ") { "@${it.ehnHandle}" },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (composeError.isNotBlank()) {
            Text(composeError, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                parseEhnMessage(composeInput).fold(
                    onSuccess = { parsed ->
                        onCompose(parsed.recipientToken, parsed.body)
                    },
                    onFailure = { onCompose("", it.message.orEmpty()) },
                )
            },
            enabled = composeInput.isNotBlank(),
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
        ) {
            Text("Send EHN message")
        }
        if (messages.isEmpty()) {
            PlaceholderScreen("Received and sent EHN messages will appear here.")
            return@Column
        }
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(groupDeliveries, key = GroupDelivery::id) { delivery ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("${delivery.groupKey} ${delivery.body}")
                        Text(
                            "${delivery.recipientCount} recipients · " +
                                "${delivery.successfulCount} successful · " +
                                "${delivery.failedCount} failed · " +
                                "${delivery.uncertainCount} uncertain",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            items(messages, key = Message::id) { message ->
                Card(
                    colors = CardDefaults.cardColors(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        val sender = contacts.firstOrNull {
                            (message.sourceTransport == "APRS" && it.aprsAddress == message.sourceAddress) ||
                                (message.sourceTransport == "MESHTASTIC" && it.meshtasticNodeId == message.sourceAddress) ||
                                (message.sourceTransport == "MESHCORE" && it.meshCorePublicKey == message.sourceAddress) ||
                                (message.sourceTransport == "SMS" && it.smsNumber == message.sourceAddress)
                        }
                        Text(
                            text = if (message.direction == "OUTBOUND" && message.conversationScope == "GROUP") {
                                "& To ${message.destinationAddress ?: "Unknown"}"
                            } else if (message.direction == "OUTBOUND" && message.conversationScope == "CHANNEL") {
                                "To Meshtastic channel ${message.groupKey}"
                            } else if (message.direction == "OUTBOUND") {
                                val contact = contacts.firstOrNull {
                                    (message.sourceTransport == "APRS" &&
                                        it.aprsAddress == message.destinationAddress) ||
                                        (message.sourceTransport == "MESHTASTIC" &&
                                            it.meshtasticNodeId == message.destinationAddress) ||
                                        (message.sourceTransport == "MESHCORE" &&
                                            it.meshCorePublicKey == message.destinationAddress) ||
                                        (message.sourceTransport == "SMS" &&
                                            it.smsNumber == message.destinationAddress)
                                }
                                "To ${contact?.let { "@${it.ehnHandle}" } ?: message.destinationAddress ?: "Unknown"}"
                            } else if (message.conversationScope == "GROUP" &&
                                message.sourceTransport in setOf("MESHTASTIC", "MESHCORE")) {
                                "& ${message.groupKey ?: ""} from ${sender?.displayName ?: message.sourceAddress}"
                            } else {
                                sender?.displayName ?: message.sourceAddress ?: "Unknown"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(message.body, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${message.direction} · ${message.state} · ${formatTime(message.createdAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MeshtasticGatewayScreen(
    state: MeshtasticState,
    log: List<Message>,
    onConnect: () -> Unit,
    onExportLog: suspend (String) -> String,
    contacts: List<Contact>,
    onSendDirect: suspend (String, String, Int, String) -> Result<Unit>,
    onSendChannel: suspend (Int, String) -> Result<Unit>,
    settings: StationSettings,
    onSaveProfile: suspend (IntendedMeshtasticConfiguration) -> Unit,
    channelLog: List<Message> = emptyList(),
) {
    var selected by rememberSaveable { mutableStateOf(0) }
    var selectedLog by rememberSaveable { mutableStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var positionSettingError by remember { mutableStateOf<String?>(null) }
    val tabs = listOf("Status", "Config", "Logs")
    val logTabs = listOf("Nodes", "Log", "Channels")
    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selected) {
            tabs.forEachIndexed { index, title ->
                Tab(selected == index, onClick = { selected = index }, text = { Text(title) })
            }
        }
        Text(
            "Meshtastic USB",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        state.logError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        state.participantPositionError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        when (selected) {
            0 -> Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            ) {
                Text("${state.phase}: ${state.detail}")
                val local = state.nodes.firstOrNull { it.number == state.localNodeNumber }
                Text("Local node: ${state.localNodeNumber?.let(::meshNodeId) ?: "Waiting"}")
                if (local != null) Text("${local.longName} (${local.shortName})")
                Text("Firmware: ${state.firmware.ifBlank { "Waiting" }}")
                Text("Hardware model: ${state.hardwareModel}")
                Text("Nodes: ${state.nodes.size} / Channels: ${state.channels.size}")
                Text("Mesh packets observed: ${state.receivedPackets}")
                state.transmitStatus?.let { Text(it) }
                state.lastActivityMillis?.let { Text("Last API activity: ${formatTime(it)}") }
                Spacer(Modifier.height(12.dp))
                Button(onClick = onConnect) { Text("Reconnect / refresh") }
                Spacer(Modifier.height(12.dp))
                Text("Send", style = MaterialTheme.typography.titleMedium)
                MeshtasticSendPanel(state, contacts, onSendDirect, onSendChannel)
                Text(
                    "Manual direct and channel text require confirmation.",
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            1 -> Column(Modifier.weight(1f).fillMaxWidth()) {
                Text("${state.phase}: ${state.detail}")
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                ) {
                    Text("Configured channels", style = MaterialTheme.typography.titleMedium)
                    if (state.channels.isEmpty()) Text("Channels not loaded.")
                    state.channels.forEach { channel ->
                        Text("${channel.index}: ${channel.name} (${channel.role})")
                        Text(channel.encryption)
                        Text("MQTT uplink=${channel.uplinkEnabled}, downlink=${channel.downlinkEnabled}")
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Phone GPS", style = MaterialTheme.typography.titleMedium)
                    Text("Use phone GPS for this node")
                    Switch(
                        checked = settings.meshtasticPhonePositionEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                try {
                                    StationSettingsStore(context).setMeshtasticPhonePositionEnabled(enabled)
                                    positionSettingError = null
                                } catch (error: java.io.IOException) {
                                    positionSettingError = "Could not save phone GPS setting: ${error.message}"
                                }
                            }
                        },
                    )
                    Text("When enabled, the node may broadcast the phone's location. Turning this off stops updates but does not erase the node's last position.")
                    state.phonePositionStatus?.let { Text(it) }
                    positionSettingError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Spacer(Modifier.height(12.dp))
                    Text("Node position settings", style = MaterialTheme.typography.titleMedium)
                    state.positionIntervalAcceptance?.let { observed ->
                        var acceptError by remember { mutableStateOf<String?>(null) }
                        Text("The node reports $observed seconds instead of the requested interval. " +
                            "Accepting will verify again and may resume phone GPS updates and node broadcasts.")
                        Button(onClick = {
                            acceptError = MeshtasticService.acceptPositionInterval().exceptionOrNull()?.message
                        }) { Text("Accept node interval ($observed seconds)") }
                        acceptError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                    val position = state.positionConfiguration
                    val broadcasting = state.positionBroadcastEnabled
                    if (position == null || broadcasting == null) {
                        Text("Position settings are not available from the connected node.")
                    } else {
                        val intended = state.intendedPositionSettings
                        val groupIndex = settings.meshtasticGroupChannelIndex
                        var channel by remember(intended?.channel, state.positionChannel, groupIndex) {
                            mutableStateOf(intended?.channel ?: state.positionChannel?.takeIf { it == 0 || it == groupIndex } ?: 0)
                        }
                        var enabled by remember(intended?.enabled, broadcasting) { mutableStateOf(intended?.enabled ?: broadcasting) }
                        var interval by remember(intended?.interval, position.broadcastSeconds) {
                            mutableStateOf((intended?.interval?.toLong() ?: position.broadcastSeconds).toString())
                        }
                        var smart by remember(intended?.smart, position.smartBroadcastEnabled) {
                            mutableStateOf(intended?.smart ?: position.smartBroadcastEnabled)
                        }
                        var smartInterval by remember(intended?.smartInterval, position.smartMinimumSeconds, channel) {
                            mutableStateOf((intended?.smartInterval?.toLong()
                                ?: position.smartMinimumSeconds.takeIf { it != 0L }
                                ?: if (channel == 0) 300L else 60L).toString())
                        }
                        var precision by remember(channel, intended, state.positionPrecisions) {
                            mutableStateOf((intended?.takeIf { it.channel == channel }?.precision
                                ?: state.positionPrecisions[channel]?.takeIf { it != 0 }
                                ?: state.positionPrecisions[state.positionChannel]?.takeIf { it != 0 }
                                ?: 13).toString())
                        }
                        var controlError by remember { mutableStateOf<String?>(null) }
                        Text("Position broadcasting")
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                        Text("Broadcast channel")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = channel == 0, onClick = { channel = 0 })
                            Text("Public / default (channel 0)")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = channel == groupIndex && groupIndex in 1..7,
                                enabled = groupIndex in 1..7,
                                onClick = { channel = groupIndex },
                            )
                            Text("EHN group (channel $groupIndex)")
                        }
                        if (channel == 0) {
                            Text("Public: regular interval at least ${state.positionPublicMinimum} seconds; " +
                                "smart interval at least 300 seconds (5 minutes).")
                        } else {
                            Text("Group: regular and smart intervals at least 60 seconds (1 minute). " +
                                "Receivers need the current EHN group configuration and key.")
                        }
                        Text("Smart broadcasts require movement; they are not a guaranteed schedule.")
                        Text("Node reports: interval ${position.broadcastSeconds} seconds, " +
                            "first position channel ${state.positionChannel ?: "none"}.")
                        OutlinedTextField(
                            value = interval, onValueChange = { interval = it },
                            label = { Text("Regular interval in seconds") },
                            singleLine = true,
                        )
                        Text("Smart broadcast")
                        Switch(checked = smart, onCheckedChange = { smart = it })
                        OutlinedTextField(
                            value = smartInterval, onValueChange = { smartInterval = it },
                            label = { Text("Minimum smart interval in seconds") }, singleLine = true,
                        )
                        OutlinedTextField(
                            value = precision, onValueChange = { precision = it },
                            label = { Text("Position precision in bits (1-32)") }, singleLine = true,
                        )
                        Text("Fixed position: ${if (position.fixedPosition) "On" else "Off"}")
                        Text("The node controls timing. Changes may restart it; broadcasting can continue until verified.")
                        Text("Only the selected channel will share position. Turning broadcasting off disables position " +
                            "sharing on every channel. Other node traffic is unaffected.")
                        Text("Apply saves these intended settings. Startup, reconnect, and profile save restore and verify them.")
                        Button(enabled = state.phase == "READY", onClick = {
                            val seconds = interval.trim().toIntOrNull()
                            val smartSeconds = smartInterval.trim().toIntOrNull()
                            val bits = precision.trim().toIntOrNull()
                            controlError = if (seconds == null || smartSeconds == null || bits == null) {
                                "Enter whole numbers for both intervals and position precision."
                            } else {
                                MeshtasticService.applyPositionSettings(enabled, seconds, smart, channel, bits, smartSeconds)
                                    .exceptionOrNull()?.message
                            }
                        }) { Text("Save and apply position settings") }
                        controlError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        state.positionControlStatus?.let { Text(it) }
                        if (state.positionBackupConflict) {
                            Text("Discarding the saved channel positions does not change the node; configure sharing in Meshtastic if needed.")
                            Button(onClick = {
                                controlError = MeshtasticService.discardPositionBackup().exceptionOrNull()?.message
                            }) { Text("Discard saved channel positions") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    MeshtasticProfilePanel(
                        settings.meshtasticProfile, state.observedProfile, state.observedProfileIssue,
                        settings.meshtasticGroupChannelIndex, settings.meshtasticProfileError, onSaveProfile,
                    )
                }
            }
            2 -> Column(Modifier.weight(1f)) {
                TabRow(selectedTabIndex = selectedLog) {
                    logTabs.forEachIndexed { index, title ->
                        Tab(selectedLog == index, onClick = { selectedLog = index }, text = { Text(title) })
                    }
                }
                when (selectedLog) {
                    0 -> LazyColumn(Modifier.weight(1f)) {
                        item { Text("Observed/cached nodes; an entry does not prove a node is currently reachable.") }
                        items(state.nodes, key = { it.number }) { node ->
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(node.longName.ifBlank { node.id })
                                    Text("${node.id} ${node.shortName}")
                                    Text("Hardware model ${node.hardwareModel}")
                                    if (node.lastHeardSeconds > 0) {
                                        Text("Last heard: ${formatTime(node.lastHeardSeconds * 1_000L)}")
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        Text("Traffic exposed by the node API; not a complete RF capture.")
                        ExportLogButton("MESHTASTIC", onExportLog)
                        TransportLog(log, Modifier.weight(1f))
                    }
                    2 -> {
                        Text("Received broadcasts exposed by the node API; not a complete RF capture.")
                        ChannelMessageLog(channelLog, Modifier.weight(1f), ::meshtasticChannelIndex)
                    }
                }
            }
        }
    }
}

@Composable
private fun MeshtasticSendPanel(
    state: MeshtasticState,
    contacts: List<Contact>,
    onSendDirect: suspend (String, String, Int, String) -> Result<Unit>,
    onSendChannel: suspend (Int, String) -> Result<Unit>,
) {
    val eligible = contacts.filter {
        it.transport == ContactTransport.MESHTASTIC && it.enabled && it.verified &&
            it.reviewStatus == "APPROVED" && it.gatewayEnabled && it.messagingMode in setOf("DIRECT", "BOTH")
    }
    var selectedContactId by remember { mutableStateOf<String?>(null) }
    var broadcast by remember { mutableStateOf(false) }
    var contactMenuExpanded by remember { mutableStateOf(false) }
    var selectedChannel by remember { mutableStateOf<Int?>(null) }
    var text by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var sendResult by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val contact = eligible.firstOrNull { it.id == selectedContactId }
    val channel = if (broadcast) {
        state.channels.firstOrNull { it.index == selectedChannel }
    } else {
        state.channels.singleOrNull { it.role == "PRIMARY" }
    }
    val bytes = text.toByteArray(Charsets.UTF_8).size
    val recipientReady = broadcast || (contact != null &&
        contact.meshtasticNodeId != state.localNodeNumber?.let(::meshNodeId))
    val canSend = state.phase == "READY" && state.logError == null && recipientReady &&
        channel != null && text.isNotBlank() && bytes <= 233 && !busy
    LaunchedEffect(state.phase, contact, channel, broadcast) { confirming = false }
    Column(Modifier.fillMaxWidth()) {
        Text("Send mode", style = MaterialTheme.typography.titleSmall)
        RadioChoice("Direct contact", !broadcast) {
            if (!busy && broadcast) {
                broadcast = false
                selectedContactId = null
                selectedChannel = null
                sendResult = ""
            }
        }
        RadioChoice("Channel broadcast", broadcast) {
            if (!busy && !broadcast) {
                broadcast = true
                selectedContactId = null
                selectedChannel = null
                sendResult = ""
            }
        }
        if (!broadcast) {
            Text("Recipient", style = MaterialTheme.typography.titleSmall)
            if (eligible.isEmpty()) Text("Approve and enable a Meshtastic Individual/Both contact first.")
            Box {
                Button(
                    onClick = { contactMenuExpanded = true },
                    enabled = !busy && eligible.isNotEmpty(),
                ) {
                    Text(contact?.let { "@${it.ehnHandle} (${it.meshtasticNodeId})" } ?: "Select contact")
                }
                DropdownMenu(expanded = contactMenuExpanded, onDismissRequest = { contactMenuExpanded = false }) {
                    eligible.forEach { option ->
                        DropdownMenuItem(
                            text = { Text("${option.displayName} - @${option.ehnHandle} (${option.meshtasticNodeId})") },
                            onClick = {
                                selectedContactId = option.id
                                contactMenuExpanded = false
                            },
                        )
                    }
                }
            }
        } else {
            Text("One broadcast packet on the selected channel; no contact is required.")
        }
        if (broadcast) {
            Text("Broadcast channel", style = MaterialTheme.typography.titleSmall)
            state.channels.forEach {
                RadioChoice("${it.index}: ${it.name} (${it.role})", it.index == selectedChannel) {
                    if (!busy) selectedChannel = it.index
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(if (broadcast) "Channel message" else "Direct message") },
            enabled = !busy,
            isError = bytes > 233,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("$bytes / 233 UTF-8 bytes")
        if (state.phase != "READY") Text("Wait for the gateway to be READY.")
        if (!recipientReady) Text("Select a contact other than this gateway for a direct message.")
        if (channel == null) {
            Text(
                if (broadcast) "Select a channel."
                else "No unique primary channel is available. Reconnect and check the node configuration.",
            )
        }
        Text(sendResult.ifBlank { state.transmitStatus.orEmpty() })
        Button(onClick = { sendResult = ""; confirming = true }, enabled = canSend) {
            Text(if (broadcast) "Review channel broadcast" else "Review direct send")
        }
    }
    if (confirming && canSend) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(if (broadcast) "Broadcast one Meshtastic channel message" else "Transmit one Meshtastic direct message") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (broadcast) {
                        Text("To all nodes able to receive/decrypt this channel. This is not a direct message.")
                    } else {
                        Text("To @${contact?.ehnHandle}: ${contact?.meshtasticNodeId}")
                    }
                    Text("Channel ${channel.index}: ${channel.name} (${channel.role})")
                    Text(channel.encryption)
                    Text("$bytes UTF-8 bytes\n\n$text\n")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    busy = true
                    scope.launch {
                        try {
                            val result = if (broadcast) {
                                onSendChannel(channel.index, text)
                            } else {
                                val recipient = requireNotNull(contact)
                                onSendDirect(recipient.id, requireNotNull(recipient.meshtasticNodeId), channel.index, text)
                            }
                            sendResult = result.fold(
                                onSuccess = { "USB write completed." },
                                onFailure = { it.message.orEmpty().ifBlank { "Direct send failed." } },
                            )
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Transmit once") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun GatewayScreen(
    usbState: Kv4pState,
    stationAddress: String,
    autoAckEnabled: Boolean,
    addressee: String,
    message: String,
    transmitResult: String,
    onConnect: () -> Unit,
    onAutoAckEnabledChange: (Boolean) -> Unit,
    onAddresseeChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onPrepareTransmit: () -> Unit,
    latestPosition: PhonePosition?,
    positionStatus: String,
    positionRefreshing: Boolean,
    onRefreshPosition: () -> Unit,
    onBeaconPosition: (PhonePosition) -> Result<Unit>,
    aprsLog: List<Message>,
    onExportLog: suspend (String) -> String,
    stationSettings: StationSettings,
    onAprsTransmitEnabledChange: suspend (Boolean) -> Unit,
    onSaveRadioConfiguration: suspend (Kv4pRadioConfiguration) -> Unit,
) {
    var selectedSubtab by rememberSaveable { mutableStateOf(0) }
    val context = LocalContext.current
    val dao = remember(context) { GatewayDatabase.get(context).gatewayDao() }
    val fullLog by remember { dao.observeAprsTraffic(false) }.collectAsState(initial = emptyList())
    val positionLog by remember { dao.observeAprsTraffic(true) }.collectAsState(initial = emptyList())
    Column {
        TabRow(selectedTabIndex = selectedSubtab) {
            Tab(
                selected = selectedSubtab == 0,
                onClick = { selectedSubtab = 0 },
                text = { Text("Status") },
            )
            Tab(
                selected = selectedSubtab == 1,
                onClick = { selectedSubtab = 1 },
                text = { Text("APRS") },
            )
            if (stationSettings.aprsDeviceMode == "KV4P" && usbState.radioProfileDetected) {
                Tab(
                    selected = selectedSubtab == 2,
                    onClick = { selectedSubtab = 2 },
                    text = { Text("Radio") },
                )
            }
            Tab(
                selected = selectedSubtab == 3,
                onClick = { selectedSubtab = 3 },
                text = { Text("Logs") },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        if (selectedSubtab == 0) {
            GatewayStatusScreen(
                usbState = usbState,
                stationAddress = stationAddress,
                onConnect = onConnect,
                latestPosition = latestPosition,
                positionStatus = positionStatus,
                positionRefreshing = positionRefreshing,
                onRefreshPosition = onRefreshPosition,
                onBeaconPosition = onBeaconPosition,
                genericKiss = stationSettings.aprsDeviceMode == "GENERIC_KISS",
            )
        } else if (selectedSubtab == 1) {
            AprsGatewayScreen(
                usbState = usbState,
                autoAckEnabled = autoAckEnabled,
                addressee = addressee,
                message = message,
                transmitResult = transmitResult,
                onAutoAckEnabledChange = onAutoAckEnabledChange,
                onAddresseeChange = onAddresseeChange,
                onMessageChange = onMessageChange,
                onPrepareTransmit = onPrepareTransmit,
                aprsTransmitEnabled = stationSettings.aprsTransmitEnabled,
                onAprsTransmitEnabledChange = onAprsTransmitEnabledChange,
                genericKiss = stationSettings.aprsDeviceMode == "GENERIC_KISS",
            )
        } else if (selectedSubtab == 2 && stationSettings.aprsDeviceMode == "KV4P" && usbState.radioProfileDetected) {
            Kv4pRadioScreen(
                usbState = usbState,
                expected = stationSettings.radioConfiguration(),
                onSave = onSaveRadioConfiguration,
            )
        } else {
            AprsLogViews(fullLog, positionLog, aprsLog, onExportLog, Modifier.weight(1f))
        }

    }
}

@Composable
internal fun AprsLogViews(
    fullLog: List<Message>, positionLog: List<Message>, messageLog: List<Message>,
    onExportLog: suspend (String) -> String, modifier: Modifier = Modifier,
) {
    var selectedLog by rememberSaveable { mutableStateOf(2) }
    Column(modifier) {
        TabRow(selectedTabIndex = selectedLog) {
            listOf("Full", "Position", "Messages").forEachIndexed { index, title ->
                Tab(selectedLog == index, onClick = { selectedLog = index }, text = { Text(title) })
            }
        }
        val log = when (selectedLog) {
            0 -> fullLog
            1 -> positionLog
            else -> messageLog
        }
        val export = when (selectedLog) {
            0 -> "APRS_FRAMES"
            1 -> "APRS_POSITIONS"
            else -> "APRS"
        }
        if (selectedLog != 2) Text("Decoded frames visible to the app; not a complete RF capture.")
        ExportLogButton(export, onExportLog)
        TransportLog(log, Modifier.weight(1f), showDirection = true)
    }
}

private fun StationSettings.radioConfiguration() = Kv4pRadioConfiguration(
    txFrequencyMhz = radioTxFrequencyMhz,
    rxFrequencyMhz = radioRxFrequencyMhz,
    bandwidth = radioBandwidth,
    ctcssTx = radioCtcssTx,
    ctcssRx = radioCtcssRx,
    squelch = radioSquelch,
    highPower = radioHighPower,
    rssiEnabled = radioRssiEnabled,
    preFilter = radioPreFilter,
    highPassFilter = radioHighPassFilter,
    lowPassFilter = radioLowPassFilter,
    txAllowed = radioTxAllowed,
    statusReportsEnabled = radioStatusReportsEnabled,
)

@Composable
private fun Kv4pRadioScreen(
    usbState: Kv4pState,
    expected: Kv4pRadioConfiguration,
    onSave: suspend (Kv4pRadioConfiguration) -> Unit,
) {
    val state = usbState.radio
    var txFrequency by remember(expected.txFrequencyMhz) {
        mutableStateOf(expected.txFrequencyMhz.toString())
    }
    var rxFrequency by remember(expected.rxFrequencyMhz) {
        mutableStateOf(expected.rxFrequencyMhz.toString())
    }
    var bandwidth by remember(expected.bandwidth) { mutableStateOf(expected.bandwidth.toString()) }
    var txCtcss by remember(expected.ctcssTx) { mutableStateOf(expected.ctcssTx.toString()) }
    var rxCtcss by remember(expected.ctcssRx) { mutableStateOf(expected.ctcssRx.toString()) }
    var squelch by remember(expected.squelch) { mutableStateOf(expected.squelch.toString()) }
    var highPower by remember(expected.highPower) { mutableStateOf(expected.highPower) }
    var txAllowed by remember(expected.txAllowed) { mutableStateOf(expected.txAllowed) }
    var configurationResult by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Text("KV4P Radio", style = MaterialTheme.typography.titleLarge)
        Text(
            if (state.supported) {
                "KV4P control protocol identified"
            } else {
                "USB KV4P profile detected; firmware status pending or unsupported"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Startup is TX-blocked until a fresh DeviceState matches the stored gateway " +
                "configuration. A mismatch is automatically applied and sequence-confirmed.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "TX safety: ${usbState.radioReadiness}",
            color = if (usbState.radioReadiness == Kv4pRadioReadiness.READY) {
                Color(0xFF148A45)
            } else {
                Color(0xFFC9362B)
            },
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(usbState.radioValidationDetail, style = MaterialTheme.typography.bodySmall)
        Text("Device: ${state.deviceName ?: "not reported"}")
        Text(
            "Chip ID: " +
                (state.chipId?.let { "0x${it.toString(16).uppercase()}" } ?: "not reported"),
        )
        Text("Firmware: ${state.firmwareVersion ?: "unknown"}")
        Text("Protocol: ${state.protocolVersion ?: "unknown"}")
        Text(
            "RF range: ${state.minFrequencyMhz ?: "-"} – " +
                "${state.maxFrequencyMhz ?: "-"} MHz",
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text("TX frequency: ${state.txFrequencyMhz ?: "unknown"} MHz")
        Text("RX frequency: ${state.rxFrequencyMhz ?: "unknown"} MHz")
        Text(
            "Bandwidth: " + when (state.bandwidth) {
                0 -> "12.5 kHz"
                1 -> "25 kHz"
                null -> "unknown"
                else -> "value ${state.bandwidth}"
            },
        )
        Text("Squelch: ${state.squelch ?: "unknown"}")
        Text("TX CTCSS: ${state.ctcssTx ?: "unknown"}")
        Text("RX CTCSS: ${state.ctcssRx ?: "unknown"}")
        Text("KV4P TX allowed: ${state.txAllowed}")
        Text("Radio config valid: ${state.radioConfigValid}")
        Text("High power: ${state.highPower}")
        Text("RSSI reporting: ${state.rssiEnabled}")
        Text("Pre filter: ${state.preFilter}")
        Text("High-pass filter: ${state.highPassFilter}")
        Text("Low-pass filter: ${state.lowPassFilter}")
        Text("TX active: ${state.txActive}")
        Text("Squelched: ${state.squelched}")
        Text("RSSI: ${state.rssi ?: "unknown"}")
        Text("Applied sequence: ${state.appliedSequence ?: "none"}")
        Text("Last error: ${state.lastError ?: "none"}")
        Spacer(modifier = Modifier.height(20.dp))
        Text("Stored gateway radio configuration", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = txFrequency,
            onValueChange = { txFrequency = it },
            label = { Text("TX frequency MHz") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = rxFrequency,
            onValueChange = { rxFrequency = it },
            label = { Text("RX frequency MHz") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = bandwidth,
            onValueChange = { bandwidth = it },
            label = { Text("Bandwidth: 0=12.5 kHz, 1=25 kHz") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = txCtcss,
            onValueChange = { txCtcss = it },
            label = { Text("TX CTCSS index (0=off)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = rxCtcss,
            onValueChange = { rxCtcss = it },
            label = { Text("RX CTCSS index (0=off)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = squelch,
            onValueChange = { squelch = it },
            label = { Text("Squelch (0-255)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("High power", modifier = Modifier.weight(1f))
            Switch(checked = highPower, onCheckedChange = { highPower = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("KV4P TX allowed", modifier = Modifier.weight(1f))
            Switch(checked = txAllowed, onCheckedChange = { txAllowed = it })
        }
        Button(
            onClick = {
                scope.launch {
                    configurationResult = runCatching {
                        onSave(
                            expected.copy(
                                txFrequencyMhz = txFrequency.toFloat(),
                                rxFrequencyMhz = rxFrequency.toFloat(),
                                bandwidth = bandwidth.toInt(),
                                ctcssTx = txCtcss.toInt(),
                                ctcssRx = rxCtcss.toInt(),
                                squelch = squelch.toInt(),
                                highPower = highPower,
                                txAllowed = txAllowed,
                                statusReportsEnabled = true,
                            ),
                        )
                    }.exceptionOrNull()?.message
                        ?: "Saved. TX remains blocked until KV4P confirms the values."
                }
            },
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text("Save and apply safely")
        }
        if (configurationResult.isNotBlank()) Text(configurationResult)
        Text(
            "Saving changes the stored baseline. EHN automatically applies a complete snapshot " +
                "and permits TX only after a matching DeviceState sequence is received.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun GatewayStatusScreen(
    usbState: Kv4pState,
    stationAddress: String,
    onConnect: () -> Unit,
    latestPosition: PhonePosition?,
    positionStatus: String,
    positionRefreshing: Boolean,
    onRefreshPosition: () -> Unit,
    onBeaconPosition: (PhonePosition) -> Result<Unit>,
    genericKiss: Boolean,
) {
    var positionResult by remember { mutableStateOf("") }
    Column {
        Text(
            text = "Station: $stationAddress · Manual TX confirmation required",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text("${if (genericKiss) "USB KISS" else "KV4P"}: ${usbState.connection}", style = MaterialTheme.typography.titleMedium)
        Text(usbState.detail, style = MaterialTheme.typography.bodyMedium)
        if (genericKiss) {
            Text("Generic KISS: radio TX and RX configuration is not verified.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                "Radio TX safety: ${usbState.radioReadiness} — ${usbState.radioValidationDetail}",
                style = MaterialTheme.typography.bodySmall,
                color = if (usbState.radioReadiness == Kv4pRadioReadiness.READY) {
                    Color(0xFF148A45)
                } else {
                    Color(0xFFC9362B)
                },
            )
        }
        Text(
            "Packets: ${usbState.packetsReceived} · Decode errors: ${usbState.decodeErrors}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (usbState.lastPacket.isNotBlank()) {
            Text(
                usbState.lastPacket,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Text(
            if (genericKiss) {
                "After USB detachment or process restart, select the device again in Settings."
            } else {
                "Gateway connection is attempted automatically."
            },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 16.dp),
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text("Phone position", style = MaterialTheme.typography.titleMedium)
        PhonePositionStatus(latestPosition, positionStatus, positionRefreshing, onRefreshPosition, showRefresh = false)
        Button(
            onClick = {
                latestPosition?.let {
                    positionResult = onBeaconPosition(it).fold(
                        onSuccess = { "Position submitted to gateway." },
                        onFailure = { error -> "Beacon blocked: ${error.message}" },
                    )
                }
            },
            enabled = latestPosition != null,
        ) {
            Text("Beacon now")
        }
        if (positionResult.isNotBlank()) Text(positionResult)
    }
}

@Composable
private fun PhonePositionStatus(
    position: PhonePosition?,
    status: String,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    showRefresh: Boolean = true,
) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(position) {
        while (position != null) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    Text(status, style = MaterialTheme.typography.bodySmall)
    if (position == null) {
        Text("No phone location fix available.")
    } else {
        Text("%.5f, %.5f".format(Locale.US, position.latitude, position.longitude))
        val accuracy = if (position.accuracyMeters == Float.MAX_VALUE) "unknown" else "${position.accuracyMeters.toInt()} m"
        Text(
            "${position.ageMinutes(now)} minutes old · accuracy $accuracy · ${position.provider}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (showRefresh) {
        Button(onClick = onRefresh, enabled = !refreshing) { Text(if (refreshing) "Refreshing..." else "Refresh GPS") }
    }
}

@Composable
private fun AprsGatewayScreen(
    usbState: Kv4pState,
    autoAckEnabled: Boolean,
    addressee: String,
    message: String,
    transmitResult: String,
    onAutoAckEnabledChange: (Boolean) -> Unit,
    onAddresseeChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onPrepareTransmit: () -> Unit,
    aprsTransmitEnabled: Boolean,
    onAprsTransmitEnabledChange: suspend (Boolean) -> Unit,
    genericKiss: Boolean,
) {
    val scope = rememberCoroutineScope()
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "APRS Transmit Enabled",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (aprsTransmitEnabled && genericKiss) {
                        "Enabled; TNC and radio configuration are not verified"
                    } else if (aprsTransmitEnabled) {
                        "Operator preference enabled; radio validation still gates actual TX"
                    } else {
                        "Disabled: all APRS transmissions blocked"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = aprsTransmitEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { onAprsTransmitEnabledChange(enabled) }
                },
            )
        }
        Text(
            if (genericKiss) "Active gateway: APRS / Generic USB KISS" else "Active gateway: APRS / KV4P Serial KISS",
            style = MaterialTheme.typography.titleMedium,
        )
        if (!genericKiss) {
            Text("115200 baud · 8-N-1 · KISS port 0")
            Text(
                "Stored Radio configuration is applied and verified automatically at startup.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 16.dp),
        ) {
            Text("Automatic APRS ACKs", modifier = Modifier.padding(end = 12.dp))
            Switch(
                checked = autoAckEnabled,
                onCheckedChange = onAutoAckEnabledChange,
            )
        }
        Text(
            if (genericKiss) {
                "APRS Transmit Enabled permits messages, automatic ACKs and scheduled beacons. Radio settings are not verified."
            } else {
                "Actual transmission requires APRS Transmit Enabled plus Radio safety state READY."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Send APRS message",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 24.dp),
        )
        OutlinedTextField(
            value = addressee,
            onValueChange = onAddresseeChange,
            label = { Text("APRS addressee") },
            singleLine = true,
            modifier = Modifier.padding(top = 8.dp),
        )
        OutlinedTextField(
            value = message,
            onValueChange = onMessageChange,
            label = { Text("Message") },
            singleLine = true,
        )
        Button(
            onClick = onPrepareTransmit,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("Prepare one controlled TX")
        }
        if (transmitResult.isNotBlank()) {
            Text(transmitResult, modifier = Modifier.padding(top = 8.dp))
        }
        if (usbState.connection != "Receiving") {
            Text(
                "Gateway status: ${usbState.connection}. Automatic connection is active.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun PlaceholderScreen(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ContactsScreen(
    contacts: List<Contact>,
    activeGateway: String,
    onSaveContact: suspend (Contact) -> Unit,
    onUpdateContact: suspend (Contact) -> Unit,
    onDeleteContact: suspend (Contact) -> Unit,
) {
    var selectedContact by remember { mutableStateOf<Contact?>(null) }
    var editingNew by remember { mutableStateOf(false) }
    if (selectedContact != null || editingNew) {
        ContactEditor(
            contact = selectedContact,
            onCancel = {
                selectedContact = null
                editingNew = false
            },
            onSaveNew = onSaveContact,
            onUpdate = onUpdateContact,
            onDelete = onDeleteContact,
            onFinished = {
                selectedContact = null
                editingNew = false
            },
            activeGateway = activeGateway,
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Button(
            onClick = {
                selectedContact = null
                editingNew = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Add contact")
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            items(contacts.filter { it.isVisibleForGateway(activeGateway) }, key = Contact::id) { contact ->
                val context = LocalContext.current
                val rule by remember(contact.id) {
                    GatewayDatabase.get(context).gatewayDao().observeMovementRule(contact.id)
                }.collectAsState(initial = null)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { selectedContact = contact },
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(contact.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "@${contact.ehnHandle} - ${contact.transport.label}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        rule?.lastAlertAt?.let {
                            Text("Movement reported: ${rule?.lastAlertDistanceMeters} m, ${formatTime(it)}")
                        }
                        if (contact.reviewStatus != "APPROVED") {
                            Text(
                                contact.reviewStatus.replace('_', ' ').lowercase(),
                                color = Color(0xFFE87500),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ContactEditor(
    contact: Contact?,
    onCancel: () -> Unit,
    onSaveNew: suspend (Contact) -> Unit,
    onUpdate: suspend (Contact) -> Unit,
    onDelete: suspend (Contact) -> Unit,
    onFinished: () -> Unit,
    activeGateway: String,
) {
    var displayName by remember(contact?.id) { mutableStateOf(contact?.displayName.orEmpty()) }
    var ehnHandle by remember(contact?.id) { mutableStateOf(contact?.ehnHandle.orEmpty()) }
    var messagingMode by remember(contact?.id) { mutableStateOf(contact?.messagingMode ?: "BOTH") }
    val availableTransports = ContactTransport.entries.filter {
        it == ContactTransport.SMS || it.name == activeGateway
    }
    var transport by remember(contact?.id, activeGateway) {
        mutableStateOf(contact?.transport ?: availableTransports.last())
    }
    var aprsAddress by remember(contact?.id) { mutableStateOf(contact?.aprsAddress.orEmpty()) }
    var smsNumber by remember(contact?.id) { mutableStateOf(contact?.smsNumber.orEmpty()) }
    var meshtasticNodeId by remember(contact?.id) { mutableStateOf(contact?.meshtasticNodeId.orEmpty()) }
    var meshCorePublicKey by remember(contact?.id) { mutableStateOf(contact?.meshCorePublicKey.orEmpty()) }
    var rcsName by remember(contact?.id) { mutableStateOf(contact?.rcsName.orEmpty()) }
    var enabled by remember(contact?.id) { mutableStateOf(contact?.enabled ?: true) }
    var positionEnabled by remember(contact?.id) { mutableStateOf(contact?.positionEnabled ?: false) }
    var requestsEnabled by remember(contact?.id) { mutableStateOf(contact?.meshCorePollingEnabled ?: false) }
    var requestInterval by remember(contact?.id) { mutableStateOf(contact?.meshCorePollingIntervalMinutes ?: 10) }
    var movementEnabled by remember(contact?.id) { mutableStateOf(false) }
    var movementThreshold by remember(contact?.id) { mutableStateOf("100") }
    var movementMessage by remember(contact?.id) { mutableStateOf("") }
    var allowUnknownFix by remember(contact?.id) { mutableStateOf(false) }
    var allowUnknownPrecision by remember(contact?.id) { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lastPosition by remember(contact?.id) {
        GatewayDatabase.get(context).gatewayDao().observeParticipantPosition(contact?.id.orEmpty())
    }.collectAsState(initial = null)
    val liveContact by remember(contact?.id) {
        GatewayDatabase.get(context).gatewayDao().observeContact(contact?.id.orEmpty())
    }.collectAsState(initial = contact)
    val movementRule by remember(contact?.id) {
        GatewayDatabase.get(context).gatewayDao().observeMovementRule(contact?.id.orEmpty())
    }.collectAsState(initial = null)
    val movementAction by remember(contact?.id) {
        GatewayDatabase.get(context).gatewayDao().observeLatestMovementAction(contact?.id.orEmpty())
    }.collectAsState(initial = null)
    LaunchedEffect(movementRule?.configuredAt) {
        movementEnabled = movementRule?.enabled == true
        movementThreshold = (movementRule?.thresholdMeters ?: 100).toString()
        movementMessage = movementRule?.message.orEmpty()
        allowUnknownFix = movementRule?.allowUnknownFixTime == true
        allowUnknownPrecision = movementRule?.allowUnknownPrecision == true
    }
    LaunchedEffect(liveContact?.meshCoreRequestsEnabledAt, liveContact?.meshCorePollingEnabled) {
        if (liveContact?.meshCoreRequestsEnabledAt != contact?.meshCoreRequestsEnabledAt ||
            liveContact?.meshCorePollingEnabled != contact?.meshCorePollingEnabled
        ) {
            requestsEnabled = liveContact?.meshCorePollingEnabled == true
        }
    }
    val endpoint = when (transport) {
        ContactTransport.SMS -> smsNumber
        ContactTransport.APRS -> aprsAddress
        ContactTransport.MESHTASTIC -> meshtasticNodeId
        ContactTransport.MESHCORE -> meshCorePublicKey
    }
    fun editedContact(approve: Boolean = false): Contact {
        require(displayName.isNotBlank() && ehnHandle.isNotBlank()) {
            "Complete contact name and EHN identity."
        }
        val now = System.currentTimeMillis()
        val original = contact ?: Contact(
            id = newId("contact"),
            displayName = displayName.trim(),
            verified = true,
            createdAt = now,
            updatedAt = now,
        )
        return original.copy(
            displayName = displayName.trim(),
            ehnHandle = ehnHandle.trim().lowercase(),
            messagingMode = messagingMode,
            enabled = if (approve) true else enabled,
            verified = if (approve) true else original.verified,
            reviewStatus = if (approve) "APPROVED" else original.reviewStatus,
            groupEnabled = messagingMode != "DIRECT",
            positionEnabled = transport in setOf(ContactTransport.APRS, ContactTransport.MESHTASTIC, ContactTransport.MESHCORE) && positionEnabled,
            meshCoreRequestsEnabled = transport == ContactTransport.MESHCORE && positionEnabled && requestsEnabled,
            meshCoreRequestsEnabledAt = liveContact?.meshCoreRequestsEnabledAt,
            meshCorePollingEnabled = transport == ContactTransport.MESHCORE && positionEnabled && requestsEnabled,
            meshCorePollingIntervalMinutes = requestInterval,
            updatedAt = now,
        ).withTransportEndpoint(transport, endpoint, rcsName)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Enabled for messaging", modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Contact name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ehnHandle,
            onValueChange = { ehnHandle = it },
            label = { Text("EHN identity (@handle)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text("Messaging mode", modifier = Modifier.padding(top = 12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RadioChoice("Individual", messagingMode == "DIRECT") { messagingMode = "DIRECT" }
            RadioChoice("Group", messagingMode == "GROUP") { messagingMode = "GROUP" }
            RadioChoice("Both", messagingMode == "BOTH") { messagingMode = "BOTH" }
        }
        Text("Contact transport", modifier = Modifier.padding(top = 12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            availableTransports.forEach { option ->
                RadioChoice(option.label, transport == option) { transport = option }
            }
        }
        OutlinedTextField(
            value = endpoint,
            onValueChange = {
                when (transport) {
                    ContactTransport.SMS -> smsNumber = it
                    ContactTransport.APRS -> aprsAddress = it
                    ContactTransport.MESHTASTIC -> meshtasticNodeId = it
                    ContactTransport.MESHCORE -> meshCorePublicKey = it
                }
            },
            label = {
                Text(
                    when (transport) {
                        ContactTransport.SMS -> "SMS number"
                        ContactTransport.APRS -> "APRS callsign/SSID"
                        ContactTransport.MESHTASTIC -> "Meshtastic node ID (!1234abcd)"
                        ContactTransport.MESHCORE -> "MeshCore node public key (64 hex characters)"
                    },
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        if (transport == ContactTransport.MESHTASTIC) {
            Text(
                "Use the node ID shown under Gateway > Logs > Nodes. Approved contacts can be tested under Gateway > Status > Send.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (transport == ContactTransport.MESHCORE) {
            Text("Independently verify the public key and EHN identity before saving or approving.")
        }
        if (transport in setOf(ContactTransport.APRS, ContactTransport.MESHTASTIC, ContactTransport.MESHCORE) && contact != null) {
            val label = "Collect ${transport.label} positions"
            val endpointUnchanged = when (transport) {
                ContactTransport.APRS -> aprsAddress.trim().uppercase() == contact.aprsAddress
                ContactTransport.MESHTASTIC -> meshtasticNodeId.trim().lowercase() == contact.meshtasticNodeId
                ContactTransport.MESHCORE -> meshCorePublicKey.trim().lowercase() == contact.meshCorePublicKey
                else -> false
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Text(label, modifier = Modifier.weight(1f))
                Switch(
                    checked = positionEnabled,
                    onCheckedChange = { positionEnabled = it },
                    modifier = Modifier.semantics { contentDescription = label },
                )
            }
            Text(
                when (transport) {
                    ContactTransport.APRS -> "Changing the callsign turns position collection off."
                    ContactTransport.MESHTASTIC -> "Changing the node ID turns position collection off."
                    ContactTransport.MESHCORE -> "Changing the public key turns position collection off."
                    else -> ""
                },
            )
            if (positionEnabled && endpointUnchanged) {
                val observation = lastPosition
                if (observation == null) {
                    Text("No position received.")
                } else {
                    ParticipantPositionSummary(transport, observation)
                }
            }
            if (endpointUnchanged) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) {
                    Text("Movement alert", modifier = Modifier.weight(1f))
                    Switch(
                        checked = movementEnabled && positionEnabled,
                        onCheckedChange = { movementEnabled = it },
                        enabled = positionEnabled && enabled && contact.verified && contact.reviewStatus == "APPROVED",
                    )
                }
                if (!contact.verified || contact.reviewStatus != "APPROVED") {
                    Text("Approve and verify this contact before enabling movement alerts.")
                }
                if (movementEnabled && positionEnabled) {
                    OutlinedTextField(
                        value = movementThreshold, onValueChange = { movementThreshold = it },
                        label = { Text("Movement threshold in metres (25–5000)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = movementMessage, onValueChange = { movementMessage = it },
                        label = { Text("Movement message (@contact or &group)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Allow reports with unknown fix time", modifier = Modifier.weight(1f))
                        Switch(checked = allowUnknownFix, onCheckedChange = { allowUnknownFix = it })
                    }
                    Text("Receipt time does not establish when the position was fixed.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Allow reports with unknown accuracy", modifier = Modifier.weight(1f))
                        Switch(checked = allowUnknownPrecision, onCheckedChange = { allowUnknownPrecision = it })
                    }
                    Text("Unknown accuracy can cause false movement alerts.")
                    if (movementRule != null && movementRule?.message.isNullOrBlank() && movementMessage.isBlank()) {
                        Text("Existing local-only alert; add a message to enable sending.")
                    }
                    movementRule?.lastAlertAt?.let {
                        Text("Movement reported: ${movementRule?.lastAlertDistanceMeters} m, ${formatTime(it)}")
                    }
                    movementAction?.let { action ->
                        val deliveries by remember(action.id) {
                            GatewayDatabase.get(context).gatewayDao().observeProximityDeliveries(action.id)
                        }.collectAsState(initial = emptyList())
                        Text("Latest automatic message: ${action.state.lowercase().replaceFirstChar { it.uppercase() }}")
                        action.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        deliveries.forEach { delivery ->
                            Text(
                                "${delivery.transport} ${delivery.address}: ${delivery.state}" +
                                    (delivery.detail?.let { " - $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            if (transport == ContactTransport.MESHCORE) {
                MeshCorePositionRequestControls(
                    requestsEnabled && positionEnabled,
                    positionEnabled && enabled && endpointUnchanged && contact.verified && contact.reviewStatus == "APPROVED",
                    requestInterval, liveContact?.meshCoreRequestStatus,
                    onEnabledChange = { requestsEnabled = it },
                    onIntervalChange = { requestInterval = it },
                )
            }
            if (endpointUnchanged && contact.positionEnabled && contact.enabled && contact.gatewayEnabled &&
                contact.verified && contact.reviewStatus == "APPROVED"
            ) {
                Text("Save changes to position permissions before editing proximity rules.")
                ProximityRulesScreen(contactId = contact.id)
            }
        }
        if (transport == ContactTransport.SMS) {
            OutlinedTextField(
                value = rcsName,
                onValueChange = { rcsName = it },
                label = { Text("RCS sender name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                scope.launch {
                    error = runCatching {
                        val edited = editedContact()
                        withContext(Dispatchers.IO) {
                            if (contact == null) {
                                onSaveNew(edited)
                            } else {
                                val db = GatewayDatabase.get(context)
                                db.withTransaction {
                                    onUpdate(edited)
                                    if (edited.positionEnabled && edited.enabled &&
                                        edited.verified && edited.reviewStatus == "APPROVED" &&
                                        edited.transport == contact.transport &&
                                        edited.transportAddress == contact.transportAddress
                                    ) {
                                        val threshold = if (movementEnabled) {
                                            requireNotNull(movementThreshold.toIntOrNull()) {
                                                "Enter a movement threshold in metres."
                                            }
                                        } else 100
                                        if (movementEnabled && (movementRule == null || !movementRule?.message.isNullOrBlank())) {
                                            require(movementMessage.isNotBlank()) { "Enter a movement message." }
                                        }
                                        db.gatewayDao().configureMovementRule(
                                            edited.id, movementEnabled, threshold, allowUnknownFix,
                                            allowUnknownPrecision, movementRule?.configuredAt, movementMessage,
                                        )
                                    }
                                }
                            }
                        }
                    }.fold(
                        onSuccess = { "" },
                        onFailure = { it.message.orEmpty().ifBlank { "Could not save contact." } },
                    )
                    if (error.isBlank()) {
                        onFinished()
                    }
                }
            },
            enabled = displayName.isNotBlank() &&
                ehnHandle.isNotBlank() &&
                endpoint.isNotBlank(),
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
        ) {
            Text(if (contact == null) "Save contact" else "Save changes")
        }
        if (contact != null) {
            Row {
                Button(onClick = onCancel) { Text("Cancel") }
                if (contact.reviewStatus != "APPROVED") {
                    Button(
                        onClick = {
                            scope.launch {
                                error = runCatching {
                                    val edited = editedContact(approve = true)
                                    withContext(Dispatchers.IO) {
                                        onUpdate(edited)
                                    }
                                }.fold(
                                    onSuccess = { "" },
                                    onFailure = { it.message.orEmpty().ifBlank { "Could not approve contact." } },
                                )
                                if (error.isBlank()) onFinished()
                            }
                        },
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Text("Approve")
                    }
                }
                Button(
                    onClick = {
                        scope.launch {
                            error = runCatching {
                                withContext(Dispatchers.IO) { onDelete(contact) }
                            }.fold(
                                onSuccess = { "" },
                                onFailure = { it.message.orEmpty().ifBlank { "Could not delete contact." } },
                            )
                            if (error.isBlank()) onFinished()
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Text("Delete")
                }
            }
        } else {
            Button(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
internal fun MeshCorePositionRequestControls(
    enabled: Boolean,
    available: Boolean,
    intervalMinutes: Int,
    status: String?,
    onEnabledChange: (Boolean) -> Unit,
    onIntervalChange: (Int) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("Enable position requests", modifier = Modifier.weight(1f))
        Switch(
            checked = enabled, onCheckedChange = onEnabledChange, enabled = available,
            modifier = Modifier.semantics { contentDescription = "Enable position requests" },
        )
    }
    Text("Enable only with the participant's agreement and compatible location telemetry. Save changes to apply.")
    if (enabled) {
        Text("Position request interval")
        Box {
            Button(onClick = { menuOpen = true }) { Text("$intervalMinutes minutes") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                StationSettingsStore.SUPPORTED_INTERVALS.forEach { minutes ->
                    DropdownMenuItem(text = { Text("$minutes minutes") }, onClick = {
                        onIntervalChange(minutes)
                        menuOpen = false
                    })
                }
            }
        }
    }
    status?.let { Text(it) }
}

@Composable
private fun RadioChoice(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(timestamp))

