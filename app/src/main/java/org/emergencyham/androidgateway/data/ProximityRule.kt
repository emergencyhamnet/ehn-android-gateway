package org.emergencyham.androidgateway.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@Entity(
    tableName = "proximity_rules",
    foreignKeys = [ForeignKey(
        entity = Contact::class, parentColumns = ["id"], childColumns = ["contactId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("contactId")],
)
data class ProximityRule(
    @PrimaryKey val id: String,
    val contactId: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int,
    val maxAgeSeconds: Int,
    val entryMessage: String,
    val exitMessage: String,
    val enabled: Boolean,
    val allowUnknownFixTime: Boolean,
    val configuredAt: Long,
    val inside: Boolean? = null,
    val lastObservationAt: Long? = null,
    val lastFixAt: Long? = null,
    val lastEventAt: Long? = null,
    val lastEvent: String? = null,
    val lastEventMessage: String? = null,
    @ColumnInfo(defaultValue = "'FIXED'") val referenceType: String = "FIXED",
    val lastReferenceReceivedAt: Long? = null,
    val lastReferenceFixAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val entryAutoEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "0") val exitAutoEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "0") val minReportingIntervalSeconds: Int = 0,
)

data class ProximityObservation(
    val latitude: Double,
    val longitude: Double,
    val receivedAt: Long,
    val acquiredAt: Long?,
    val uncertaintyMeters: Double?,
)

internal fun geographicDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val first = Math.toRadians(lat1)
    val second = Math.toRadians(lat2)
    val dLat = second - first
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(first) * cos(second) * sin(dLon / 2).pow(2)
    return 12_742_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

internal fun evaluateProximity(
    rule: ProximityRule,
    position: ProximityObservation,
    now: Long,
    reference: ProximityObservation? = null,
    useExistingForBaseline: Boolean = false,
): ProximityRule {
    if (!rule.enabled) return rule
    val dynamic = rule.referenceType == "PHONE"
    val waitingForPair = dynamic && rule.lastObservationAt == null && rule.lastReferenceReceivedAt == null
    if (dynamic && (reference == null || !reference.latitude.isFinite() ||
            reference.latitude !in -90.0..90.0 || !reference.longitude.isFinite() ||
            reference.longitude !in -180.0..180.0 || reference.acquiredAt == null ||
            (reference.receivedAt <= rule.configuredAt && !useExistingForBaseline && !waitingForPair &&
                reference.receivedAt != rule.lastReferenceReceivedAt) || reference.receivedAt > now ||
            now - reference.receivedAt > rule.maxAgeSeconds * 1_000L ||
            reference.acquiredAt > reference.receivedAt ||
            now - reference.acquiredAt > rule.maxAgeSeconds * 1_000L ||
            reference.uncertaintyMeters == null || !reference.uncertaintyMeters.isFinite() ||
            reference.uncertaintyMeters < 0.0)
    ) return rule.copy(inside = null)
    if (!position.latitude.isFinite() || position.latitude !in -90.0..90.0 ||
        !position.longitude.isFinite() || position.longitude !in -180.0..180.0 ||
        (position.receivedAt <= rule.configuredAt && !useExistingForBaseline && !waitingForPair &&
            (!dynamic || position.receivedAt != rule.lastObservationAt)) || position.receivedAt > now ||
        now - position.receivedAt > rule.maxAgeSeconds * 1_000L ||
        rule.lastObservationAt?.let { position.receivedAt < it || (!dynamic && position.receivedAt == it) } == true
    ) return if (dynamic) rule.copy(inside = null) else rule
    val fix = position.acquiredAt
    if (fix == null && !rule.allowUnknownFixTime) return if (dynamic) rule.copy(inside = null) else rule
    if (fix != null && (fix > position.receivedAt || now - fix > rule.maxAgeSeconds * 1_000L ||
            rule.lastFixAt?.let { fix < it || (!dynamic && fix == it) } == true)
    ) return if (dynamic) rule.copy(inside = null) else rule
    val uncertainty = position.uncertaintyMeters ?: 0.0
    if (!uncertainty.isFinite() || uncertainty < 0.0) return if (dynamic) rule.copy(inside = null) else rule
    if (dynamic) {
        requireNotNull(reference)
        if (rule.lastReferenceReceivedAt?.let { reference.receivedAt < it } == true ||
            rule.lastReferenceFixAt?.let { requireNotNull(reference.acquiredAt) < it } == true
        ) return rule.copy(inside = null)
        val participantChanged = rule.lastObservationAt == null ||
            (position.receivedAt > rule.lastObservationAt &&
                (fix == null || rule.lastFixAt == null || fix > rule.lastFixAt))
        val referenceChanged = rule.lastReferenceFixAt == null || requireNotNull(reference.acquiredAt) > rule.lastReferenceFixAt
        if (!participantChanged && !referenceChanged) return rule
    }
    val distance = geographicDistanceMeters(
        reference?.latitude ?: rule.latitude, reference?.longitude ?: rule.longitude,
        position.latitude, position.longitude,
    )
    val totalUncertainty = uncertainty + (reference?.uncertaintyMeters ?: 0.0)
    val hysteresis = (rule.radiusMeters * 0.1).coerceIn(10.0, 100.0)
    val wasInside = if (rule.lastObservationAt == null ||
        position.receivedAt - rule.lastObservationAt > (if (dynamic) rule.maxAgeSeconds * 1_000L else 86_400_000L) ||
        (dynamic && rule.lastReferenceReceivedAt?.let {
            requireNotNull(reference).receivedAt - it > rule.maxAgeSeconds * 1_000L
        } == true)
    ) null else rule.inside
    val nextInside = when {
        distance + totalUncertainty <= rule.radiusMeters -> true
        distance - totalUncertainty >= rule.radiusMeters + hysteresis -> false
        else -> wasInside
    }
    val accepted = rule.copy(
        inside = nextInside,
        lastObservationAt = position.receivedAt,
        lastFixAt = fix ?: rule.lastFixAt,
        lastReferenceReceivedAt = reference?.receivedAt ?: rule.lastReferenceReceivedAt,
        lastReferenceFixAt = reference?.acquiredAt ?: rule.lastReferenceFixAt,
    )
    if (wasInside == null || nextInside == null || wasInside == nextInside) return accepted
    return accepted.copy(
        lastEventAt = now,
        lastEvent = if (nextInside) "ENTERED" else "LEFT",
        lastEventMessage = if (nextInside) rule.entryMessage else rule.exitMessage,
    )
}
