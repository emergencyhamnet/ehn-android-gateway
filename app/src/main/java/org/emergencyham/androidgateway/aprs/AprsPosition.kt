package org.emergencyham.androidgateway.aprs

import java.util.Locale

data class AprsReceivedPosition(
    val latitude: Double,
    val longitude: Double,
    val reportedTimestamp: String?,
)

private val uncompressedPositionPattern = Regex(
    """^(\d{2})(\d{2}\.\d{2})([NS])([/\\0-9A-Z])(\d{3})(\d{2}\.\d{2})([EW])([\x21-\x7e])""",
)

fun parseAprsPosition(information: String): AprsReceivedPosition? {
    val timestamp: String?
    val position: String
    when (information.firstOrNull()) {
        '!', '=' -> {
            timestamp = null
            position = information.substring(1)
        }
        '/', '@' -> {
            if (information.length < 8) return null
            timestamp = information.substring(1, 8)
            if (!validAprsTimestamp(timestamp)) return null
            position = information.substring(8)
        }
        else -> return null
    }
    val match = uncompressedPositionPattern.find(position) ?: return null
    fun coordinate(degrees: String, minutes: String, hemisphere: String, limit: Int): Double? {
        val d = degrees.toInt()
        val m = minutes.toDouble()
        if (m >= 60 || d > limit || (d == limit && m != 0.0)) return null
        val value = d + m / 60.0
        return if (hemisphere == "S" || hemisphere == "W") -value else value
    }
    val latitude = coordinate(match.groupValues[1], match.groupValues[2], match.groupValues[3], 90)
        ?: return null
    val longitude = coordinate(match.groupValues[5], match.groupValues[6], match.groupValues[7], 180)
        ?: return null
    return AprsReceivedPosition(latitude, longitude, timestamp)
}

private fun validAprsTimestamp(value: String): Boolean {
    if (value.length != 7 || !value.take(6).all { it in '0'..'9' }) return false
    val first = value.substring(0, 2).toInt()
    val second = value.substring(2, 4).toInt()
    val third = value.substring(4, 6).toInt()
    return when (value[6]) {
        'z', '/' -> first in 1..31 && second in 0..23 && third in 0..59
        'h' -> first in 0..23 && second in 0..59 && third in 0..59
        else -> false
    }
}

fun formatAprsPosition(
    latitude: Double,
    longitude: Double,
    comment: String = "EHN Android Gateway",
    symbolTable: Char = '/',
    symbol: Char = '-',
): String {
    require(latitude in -90.0..90.0 && longitude in -180.0..180.0) {
        "APRS position coordinates are out of range."
    }
    require(comment.length <= 43 && comment.all { it.code in 32..126 }) {
        "APRS position comment must be at most 43 printable ASCII characters."
    }
    return "!${formatPositionCoordinate(latitude, 2, 'N', 'S')}$symbolTable" +
        "${formatPositionCoordinate(longitude, 3, 'E', 'W')}$symbol$comment"
}

private fun formatPositionCoordinate(
    value: Double,
    degreeWidth: Int,
    positive: Char,
    negative: Char,
): String {
    var degrees = kotlin.math.abs(value).toInt()
    var minutes = kotlin.math.round(
        (kotlin.math.abs(value) - degrees) * 60 * 100,
    ) / 100.0
    if (minutes >= 60) {
        degrees++
        minutes = 0.0
    }
    return String.format(
        Locale.US,
        "%0${degreeWidth}d%05.2f%c",
        degrees,
        minutes,
        if (value < 0) negative else positive,
    )
}
