package org.emergencyham.androidgateway.aprs

private const val MAX_FRAME_BYTES = 330
private const val MAX_AX25_ADDRESSES = 10

data class Ax25UiFrame(
    val source: String,
    val destination: String,
    val path: List<String>,
    val information: String,
)

fun decodeAx25UiFrame(frame: ByteArray): Ax25UiFrame {
    require(frame.size <= MAX_FRAME_BYTES) { "AX.25 frame exceeds the 330-byte limit." }
    val addresses = mutableListOf<Pair<String, Boolean>>()
    var offset = 0

    for (addressIndex in 0 until MAX_AX25_ADDRESSES) {
        require(offset + 7 <= frame.size) { "AX.25 frame has an incomplete address." }
        val (address, repeated, isLast) = decodeAx25Address(frame.copyOfRange(offset, offset + 7))
        addresses += address to repeated
        offset += 7
        if (isLast) {
            return decodeFrame(addresses, frame, offset)
        }
    }
    error("AX.25 frame has too many addresses.")
}

private fun decodeFrame(
    addresses: List<Pair<String, Boolean>>,
    frame: ByteArray,
    offset: Int,
): Ax25UiFrame {
    require(addresses.size >= 2) { "AX.25 frame must include destination and source addresses." }
    require(offset + 2 <= frame.size) { "AX.25 UI frame is missing control or PID." }
    require(frame[offset].toInt() and 0xFF == 0x03 && frame[offset + 1].toInt() and 0xFF == 0xF0) {
        "AX.25 frame is not an APRS UI frame."
    }
    return Ax25UiFrame(
        source = addresses[1].first,
        destination = addresses[0].first,
        path = addresses.drop(2).map { (address, repeated) ->
            if (repeated) "$address*" else address
        },
        information = frame.copyOfRange(offset + 2, frame.size).toString(Charsets.US_ASCII),
    )
}

private fun decodeAx25Address(bytes: ByteArray): Triple<String, Boolean, Boolean> {
    require(bytes.size == 7) { "AX.25 address must be 7 bytes." }
    val callsign = bytes
        .copyOfRange(0, 6)
        .map { ((it.toInt() and 0xFF) ushr 1).toChar() }
        .joinToString("")
        .trim()
        .uppercase()
    require(callsign.length in 1..6 && callsign.all { it in 'A'..'Z' || it in '0'..'9' }) {
        "AX.25 address contains an invalid callsign."
    }
    val ssidByte = bytes[6].toInt() and 0xFF
    val ssid = (ssidByte ushr 1) and 0x0F
    val address = if (ssid == 0) callsign else "$callsign-$ssid"
    return Triple(address, ssidByte and 0x80 != 0, ssidByte and 0x01 != 0)
}

fun encodeAx25UiFrame(
    source: String,
    destination: String,
    path: List<String>,
    information: String,
): ByteArray {
    require(path.size <= MAX_AX25_ADDRESSES - 2) {
        "AX.25 path has too many digipeaters."
    }
    require(information.all { it.code in 0..127 }) {
        "APRS information field must be ASCII."
    }

    val sourceLast = path.isEmpty()
    val result = ArrayList<Byte>(MAX_FRAME_BYTES)
    result += encodeAx25Address(destination, last = false, command = true)
    result += encodeAx25Address(source, last = sourceLast)
    path.forEachIndexed { index, hop ->
        result += encodeAx25Address(
            hop.removeSuffix("*"),
            last = index == path.lastIndex,
            repeated = hop.endsWith("*"),
        )
    }
    result += listOf(0x03.toByte(), 0xF0.toByte())
    result += information.encodeToByteArray().toList()
    require(result.size <= MAX_FRAME_BYTES) { "AX.25 frame exceeds the 330-byte limit." }
    return result.toByteArray()
}

private fun encodeAx25Address(
    address: String,
    last: Boolean,
    command: Boolean = false,
    repeated: Boolean = false,
): List<Byte> {
    val normalized = normalizeAprsAddress(address)
    val parts = normalized.split('-', limit = 2)
    val callsign = parts[0]
    val ssid = parts.getOrNull(1)?.toInt() ?: 0
    val ssidByte =
        0x60 or
            (ssid shl 1) or
            (if (command) 0x80 else 0) or
            (if (repeated) 0x80 else 0) or
            (if (last) 0x01 else 0)
    return callsign
        .padEnd(6)
        .map { (it.code shl 1).toByte() }
        .plus(ssidByte.toByte())
}

fun ax25UiFrameToTnc2(frame: ByteArray): Pair<String, String> {
    val decoded = decodeAx25UiFrame(frame)
    val destinationPath = (listOf(decoded.destination) + decoded.path).joinToString(",")
    return "${decoded.source}>$destinationPath:${decoded.information}" to decoded.information
}

