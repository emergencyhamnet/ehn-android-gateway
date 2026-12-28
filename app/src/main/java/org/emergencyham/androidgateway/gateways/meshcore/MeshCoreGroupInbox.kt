package org.emergencyham.androidgateway.gateways.meshcore

import java.security.MessageDigest
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ReceivedPacket
import org.emergencyham.androidgateway.data.newId

internal class MeshCoreGroupInbox(private val dao: GatewayDao) {
    suspend fun stage(event: MeshCoreInbound, localNodeKey: String, channel: Int?, group: String, now: Long) {
        val text = event.text?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (event.isDirect || channel == null || event.destination != "channel $channel") return
        require(localNodeKey.matches(Regex("[0-9a-f]{64}"))) { "Missing MeshCore local node identity." }
        dao.insertMessage(Message(
            id = newId("meshcore-group-waiting"), conversationId = "log-meshcore",
            direction = "INBOUND", sourceTransport = "MESHCORE", sourceAddress = localNodeKey,
            destinationTransport = "MESHCORE", destinationAddress = event.destination,
            body = text, protocolMessageId = event.senderTimestamp?.toString(),
            state = "GROUP_WAITING", groupKey = group.ifBlank { "&" },
            createdAt = now, updatedAt = now,
        ))
    }

    suspend fun resolve(state: MeshCoreState, channel: Int?, group: String, now: Long): List<Message> {
        if (state.phase != "VERIFIED" || !state.channelsComplete || state.nodePublicKey.isBlank()) return emptyList()
        val result = mutableListOf<Message>()
        for (pending in dao.pendingMeshCoreGroupMessages(state.nodePublicKey)) {
            if (state.groupChannel(channel, group) == null || pending.destinationAddress != "channel $channel" ||
                !pending.groupKey.equals(group.ifBlank { "&" }, ignoreCase = true) ||
                channel == null
            ) {
                dao.updateMessage(pending.copy(state = "GROUP_BLOCKED", updatedAt = now))
                continue
            }
            val timestamp = pending.protocolMessageId?.toLongOrNull()
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in listOf(state.nodePublicKey, channel.toString(), timestamp.toString(), pending.body)) {
                digest.update(part.toByteArray(Charsets.UTF_8))
                digest.update(0.toByte())
            }
            val deduplicationKey = "meshcore-group:" +
                digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val duplicate = timestamp != null && timestamp != 0L && dao.insertReceivedPacket(
                ReceivedPacket(
                    id = newId("meshcore-group"), deduplicationKey = deduplicationKey,
                    sourceAddress = state.nodePublicKey, destinationAddress = "channel $channel",
                    protocolMessageId = timestamp.toString(), information = "", receivedAt = now,
                ),
            ) == -1L
            if (duplicate) {
                dao.updateMessage(pending.copy(state = "GROUP_DUPLICATE", updatedAt = now))
                continue
            }
            val groupKey = group.ifBlank { "&" }
            val conversationId = "mesh-group:$groupKey"
            dao.insertConversation(Conversation(
                conversationId, "MeshCore group $groupKey", groupKey = groupKey,
                createdAt = pending.createdAt, updatedAt = now,
            ))
            val inbound = Message(
                id = newId("meshcore-group-in"), conversationId = conversationId, direction = "INBOUND",
                sourceTransport = "MESHCORE", sourceAddress = "channel $channel",
                destinationTransport = "LOCAL", destinationAddress = "&", body = pending.body,
                protocolMessageId = pending.protocolMessageId,
                state = if (timestamp == null || timestamp == 0L) "RELAY_BLOCKED" else "RELAY_PENDING",
                conversationScope = "GROUP", groupKey = groupKey, isEhnTraffic = true,
                createdAt = pending.createdAt, updatedAt = now,
            )
            dao.insertMessage(inbound)
            dao.updateMessage(pending.copy(
                state = if (inbound.state == "RELAY_PENDING") "GROUP_PROCESSED" else "GROUP_NO_TIMESTAMP",
                updatedAt = now,
            ))
            if (inbound.state == "RELAY_PENDING") result.add(inbound)
        }
        return result
    }
}
