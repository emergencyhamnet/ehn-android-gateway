package org.emergencyham.androidgateway.settings

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.emergencyham.androidgateway.aprs.normalizeAprsAddress
import com.google.protobuf.InvalidProtocolBufferException
import org.emergencyham.androidgateway.gateways.meshtastic.IntendedMeshtasticConfiguration
import org.emergencyham.androidgateway.gateways.meshcore.MeshCorePhonePositionRecord
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreConfiguration
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreExpectedGroupKey

private val Context.stationSettingsStore by preferencesDataStore("station_settings")

data class StationSettings(
    val stationAddress: String = "N2DH-5",
    val defaultGroup: String = "",
    val positionBeaconEnabled: Boolean = false,
    val positionBeaconIntervalMinutes: Int = 10,
    val stalePositionMinutes: Int = 30,
    val positionSharingConfirmed: Boolean = false,
    val activeGateway: String = "APRS",
    val smsLogEnabled: Boolean = true,
    val gatewayLogEnabled: Boolean = true,
    val dailyLogExportEnabled: Boolean = false,
    val logRetentionDays: Int = 30,
    val aprsTransmitEnabled: Boolean = false,
    val aprsDeviceMode: String = "KV4P",
    val genericKissBaud: Int = 9600,
    val genericKissPort: Int = 0,
    val genericKissDataBits: Int = 8,
    val genericKissStopBits: Int = 1,
    val genericKissParity: Int = 0,
    val radioTxFrequencyMhz: Float = 144.390f,
    val radioRxFrequencyMhz: Float = 144.390f,
    val radioBandwidth: Int = 1,
    val radioCtcssTx: Int = 0,
    val radioCtcssRx: Int = 0,
    val radioSquelch: Int = 0,
    val radioHighPower: Boolean = true,
    val radioRssiEnabled: Boolean = false,
    val radioPreFilter: Boolean = false,
    val radioHighPassFilter: Boolean = false,
    val radioLowPassFilter: Boolean = false,
    val radioTxAllowed: Boolean = true,
    val radioStatusReportsEnabled: Boolean = true,
    val meshtasticGroupChannelIndex: Int = 1,
    val meshCoreGroupChannelIndex: Int? = null,
    val meshCoreExpectedGroupKey: MeshCoreExpectedGroupKey? = null,
    val meshCoreExpectedGroupKeyError: String? = null,
    val meshtasticUsbVendorId: Int? = null,
    val meshtasticUsbProductId: Int? = null,
    val meshCoreUsbVendorId: Int? = null,
    val meshCoreUsbProductId: Int? = null,
    val meshtasticProfile: IntendedMeshtasticConfiguration? = null,
    val meshtasticProfileError: String? = null,
    val meshCoreProfile: MeshCoreConfiguration? = null,
    val meshCoreProfileError: String? = null,
    val meshtasticPhonePositionEnabled: Boolean = false,
    val meshCorePhonePositionEnabled: Boolean = false,
    val meshCoreScheduledAdvertEnabled: Boolean = false,
    val meshCoreAdvertIntervalMinutes: Int = 10,
    val gatewayEhnHandles: Map<String, String> = emptyMap(),
) {
    val gatewayEhnHandle: String
        get() = if (activeGateway == "APRS") stationAddress else gatewayEhnHandles[activeGateway].orEmpty()
}

class StationSettingsStore(private val context: Context) {
    val settings: Flow<StationSettings> = context.stationSettingsStore.data.map { preferences ->
        val savedProfile = preferences[Keys.MESHTASTIC_PROFILE]
        var profileError: String? = null
        val profile = if (savedProfile == null) null else try {
            IntendedMeshtasticConfiguration.decode(savedProfile)
        } catch (_: IllegalArgumentException) {
            profileError = "Stored Meshtastic profile is invalid. Save it again."
            null
        } catch (_: InvalidProtocolBufferException) {
            profileError = "Stored Meshtastic profile is invalid. Save it again."
            null
        }
        val savedMeshCoreProfile = preferences[Keys.MESHCORE_PROFILE]
        var meshCoreProfileError: String? = null
        val meshCoreProfile = if (savedMeshCoreProfile == null) null else try {
            MeshCoreConfiguration.decode(savedMeshCoreProfile)
        } catch (_: IllegalArgumentException) {
            meshCoreProfileError = "Stored MeshCore profile is invalid. Save it again."
            null
        }
        val savedMeshCoreGroupKey = preferences[Keys.MESHCORE_EXPECTED_GROUP_KEY]
        var meshCoreExpectedGroupKeyError: String? = null
        val meshCoreExpectedGroupKey = if (savedMeshCoreGroupKey == null) null else try {
            MeshCoreExpectedGroupKey.decode(savedMeshCoreGroupKey)
        } catch (_: IllegalArgumentException) {
            meshCoreExpectedGroupKeyError = "Stored MeshCore group key is invalid. Save it again."
            null
        }

        StationSettings(
            stationAddress = preferences[Keys.STATION_ADDRESS] ?: "N2DH-5",
            defaultGroup = preferences[Keys.DEFAULT_GROUP].orEmpty(),
            positionBeaconEnabled = preferences[Keys.POSITION_BEACON_ENABLED] ?: false,
            positionBeaconIntervalMinutes = preferences[Keys.POSITION_INTERVAL_MINUTES] ?: 10,
            stalePositionMinutes = preferences[Keys.STALE_POSITION_MINUTES] ?: 30,
            positionSharingConfirmed = preferences[Keys.POSITION_SHARING_CONFIRMED] ?: false,
            activeGateway = preferences[Keys.ACTIVE_GATEWAY] ?: "APRS",
            smsLogEnabled = preferences[Keys.SMS_LOG_ENABLED] ?: true,
            gatewayLogEnabled = readGatewayLogEnabled(preferences),
            dailyLogExportEnabled = preferences[Keys.DAILY_LOG_EXPORT_ENABLED] ?: false,
            logRetentionDays = preferences[Keys.LOG_RETENTION_DAYS] ?: 30,
            aprsTransmitEnabled = readAprsTransmitEnabled(preferences),
            aprsDeviceMode = preferences[Keys.APRS_DEVICE_MODE] ?: "KV4P",
            genericKissBaud = preferences[Keys.GENERIC_KISS_BAUD] ?: 9600,
            genericKissPort = preferences[Keys.GENERIC_KISS_PORT] ?: 0,
            genericKissDataBits = preferences[Keys.GENERIC_KISS_DATA_BITS] ?: 8,
            genericKissStopBits = preferences[Keys.GENERIC_KISS_STOP_BITS] ?: 1,
            genericKissParity = preferences[Keys.GENERIC_KISS_PARITY] ?: 0,
            radioTxFrequencyMhz = preferences[Keys.RADIO_TX_FREQUENCY_MHZ] ?: 144.390f,
            radioRxFrequencyMhz = preferences[Keys.RADIO_RX_FREQUENCY_MHZ] ?: 144.390f,
            radioBandwidth = preferences[Keys.RADIO_BANDWIDTH] ?: 1,
            radioCtcssTx = preferences[Keys.RADIO_CTCSS_TX] ?: 0,
            radioCtcssRx = preferences[Keys.RADIO_CTCSS_RX] ?: 0,
            radioSquelch = preferences[Keys.RADIO_SQUELCH] ?: 0,
            radioHighPower = preferences[Keys.RADIO_HIGH_POWER] ?: true,
            radioRssiEnabled = preferences[Keys.RADIO_RSSI_ENABLED] ?: false,
            radioPreFilter = preferences[Keys.RADIO_PRE_FILTER] ?: false,
            radioHighPassFilter = preferences[Keys.RADIO_HIGH_PASS_FILTER] ?: false,
            radioLowPassFilter = preferences[Keys.RADIO_LOW_PASS_FILTER] ?: false,
            radioTxAllowed = preferences[Keys.RADIO_TX_ALLOWED] ?: true,
            radioStatusReportsEnabled = preferences[Keys.RADIO_STATUS_REPORTS] ?: true,
            meshtasticGroupChannelIndex = preferences[Keys.MESHTASTIC_GROUP_CHANNEL_INDEX] ?: 1,
            meshCoreGroupChannelIndex = preferences[Keys.MESHCORE_GROUP_CHANNEL_INDEX],
            meshCoreExpectedGroupKey = meshCoreExpectedGroupKey,
            meshCoreExpectedGroupKeyError = meshCoreExpectedGroupKeyError,
            meshtasticUsbVendorId = preferences[Keys.MESHTASTIC_USB_VENDOR_ID],
            meshtasticUsbProductId = preferences[Keys.MESHTASTIC_USB_PRODUCT_ID],
            meshCoreUsbVendorId = preferences[Keys.MESHCORE_USB_VENDOR_ID],
            meshCoreUsbProductId = preferences[Keys.MESHCORE_USB_PRODUCT_ID],
            meshtasticProfile = profile,
            meshtasticProfileError = profileError,
            meshCoreProfile = meshCoreProfile,
            meshCoreProfileError = meshCoreProfileError,
            meshtasticPhonePositionEnabled = preferences[Keys.MESHTASTIC_PHONE_POSITION_ENABLED] ?: false,
            meshCorePhonePositionEnabled = preferences[Keys.MESHCORE_PHONE_POSITION_ENABLED] ?: false,
            meshCoreScheduledAdvertEnabled = preferences[Keys.MESHCORE_SCHEDULED_ADVERT_ENABLED] ?: false,
            meshCoreAdvertIntervalMinutes = preferences[Keys.MESHCORE_ADVERT_INTERVAL_MINUTES] ?: 10,
            gatewayEhnHandles = readGatewayEhnHandles(preferences),
        )
    }

    suspend fun save(
        stationAddress: String,
        defaultGroup: String,
        positionBeaconEnabled: Boolean,
        positionBeaconIntervalMinutes: Int,
        stalePositionMinutes: Int,
        positionSharingConfirmed: Boolean,
        activeGateway: String,
        smsLogEnabled: Boolean = true,
        gatewayLogEnabled: Boolean = true,
        dailyLogExportEnabled: Boolean = false,
        logRetentionDays: Int = 30,
        meshtasticGroupChannelIndex: Int = 1,
        gatewayEhnHandle: String = "",
        meshCoreGroupChannelIndex: Int? = null,
    ) {
        val normalizedAddress = normalizeAprsAddress(stationAddress)
        val normalizedHandle = gatewayEhnHandle.trim().lowercase()
        require(normalizedHandle.isEmpty() || normalizedHandle.matches(Regex("^[a-z0-9_.-]+$"))) {
            "Gateway EHN handle may contain only letters, digits, hyphens, underscores, and periods, without @."
        }
        val normalizedGroup = defaultGroup.trim().uppercase()
        require(normalizedGroup.isEmpty() || normalizedGroup.matches(Regex("^[A-Z0-9_.-]+$"))) {
            "Default group may contain only letters, digits, hyphens, underscores, and periods."
        }
        require(positionBeaconIntervalMinutes in SUPPORTED_INTERVALS) {
            "Unsupported position beacon interval."
        }
        require(stalePositionMinutes in 1..1440) {
            "Stale position threshold must be between 1 and 1440 minutes."
        }
        require(activeGateway in SUPPORTED_GATEWAYS) { "Unsupported active gateway." }
        require(logRetentionDays in SUPPORTED_RETENTION_DAYS) {
            "Unsupported transport log retention."
        }
        require(meshtasticGroupChannelIndex in 0..7) { "Meshtastic group channel must be between 0 and 7." }
        require(meshCoreGroupChannelIndex == null || meshCoreGroupChannelIndex in 0..255) {
            "MeshCore group channel must be between 0 and 255."
        }
        context.stationSettingsStore.edit { preferences ->
            saveGatewayEhnHandle(preferences, activeGateway, normalizedHandle)
            preferences[Keys.STATION_ADDRESS] = normalizedAddress
            preferences[Keys.DEFAULT_GROUP] = normalizedGroup
            preferences[Keys.POSITION_BEACON_ENABLED] = positionBeaconEnabled
            preferences[Keys.POSITION_INTERVAL_MINUTES] = positionBeaconIntervalMinutes
            preferences[Keys.STALE_POSITION_MINUTES] = stalePositionMinutes
            preferences[Keys.POSITION_SHARING_CONFIRMED] = positionSharingConfirmed
            preferences[Keys.ACTIVE_GATEWAY] = activeGateway
            preferences[Keys.SMS_LOG_ENABLED] = smsLogEnabled
            saveGatewayLogEnabled(preferences, gatewayLogEnabled)
            preferences[Keys.DAILY_LOG_EXPORT_ENABLED] = dailyLogExportEnabled
            preferences[Keys.LOG_RETENTION_DAYS] = logRetentionDays
            preferences[Keys.MESHTASTIC_GROUP_CHANNEL_INDEX] = meshtasticGroupChannelIndex
            if (meshCoreGroupChannelIndex == null) {
                preferences.remove(Keys.MESHCORE_GROUP_CHANNEL_INDEX)
            } else {
                preferences[Keys.MESHCORE_GROUP_CHANNEL_INDEX] = meshCoreGroupChannelIndex
            }
        }
    }

    suspend fun setAprsTransmitEnabled(enabled: Boolean) {
        context.stationSettingsStore.edit { preferences ->
            saveAprsTransmitEnabled(preferences, enabled)
        }
    }

    suspend fun saveAprsDevice(
        mode: String,
        baud: Int,
        port: Int,
        dataBits: Int,
        stopBits: Int,
        parity: Int,
    ) {
        validateAprsDevice(mode, baud, port, dataBits, stopBits, parity)
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.APRS_DEVICE_MODE] = mode
            preferences[Keys.GENERIC_KISS_BAUD] = baud
            preferences[Keys.GENERIC_KISS_PORT] = port
            preferences[Keys.GENERIC_KISS_DATA_BITS] = dataBits
            preferences[Keys.GENERIC_KISS_STOP_BITS] = stopBits
            preferences[Keys.GENERIC_KISS_PARITY] = parity
        }
    }

    suspend fun saveMeshtasticProfile(profile: IntendedMeshtasticConfiguration) {
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHTASTIC_PROFILE] = profile.encode()
            preferences[Keys.MESHTASTIC_GROUP_CHANNEL_INDEX] = profile.groupChannelIndex
        }
    }

    suspend fun saveMeshCoreExpectedGroupKey(key: MeshCoreExpectedGroupKey, onlyIfMissing: Boolean = false): Boolean {
        var saved = false
        context.stationSettingsStore.edit { preferences ->
            if (onlyIfMissing && preferences[Keys.MESHCORE_EXPECTED_GROUP_KEY] != null) return@edit
            require(preferences[Keys.MESHCORE_GROUP_CHANNEL_INDEX] == key.channelIndex &&
                preferences[Keys.DEFAULT_GROUP].orEmpty().equals(key.channelName, ignoreCase = true)
            ) { "MeshCore group selection changed; review it again." }
            preferences[Keys.MESHCORE_EXPECTED_GROUP_KEY] = key.encode()
            saved = true
        }
        return saved
    }

    suspend fun saveMeshCoreProfile(profile: MeshCoreConfiguration) {
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHCORE_PROFILE] = profile.encode()
        }
    }

    suspend fun recordMeshCoreFirmware(nodePublicKey: String, firmware: String): String? {
        require(nodePublicKey.matches(Regex("[0-9a-f]{64}"))) { "Invalid MeshCore node identity." }
        require(firmware.isNotBlank()) { "MeshCore firmware version is unavailable." }
        val key = stringPreferencesKey("meshcore_firmware_$nodePublicKey")
        var previous: String? = null
        context.stationSettingsStore.edit { preferences ->
            previous = preferences[key]
            preferences[key] = firmware
        }
        return previous
    }

    suspend fun saveMeshtasticUsbDevice(vendorId: Int, productId: Int) {
        require(vendorId in 0..65535 && productId in 0..65535) { "Invalid USB device identifier." }
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHTASTIC_USB_VENDOR_ID] = vendorId
            preferences[Keys.MESHTASTIC_USB_PRODUCT_ID] = productId
        }
    }

    suspend fun saveMeshCoreUsbDevice(vendorId: Int, productId: Int) {
        require(vendorId in 0..65535 && productId in 0..65535) { "Invalid USB device identifier." }
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHCORE_USB_VENDOR_ID] = vendorId
            preferences[Keys.MESHCORE_USB_PRODUCT_ID] = productId
        }
    }

    suspend fun setMeshtasticPhonePositionEnabled(enabled: Boolean) {
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHTASTIC_PHONE_POSITION_ENABLED] = enabled
        }
    }

    suspend fun setMeshCorePhonePositionEnabled(enabled: Boolean) {
        context.stationSettingsStore.edit { preferences ->
            if (enabled && preferences[Keys.MESHCORE_PHONE_POSITION_ENABLED] != true) {
                preferences[Keys.MESHCORE_PHONE_PENDING] = false
                preferences.remove(Keys.MESHCORE_PHONE_NODE)
                preferences.remove(Keys.MESHCORE_PHONE_LAT)
                preferences.remove(Keys.MESHCORE_PHONE_LON)
            }

            preferences[Keys.MESHCORE_PHONE_POSITION_ENABLED] = enabled
        }
    }

    suspend fun setMeshCoreScheduledAdvertEnabled(enabled: Boolean) {
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHCORE_SCHEDULED_ADVERT_ENABLED] = enabled
        }
    }

    suspend fun setMeshCoreAdvertIntervalMinutes(minutes: Int) {
        require(minutes in SUPPORTED_INTERVALS) { "Unsupported position reporting interval." }
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.MESHCORE_ADVERT_INTERVAL_MINUTES] = minutes
        }
    }

    internal suspend fun meshCorePhonePositionJournal(): Triple<Long?, MeshCorePhonePositionRecord?, Boolean> {
        val preferences = context.stationSettingsStore.data.first()
        val node = preferences[Keys.MESHCORE_PHONE_NODE]
        val latitude = preferences[Keys.MESHCORE_PHONE_LAT]
        val longitude = preferences[Keys.MESHCORE_PHONE_LON]
        val time = preferences[Keys.MESHCORE_PHONE_ATTEMPT]
        val reference = if (node != null && latitude != null && longitude != null && time != null) {
            MeshCorePhonePositionRecord(node, latitude, longitude)
        } else null
        return Triple(time, reference, preferences[Keys.MESHCORE_PHONE_PENDING] ?: false)
    }

    internal suspend fun beginMeshCorePhonePositionAttempt(now: Long) {
        context.stationSettingsStore.edit { preferences ->
            check(preferences[Keys.ACTIVE_GATEWAY] == "MESHCORE" &&
                preferences[Keys.MESHCORE_PHONE_POSITION_ENABLED] == true &&
                preferences[Keys.MESHCORE_PHONE_PENDING] != true
            ) { "MeshCore phone GPS sync is no longer enabled or needs review." }
            preferences[Keys.MESHCORE_PHONE_PENDING] = true
            preferences[Keys.MESHCORE_PHONE_ATTEMPT] = now
        }
    }

    internal suspend fun cancelMeshCorePhonePositionAttempt(now: Long, previousAttempt: Long?) {
        context.stationSettingsStore.edit { preferences ->
            check(preferences[Keys.MESHCORE_PHONE_PENDING] == true &&
                preferences[Keys.MESHCORE_PHONE_ATTEMPT] == now
            ) { "MeshCore phone GPS attempt changed unexpectedly." }
            preferences[Keys.MESHCORE_PHONE_PENDING] = false
            if (previousAttempt == null) preferences.remove(Keys.MESHCORE_PHONE_ATTEMPT)
            else preferences[Keys.MESHCORE_PHONE_ATTEMPT] = previousAttempt
        }
    }

    internal suspend fun completeMeshCorePhonePositionAttempt(
        now: Long, nodeKey: String, latitude: Double, longitude: Double,
    ): Boolean {
        var completed = false
        context.stationSettingsStore.edit { preferences ->
            if (preferences[Keys.MESHCORE_PHONE_PENDING] == true &&
                preferences[Keys.MESHCORE_PHONE_ATTEMPT] == now
            ) {
                preferences[Keys.MESHCORE_PHONE_NODE] = nodeKey
                preferences[Keys.MESHCORE_PHONE_LAT] = latitude
                preferences[Keys.MESHCORE_PHONE_LON] = longitude
                preferences[Keys.MESHCORE_PHONE_PENDING] = false
                completed = true
            }
        }
        return completed
    }

    suspend fun saveRadioConfiguration(
        txFrequencyMhz: Float,
        rxFrequencyMhz: Float,
        bandwidth: Int,
        ctcssTx: Int,
        ctcssRx: Int,
        squelch: Int,
        highPower: Boolean,
        txAllowed: Boolean,
    ) {
        require(txFrequencyMhz in 134.0f..174.0f) { "TX frequency is outside 134-174 MHz." }
        require(rxFrequencyMhz in 134.0f..174.0f) { "RX frequency is outside 134-174 MHz." }
        require(bandwidth in 0..1) { "Bandwidth must be 0 (12.5 kHz) or 1 (25 kHz)." }
        require(ctcssTx in 0..255 && ctcssRx in 0..255) { "CTCSS values must be 0-255." }
        require(squelch in 0..255) { "Squelch must be 0-255." }
        context.stationSettingsStore.edit { preferences ->
            preferences[Keys.RADIO_TX_FREQUENCY_MHZ] = txFrequencyMhz
            preferences[Keys.RADIO_RX_FREQUENCY_MHZ] = rxFrequencyMhz
            preferences[Keys.RADIO_BANDWIDTH] = bandwidth
            preferences[Keys.RADIO_CTCSS_TX] = ctcssTx
            preferences[Keys.RADIO_CTCSS_RX] = ctcssRx
            preferences[Keys.RADIO_SQUELCH] = squelch
            preferences[Keys.RADIO_HIGH_POWER] = highPower
            preferences[Keys.RADIO_TX_ALLOWED] = txAllowed
            preferences[Keys.RADIO_RSSI_ENABLED] = false
            preferences[Keys.RADIO_PRE_FILTER] = false
            preferences[Keys.RADIO_HIGH_PASS_FILTER] = false
            preferences[Keys.RADIO_LOW_PASS_FILTER] = false
            preferences[Keys.RADIO_STATUS_REPORTS] = true
        }
    }

    private object Keys {
        val STATION_ADDRESS = stringPreferencesKey("station_address")
        val DEFAULT_GROUP = stringPreferencesKey("default_group")
        val POSITION_BEACON_ENABLED = booleanPreferencesKey("position_beacon_enabled")
        val POSITION_INTERVAL_MINUTES = intPreferencesKey("position_interval_minutes")
        val STALE_POSITION_MINUTES = intPreferencesKey("stale_position_minutes")
        val POSITION_SHARING_CONFIRMED = booleanPreferencesKey("position_sharing_confirmed")
        val ACTIVE_GATEWAY = stringPreferencesKey("active_gateway")
        val SMS_LOG_ENABLED = booleanPreferencesKey("sms_log_enabled")
        val GATEWAY_LOG_ENABLED = booleanPreferencesKey("aprs_log_enabled")
        val DAILY_LOG_EXPORT_ENABLED = booleanPreferencesKey("daily_log_export_enabled")
        val LOG_RETENTION_DAYS = intPreferencesKey("log_retention_days")
        val APRS_TRANSMIT_ENABLED = booleanPreferencesKey("aprs_transmit_enabled")
        val APRS_DEVICE_MODE = stringPreferencesKey("aprs_device_mode")
        val GENERIC_KISS_TRANSMIT_ENABLED = booleanPreferencesKey("generic_kiss_transmit_enabled")
        val GENERIC_KISS_BAUD = intPreferencesKey("generic_kiss_baud")
        val GENERIC_KISS_PORT = intPreferencesKey("generic_kiss_port")
        val GENERIC_KISS_DATA_BITS = intPreferencesKey("generic_kiss_data_bits")
        val GENERIC_KISS_STOP_BITS = intPreferencesKey("generic_kiss_stop_bits")
        val GENERIC_KISS_PARITY = intPreferencesKey("generic_kiss_parity")
        val MESHTASTIC_GROUP_CHANNEL_INDEX = intPreferencesKey("meshtastic_group_channel_index")
        val MESHCORE_GROUP_CHANNEL_INDEX = intPreferencesKey("meshcore_group_channel_index")
        val MESHCORE_EXPECTED_GROUP_KEY = stringPreferencesKey("meshcore_expected_group_key_v1")
        val MESHTASTIC_USB_VENDOR_ID = intPreferencesKey("meshtastic_usb_vendor_id")
        val MESHTASTIC_USB_PRODUCT_ID = intPreferencesKey("meshtastic_usb_product_id")
        val MESHCORE_USB_VENDOR_ID = intPreferencesKey("meshcore_usb_vendor_id")
        val MESHCORE_USB_PRODUCT_ID = intPreferencesKey("meshcore_usb_product_id")
        val MESHTASTIC_PROFILE = stringPreferencesKey("meshtastic_profile_v1")
        val MESHCORE_PROFILE = stringPreferencesKey("meshcore_profile_v1")
        val MESHTASTIC_PHONE_POSITION_ENABLED = booleanPreferencesKey("meshtastic_phone_position_enabled")
        val MESHCORE_PHONE_POSITION_ENABLED = booleanPreferencesKey("meshcore_phone_position_enabled")
        val MESHCORE_SCHEDULED_ADVERT_ENABLED = booleanPreferencesKey("meshcore_scheduled_advert_enabled")
        val MESHCORE_ADVERT_INTERVAL_MINUTES = intPreferencesKey("meshcore_advert_interval_minutes")
        val MESHCORE_PHONE_PENDING = booleanPreferencesKey("meshcore_phone_pending")
        val MESHCORE_PHONE_ATTEMPT = longPreferencesKey("meshcore_phone_attempt")
        val MESHCORE_PHONE_NODE = stringPreferencesKey("meshcore_phone_node")
        val MESHCORE_PHONE_LAT = doublePreferencesKey("meshcore_phone_lat")
        val MESHCORE_PHONE_LON = doublePreferencesKey("meshcore_phone_lon")
        val GATEWAY_EHN_HANDLE = stringPreferencesKey("gateway_ehn_handle")
        val RADIO_TX_FREQUENCY_MHZ = floatPreferencesKey("radio_tx_frequency_mhz")
        val RADIO_RX_FREQUENCY_MHZ = floatPreferencesKey("radio_rx_frequency_mhz")
        val RADIO_BANDWIDTH = intPreferencesKey("radio_bandwidth")
        val RADIO_CTCSS_TX = intPreferencesKey("radio_ctcss_tx")
        val RADIO_CTCSS_RX = intPreferencesKey("radio_ctcss_rx")
        val RADIO_SQUELCH = intPreferencesKey("radio_squelch")
        val RADIO_HIGH_POWER = booleanPreferencesKey("radio_high_power")
        val RADIO_RSSI_ENABLED = booleanPreferencesKey("radio_rssi_enabled")
        val RADIO_PRE_FILTER = booleanPreferencesKey("radio_pre_filter")
        val RADIO_HIGH_PASS_FILTER = booleanPreferencesKey("radio_high_pass_filter")
        val RADIO_LOW_PASS_FILTER = booleanPreferencesKey("radio_low_pass_filter")
        val RADIO_TX_ALLOWED = booleanPreferencesKey("radio_tx_allowed")
        val RADIO_STATUS_REPORTS = booleanPreferencesKey("radio_status_reports")
    }

    companion object {
        val SUPPORTED_INTERVALS = listOf(5, 10, 15, 30, 60, 120, 1440)
        val SUPPORTED_GATEWAYS = listOf("APRS", "MESHCORE", "MESHTASTIC")
        val SUPPORTED_RETENTION_DAYS = listOf(1, 7, 30, 90)

        // Retain the former APRS switch's stored value when upgrading.
        internal fun readGatewayLogEnabled(preferences: Preferences): Boolean =
            preferences[Keys.GATEWAY_LOG_ENABLED] ?: true

        internal fun saveGatewayLogEnabled(preferences: MutablePreferences, enabled: Boolean) {
            preferences[Keys.GATEWAY_LOG_ENABLED] = enabled
        }

        fun validateAprsDevice(mode: String, baud: Int, port: Int, dataBits: Int, stopBits: Int, parity: Int) {
            require(mode in listOf("KV4P", "GENERIC_KISS")) { "Unsupported APRS device mode." }
            require(baud in 300..1_000_000) { "Baud rate must be between 300 and 1000000." }
            require(port in 0..15) { "USB serial port must be between 0 and 15." }
            require(dataBits in 5..8) { "Data bits must be between 5 and 8." }
            require(stopBits in 1..2) { "Stop bits must be 1 or 2." }
            require(parity in 0..2) { "Parity must be none, odd, or even." }
        }

        private fun aprsTransmitKey(preferences: Preferences) =
            if (preferences[Keys.APRS_DEVICE_MODE] == "GENERIC_KISS") {
                Keys.GENERIC_KISS_TRANSMIT_ENABLED
            } else {
                Keys.APRS_TRANSMIT_ENABLED
            }

        internal fun readAprsTransmitEnabled(preferences: Preferences): Boolean =
            preferences[aprsTransmitKey(preferences)] ?: false

        internal fun saveAprsTransmitEnabled(preferences: MutablePreferences, enabled: Boolean) {
            preferences[aprsTransmitKey(preferences)] = enabled
        }

        private fun gatewayHandleKey(gateway: String) =
            stringPreferencesKey("gateway_ehn_handle_${gateway.lowercase()}")

        internal fun readGatewayEhnHandles(preferences: Preferences): Map<String, String> =
            SUPPORTED_GATEWAYS.filter { it != "APRS" }.associateWith { gateway ->
                preferences[gatewayHandleKey(gateway)]
                    ?: preferences[Keys.GATEWAY_EHN_HANDLE]
                        ?.takeIf { (preferences[Keys.ACTIVE_GATEWAY] ?: "APRS") == gateway }
                        .orEmpty()
            }

        internal fun saveGatewayEhnHandle(preferences: MutablePreferences, gateway: String, handle: String) {
            require(gateway in SUPPORTED_GATEWAYS) { "Unsupported active gateway." }
            // Preserve the old shared handle for its saved gateway before switching.
            readGatewayEhnHandles(preferences).forEach { (savedGateway, savedHandle) ->
                preferences[gatewayHandleKey(savedGateway)] = savedHandle
            }
            preferences.remove(Keys.GATEWAY_EHN_HANDLE)
            if (gateway != "APRS") preferences[gatewayHandleKey(gateway)] = handle
        }
    }
}

