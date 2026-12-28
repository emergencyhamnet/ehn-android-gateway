package org.emergencyham.androidgateway.gateways.meshcore

import com.google.crypto.tink.subtle.Ed25519Verify
import java.security.GeneralSecurityException

data class MeshCoreParticipantPosition(
    val endpoint: String,
    val latitude: Double,
    val longitude: Double,
    val receivedAt: Long,
    val advertTimestamp: Long,
)

internal fun parseMeshCoreParticipantPosition(
    frame: ByteArray,
    receivedAt: Long,
): MeshCoreParticipantPosition? {
    if (frame.size < 5 || (frame[0].toInt() and 0xff) != 0x88) return null
    val header = frame[3].toInt() and 0xff
    if (header shr 6 != 0 || ((header shr 2) and 0x0f) != 4) return null
    val route = header and 3
    val pathIndex = if (route == 0 || route == 3) 8 else 4
    if (pathIndex >= frame.size) return null
    val path = frame[pathIndex].toInt() and 0xff
    val mode = path shr 6
    if (mode == 3) return null
    val pathBytes = (path and 63) * (mode + 1)
    if (pathBytes > 64) return null
    val payload = pathIndex + 1 + pathBytes
    val data = payload + 100
    val dataSize = frame.size - data
    if (dataSize !in 10..32) return null
    val flags = frame[data].toInt() and 0xff
    if (flags and 0x10 == 0 || flags and 0x80 == 0) return null
    val nameIndex = data + 9 + (if (flags and 0x20 != 0) 2 else 0) +
        (if (flags and 0x40 != 0) 2 else 0)
    if (nameIndex >= frame.size || frame[nameIndex] == 0.toByte()) return null
    fun signedInt(offset: Int): Int =
        (0..3).fold(0) { result, i -> result or ((frame[offset + i].toInt() and 0xff) shl (8 * i)) }
    val latitude = signedInt(data + 1) / 1_000_000.0
    val longitude = signedInt(data + 5) / 1_000_000.0
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    val key = frame.copyOfRange(payload, payload + 32)
    val signature = frame.copyOfRange(payload + 36, data)
    val message = frame.copyOfRange(payload, payload + 36) + frame.copyOfRange(data, frame.size)
    try {
        Ed25519Verify(key).verify(signature, message)
    } catch (_: GeneralSecurityException) {
        return null
    }
    val timestamp = signedInt(payload + 32).toLong() and 0xffffffffL
    if (timestamp == 0L) return null
    return MeshCoreParticipantPosition(
        endpoint = key.joinToString("") { "%02x".format(it.toInt() and 0xff) },
        latitude = latitude,
        longitude = longitude,
        receivedAt = receivedAt,
        advertTimestamp = timestamp,
    )
}
