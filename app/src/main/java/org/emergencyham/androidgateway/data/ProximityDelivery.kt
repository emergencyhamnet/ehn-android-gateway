package org.emergencyham.androidgateway.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "proximity_deliveries",
    primaryKeys = ["actionId", "targetKey"],
    foreignKeys = [ForeignKey(
        entity = ProximityAction::class,
        parentColumns = ["id"],
        childColumns = ["actionId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("actionId")],
)
data class ProximityDelivery(
    val actionId: String,
    val targetKey: String,
    val gateway: String,
    val transport: String,
    val address: String,
    val contactId: String?,
    val groupKey: String?,
    val channelIndex: Int?,
    val state: String,
    val updatedAt: Long,
    val detail: String? = null,
    val senderHandle: String = "",
    val groupName: String? = null,
    val transportMessageId: String? = null,
)
