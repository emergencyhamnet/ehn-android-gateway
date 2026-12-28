package org.emergencyham.androidgateway.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "movement_rules",
    foreignKeys = [ForeignKey(
        entity = Contact::class, parentColumns = ["id"], childColumns = ["contactId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class MovementRule(
    @PrimaryKey val contactId: String,
    val enabled: Boolean = false,
    val thresholdMeters: Int = 100,
    val allowUnknownFixTime: Boolean = false,
    val allowUnknownPrecision: Boolean = false,
    val configuredAt: Long,
    val baselineLatitude: Double? = null,
    val baselineLongitude: Double? = null,
    val baselinePrecisionBits: Int? = null,
    val lastObservationAt: Long? = null,
    val lastFixAt: Long? = null,
    val lastAlertAt: Long? = null,
    val lastAlertDistanceMeters: Int? = null,
    @ColumnInfo(defaultValue = "''") val message: String = "",
)

internal fun evaluateMovement(rule: MovementRule, position: ParticipantPosition, now: Long): MovementRule {
    if (!rule.enabled || position.receivedAt <= rule.configuredAt ||
        position.receivedAt > now || now - position.receivedAt > 3_600_000L ||
        rule.lastObservationAt?.let { position.receivedAt <= it } == true
    ) return rule
    val fixAt = position.acquiredAt
    if (fixAt == null && !rule.allowUnknownFixTime) return rule
    if (fixAt != null && (fixAt > position.receivedAt || now - fixAt > 3_600_000L ||
            rule.lastFixAt?.let { fixAt <= it } == true)
    ) return rule
    // Resolution bits do not establish the GPS fix's actual accuracy.
    if (!rule.allowUnknownPrecision) return rule
    if (position.precisionBits != null && position.precisionBits !in 1..32) return rule

    val last = rule.lastObservationAt
    val baselineLat = rule.baselineLatitude
    val baselineLon = rule.baselineLongitude
    val reset = last == null || position.receivedAt - last > 86_400_000L ||
        baselineLat == null || baselineLon == null
    val accepted = rule.copy(
        lastObservationAt = position.receivedAt,
        lastFixAt = fixAt ?: rule.lastFixAt,
    )
    if (reset) return accepted.copy(
        baselineLatitude = position.latitude, baselineLongitude = position.longitude,
        baselinePrecisionBits = position.precisionBits,
    )

    val distance = geographicDistanceMeters(
        requireNotNull(baselineLat), requireNotNull(baselineLon), position.latitude, position.longitude,
    )
    fun uncertainty(bits: Int?): Double =
        if (bits == null) 0.0 else Math.scalb(0.0000001, 32 - bits) * 157_500.0
    if (distance - uncertainty(rule.baselinePrecisionBits) - uncertainty(position.precisionBits) <
        rule.thresholdMeters
    ) return accepted
    if (rule.lastAlertAt?.let { now < it || now - it < 300_000L } == true) return accepted
    return accepted.copy(
        baselineLatitude = position.latitude, baselineLongitude = position.longitude,
        baselinePrecisionBits = position.precisionBits,
        lastAlertAt = now, lastAlertDistanceMeters = distance.toInt(),
    )
}
