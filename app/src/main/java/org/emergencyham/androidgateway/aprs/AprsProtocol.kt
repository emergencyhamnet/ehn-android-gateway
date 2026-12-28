package org.emergencyham.androidgateway.aprs

import java.util.Locale

private val addressPattern = Regex("^[A-Z0-9]{1,6}(?:-[0-9]{1,2})?$")
private val messageIdPattern = Regex("^[A-Za-z0-9]{1,5}$")

data class AprsMessage(
    val disposition: AprsDisposition,
    val addressee: String? = null,
    val text: String? = null,
    val messageId: String? = null,
    val controlType: AprsControlType? = null,
)

enum class AprsDisposition {
    DIRECTED,
    OBSERVED,
    FILTERED,
    CONTROL,
}

enum class AprsControlType {
    ACK,
    REJECT,
}

fun normalizeAprsAddress(address: String): String {
    val value = address.trim().uppercase()
    require(addressPattern.matches(value)) { "Invalid APRS callsign/SSID." }
    val parts = value.split('-', limit = 2)
    val ssid = parts.getOrNull(1)?.toIntOrNull() ?: 0
    require(ssid in 0..15) { "APRS SSID must be between 0 and 15." }
    return if (ssid == 0) parts[0] else "${parts[0]}-$ssid"
}

fun validateAprsMessageText(text: String) {
    require(text.length in 1..67) { "APRS message text must be 1 to 67 characters." }
    require(text.all { it.code in 32..126 }) {
        "APRS message text must be printable ASCII."
    }
    require(text.none { it in "{|~" }) {
        "APRS message text cannot contain {, |, or ~."
    }
}

fun formatAprsMessage(
    addressee: String,
    text: String,
    messageId: String? = null,
): String {
    val normalized = normalizeAprsAddress(addressee)
    validateAprsMessageText(text)
    if (messageId != null) {
        require(messageIdPattern.matches(messageId)) {
            "APRS message ID must be 1 to 5 letters or digits."
        }
    }
    val suffix = messageId?.let { "{$it" }.orEmpty()
    return ":${normalized.padEnd(9)}:$text$suffix"
}

fun classifyAprsMessage(information: String, stationAddress: String): AprsMessage {
    if (!information.startsWith(":")) {
        return AprsMessage(AprsDisposition.OBSERVED)
    }
    if (information.length < 12 || information[10] != ':') {
        return AprsMessage(AprsDisposition.FILTERED)
    }

    val addressee = runCatching {
        normalizeAprsAddress(information.substring(1, 10))
    }.getOrElse {
        return AprsMessage(AprsDisposition.FILTERED)
    }
    val body = information.substring(11)
    if (body.isEmpty() || body.any { it.code !in 32..126 }) {
        return AprsMessage(AprsDisposition.FILTERED)
    }

    val control = Regex("^(ack|rej)([A-Za-z0-9]{1,5})$").matchEntire(body)
    if (control != null) {
        return AprsMessage(
            disposition = AprsDisposition.CONTROL,
            addressee = addressee,
            messageId = control.groupValues[2],
            controlType = if (control.groupValues[1] == "ack") {
                AprsControlType.ACK
            } else {
                AprsControlType.REJECT
            },
        )
    }

    val separator = body.indexOf('{')
    val text = if (separator >= 0) body.substring(0, separator) else body
    val messageId = if (separator >= 0) body.substring(separator + 1) else null
    if (
        text.isEmpty() ||
        text.length > 67 ||
        text.contains('~') ||
        text.contains('|') ||
        (messageId != null && !messageIdPattern.matches(messageId))
    ) {
        return AprsMessage(AprsDisposition.FILTERED)
    }

    val directed = stationAddress.isNotBlank() &&
        addressee == normalizeAprsAddress(stationAddress)
    return AprsMessage(
        disposition = if (directed) AprsDisposition.DIRECTED else AprsDisposition.FILTERED,
        addressee = addressee,
        text = text,
        messageId = messageId,
    )
}

