package org.emergencyham.androidgateway.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "proximity_actions",
    indices = [Index("ruleId"), Index(value = ["state", "expiresAt"])],
)
data class ProximityAction(
    @PrimaryKey val id: String,
    val ruleId: String,
    val ruleConfiguredAt: Long,
    val event: String,
    val message: String,
    val eventAt: Long,
    val expiresAt: Long,
    val state: String,
    val updatedAt: Long,
    val detail: String? = null,
)
