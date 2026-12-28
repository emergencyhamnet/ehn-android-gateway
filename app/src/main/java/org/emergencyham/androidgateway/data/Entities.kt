package org.emergencyham.androidgateway.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "contacts",
    indices = [Index(value = ["ehnHandle"], unique = true)],
)
data class Contact(
    @PrimaryKey val id: String,
    val displayName: String,
    val ehnHandle: String = "",
    val preferredRoute: String = "ACTIVE_GATEWAY",
    val smsNumber: String? = null,
    val rcsName: String? = null,
    val reviewStatus: String = "APPROVED",
    val aprsAddress: String? = null,
    val meshtasticNodeId: String? = null,
    val smsEnabled: Boolean = true,
    val gatewayEnabled: Boolean = true,
    val messagingMode: String = "BOTH", // DIRECT, GROUP, or BOTH
    @Deprecated("Derived from messagingMode; do not expose as a separate setting")
    val groupEnabled: Boolean = false,
    val verified: Boolean = false,
    val enabled: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
    val meshCorePublicKey: String? = null,
    @ColumnInfo(defaultValue = "0") val positionEnabled: Boolean = false,
    val positionEnabledAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val meshCoreRequestsEnabled: Boolean = false,
    val meshCoreRequestsEnabledAt: Long? = null,
    val meshCoreRequestStatus: String? = null,
    @ColumnInfo(defaultValue = "0") val meshCorePollingEnabled: Boolean = false,
    @ColumnInfo(defaultValue = "10") val meshCorePollingIntervalMinutes: Int = 10,
)

@Entity(
    tableName = "participant_positions",
    foreignKeys = [
        ForeignKey(
            entity = Contact::class,
            parentColumns = ["id"],
            childColumns = ["contactId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ParticipantPosition(
    @PrimaryKey val contactId: String,
    val transport: String,
    val endpoint: String,
    val latitude: Double,
    val longitude: Double,
    val receivedAt: Long,
    val acquiredAt: Long? = null,
    val provenance: String,
    val reportedTimestamp: String? = null,
    val precisionBits: Int? = null,
    val lastMeshCoreAdvertTimestamp: Long? = null,
)

@Entity(tableName = "meshcore_position_requests", indices = [Index("createdAt"), Index("endpoint")])
data class MeshCorePositionRequest(
    @PrimaryKey val id: String,
    val contactId: String,
    val endpoint: String,
    val permissionAt: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val state: String,
)

@Entity(
    tableName = "groups",
    indices = [Index(value = ["groupKey"], unique = true)],
)
data class Group(
    @PrimaryKey val id: String,
    val groupKey: String,
    val displayName: String,
    val isDefault: Boolean,
    val enabled: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "group_members",
    primaryKeys = ["groupId", "contactId"],
    foreignKeys = [
        ForeignKey(
            entity = Group::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Contact::class,
            parentColumns = ["id"],
            childColumns = ["contactId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("contactId")],
)
data class GroupMember(
    val groupId: String,
    val contactId: String,
)

@Entity(tableName = "conversations")
data class Conversation(
    @PrimaryKey val id: String,
    val title: String,
    val contactId: String? = null,
    val groupKey: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = Conversation::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("conversationId"),
        Index(value = ["sourceTransport", "sourceAddress", "protocolMessageId"]),
    ],
)
data class Message(
    @PrimaryKey val id: String,
    val conversationId: String,
    val direction: String,
    val sourceTransport: String,
    val sourceAddress: String?,
    val destinationTransport: String?,
    val destinationAddress: String?,
    val body: String,
    val protocolMessageId: String? = null,
    val state: String,
    val createdAt: Long,
    val updatedAt: Long,
    val conversationScope: String = "DIRECT",
    val groupKey: String? = null,
    val isEhnTraffic: Boolean = false,
    val groupDeliveryId: String? = null,
)

@Entity(
    tableName = "pending_meshcore_inbox",
    foreignKeys = [
        ForeignKey(
            entity = Message::class,
            parentColumns = ["id"],
            childColumns = ["logMessageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PendingMeshCoreInbox(
    @PrimaryKey val logMessageId: String,
    val localNodeKey: String,
    val senderPrefix: String,
    val text: String,
    val senderTimestamp: Long? = null,
)

@Entity(
    tableName = "delivery_attempts",
    foreignKeys = [
        ForeignKey(
            entity = Message::class,
            parentColumns = ["id"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("messageId")],
)
data class DeliveryAttempt(
    @PrimaryKey val id: String,
    val messageId: String,
    val transport: String,
    val attemptNumber: Int,
    val outcome: String,
    val transportReference: String? = null,
    val errorDetail: String? = null,
    val attemptedAt: Long,
)

@Entity(
    tableName = "group_deliveries",
    indices = [Index("groupKey")],
)
data class GroupDelivery(
    @PrimaryKey val id: String,
    val groupKey: String,
    val body: String,
    val recipientCount: Int,
    val completedCount: Int = 0,
    val successfulCount: Int = 0,
    val failedCount: Int = 0,
    val uncertainCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "received_packets",
    indices = [
        Index(value = ["deduplicationKey"], unique = true),
        Index("receivedAt"),
    ],
)
data class ReceivedPacket(
    @PrimaryKey val id: String,
    val deduplicationKey: String,
    val sourceAddress: String,
    val destinationAddress: String,
    val protocolMessageId: String?,
    val information: String,
    val receivedAt: Long,
)

@Entity(
    tableName = "sms_mesh_relay_receipts",
    indices = [
        Index(value = ["contactId", "bodyHash", "receivedAt"]),
        Index(value = ["eventKey"], unique = true),
    ],
)
data class SmsMeshRelayReceipt(
    @PrimaryKey val id: String,
    val contactId: String,
    val bodyHash: String,
    val receivedAt: Long,
    val eventKey: String,
)

@Entity(tableName = "reply_contexts")
data class ReplyContext(
    @PrimaryKey val aprsAddress: String,
    val contactId: String,
    val updatedAt: Long,
    val expiresAt: Long,
)

fun newId(prefix: String): String = "$prefix-${UUID.randomUUID()}"

