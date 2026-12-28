package org.emergencyham.androidgateway.gateways.meshcore

import org.emergencyham.androidgateway.data.geographicDistanceMeters
import org.emergencyham.androidgateway.position.PhonePosition

internal const val MESHCORE_PHONE_POSITION_INTERVAL_MS = 300_000L
internal const val MESHCORE_PHONE_POSITION_MAX_AGE_MS = 120_000L
internal const val MESHCORE_PHONE_POSITION_DISTANCE_METERS = 100.0

internal data class MeshCorePhonePositionRecord(
    val nodeKey: String,
    val latitude: Double,
    val longitude: Double,
)

internal enum class MeshCorePhonePositionDecision {
    READY, STALE, WAITING, UNCHANGED, UNCERTAIN
}

internal fun meshCorePhonePositionDecision(
    position: PhonePosition,
    nodeKey: String,
    now: Long,
    lastAttemptAt: Long?,
    reference: MeshCorePhonePositionRecord?,
    pending: Boolean,
): MeshCorePhonePositionDecision {
    if (pending) return MeshCorePhonePositionDecision.UNCERTAIN
    if (!position.latitude.isFinite() || position.latitude !in -90.0..90.0 ||
        !position.longitude.isFinite() || position.longitude !in -180.0..180.0 ||
        position.timestamp <= 0L || position.timestamp > now ||
        now - position.timestamp > MESHCORE_PHONE_POSITION_MAX_AGE_MS
    ) return MeshCorePhonePositionDecision.STALE
    if (lastAttemptAt != null &&
        (lastAttemptAt > now || now - lastAttemptAt < MESHCORE_PHONE_POSITION_INTERVAL_MS)
    ) return MeshCorePhonePositionDecision.WAITING
    if (reference != null && reference.nodeKey == nodeKey &&
        geographicDistanceMeters(reference.latitude, reference.longitude, position.latitude, position.longitude) <
        MESHCORE_PHONE_POSITION_DISTANCE_METERS
    ) return MeshCorePhonePositionDecision.UNCHANGED
    return MeshCorePhonePositionDecision.READY
}

internal fun meshCorePhonePositionPayload(position: PhonePosition): ByteArray {
    require(position.latitude.isFinite() && position.latitude in -90.0..90.0 &&
        position.longitude.isFinite() && position.longitude in -180.0..180.0
    ) { "Invalid phone position." }
    val latitude = kotlin.math.round(position.latitude * 1_000_000).toInt()
    val longitude = kotlin.math.round(position.longitude * 1_000_000).toInt()
    return byteArrayOf(14) + listOf(latitude, longitude).flatMap { value ->
        (0..3).map { shift -> (value shr (shift * 8)).toByte() }
    }.toByteArray()
}
