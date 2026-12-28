package org.emergencyham.androidgateway.gateways.kv4p

import android.content.Context
import android.content.SharedPreferences

object Kv4pRadioStateStore {
    private const val PREFERENCES = "kv4p_radio_state"
    private const val MISSING_INT = Int.MIN_VALUE
    private const val MISSING_LONG = Long.MIN_VALUE

    fun load(context: Context): Kv4pRadioState {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (!preferences.contains("last_updated_at")) return Kv4pRadioState()
        return Kv4pRadioState(
            supported = preferences.getBoolean("supported", false),
            protocolVersion = preferences.getInt("protocol_version", MISSING_INT).takeIfPresent(),
            firmwareVersion = preferences.getInt("firmware_version", MISSING_INT).takeIfPresent(),
            rfModuleType = preferences.getInt("rf_module_type", MISSING_INT).takeIfPresent(),
            minFrequencyMhz = preferences.getFloat("min_frequency_mhz", Float.NaN).takeIfFinite(),
            maxFrequencyMhz = preferences.getFloat("max_frequency_mhz", Float.NaN).takeIfFinite(),
            deviceName = preferences.getString("device_name", null),
            chipId = preferences.getInt("chip_id", MISSING_INT).takeIfPresent(),
            appliedSequence = preferences.getLong("applied_sequence", MISSING_LONG).takeIfPresent(),
            txFrequencyMhz = preferences.getFloat("tx_frequency_mhz", Float.NaN).takeIfFinite(),
            rxFrequencyMhz = preferences.getFloat("rx_frequency_mhz", Float.NaN).takeIfFinite(),
            bandwidth = preferences.getInt("bandwidth", MISSING_INT).takeIfPresent(),
            ctcssTx = preferences.getInt("ctcss_tx", MISSING_INT).takeIfPresent(),
            ctcssRx = preferences.getInt("ctcss_rx", MISSING_INT).takeIfPresent(),
            squelch = preferences.getInt("squelch", MISSING_INT).takeIfPresent(),
            txAllowed = preferences.getBoolean("tx_allowed", false),
            statusReportsEnabled = preferences.getBoolean("status_reports_enabled", false),
            txActive = preferences.getBoolean("tx_active", false),
            squelched = preferences.getBoolean("squelched", false),
            rssi = preferences.getInt("rssi", MISSING_INT).takeIfPresent(),
            radioConfigValid = preferences.getBoolean("radio_config_valid", false),
            highPower = preferences.getBoolean("high_power", false),
            rssiEnabled = preferences.getBoolean("rssi_enabled", false),
            preFilter = preferences.getBoolean("pre_filter", false),
            highPassFilter = preferences.getBoolean("high_pass_filter", false),
            lowPassFilter = preferences.getBoolean("low_pass_filter", false),
            radioModuleStatus = preferences.getInt("radio_module_status", MISSING_INT).takeIfPresent(),
            lastError = preferences.getInt("last_error", MISSING_INT).takeIfPresent(),
            mode = preferences.getInt("mode", MISSING_INT).takeIfPresent(),
            lastUpdatedAt = preferences.getLong("last_updated_at", 0L),
        )
    }

    fun save(context: Context, state: Kv4pRadioState) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().apply {
            putBoolean("supported", state.supported)
            putNullable("protocol_version", state.protocolVersion)
            putNullable("firmware_version", state.firmwareVersion)
            putNullable("rf_module_type", state.rfModuleType)
            putNullable("min_frequency_mhz", state.minFrequencyMhz)
            putNullable("max_frequency_mhz", state.maxFrequencyMhz)
            putString("device_name", state.deviceName)
            putNullable("chip_id", state.chipId)
            putNullable("applied_sequence", state.appliedSequence)
            putNullable("tx_frequency_mhz", state.txFrequencyMhz)
            putNullable("rx_frequency_mhz", state.rxFrequencyMhz)
            putNullable("bandwidth", state.bandwidth)
            putNullable("ctcss_tx", state.ctcssTx)
            putNullable("ctcss_rx", state.ctcssRx)
            putNullable("squelch", state.squelch)
            putBoolean("tx_allowed", state.txAllowed)
            putBoolean("status_reports_enabled", state.statusReportsEnabled)
            putBoolean("tx_active", state.txActive)
            putBoolean("squelched", state.squelched)
            putNullable("rssi", state.rssi)
            putBoolean("radio_config_valid", state.radioConfigValid)
            putBoolean("high_power", state.highPower)
            putBoolean("rssi_enabled", state.rssiEnabled)
            putBoolean("pre_filter", state.preFilter)
            putBoolean("high_pass_filter", state.highPassFilter)
            putBoolean("low_pass_filter", state.lowPassFilter)
            putNullable("radio_module_status", state.radioModuleStatus)
            putNullable("last_error", state.lastError)
            putNullable("mode", state.mode)
            putLong("last_updated_at", state.lastUpdatedAt)
        }.apply()
    }

    private fun Int.takeIfPresent(): Int? = takeIf { it != MISSING_INT }

    private fun Long.takeIfPresent(): Long? = takeIf { it != MISSING_LONG }

    private fun Float.takeIfFinite(): Float? = takeIf { it.isFinite() }

    private fun SharedPreferences.Editor.putNullable(key: String, value: Int?) =
        putInt(key, value ?: MISSING_INT)

    private fun SharedPreferences.Editor.putNullable(key: String, value: Long?) =
        putLong(key, value ?: MISSING_LONG)

    private fun SharedPreferences.Editor.putNullable(key: String, value: Float?) =
        putFloat(key, value ?: Float.NaN)
}
