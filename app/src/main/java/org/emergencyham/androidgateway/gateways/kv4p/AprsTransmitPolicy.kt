package org.emergencyham.androidgateway.gateways.kv4p

internal fun aprsTransmitBlockReason(
    enabled: Boolean,
    connected: Boolean,
    genericKiss: Boolean,
    readiness: Kv4pRadioReadiness,
    radioConfigValid: Boolean,
    validationDetail: String,
): String? = when {
    !enabled -> "APRS transmit is disabled."
    !connected -> "APRS USB device is not connected."
    genericKiss -> null
    readiness != Kv4pRadioReadiness.READY ->
        "APRS TX blocked until KV4P radio validation succeeds: $validationDetail"
    !radioConfigValid -> "KV4P radio configuration is not valid."
    else -> null
}
