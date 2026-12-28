package org.emergencyham.androidgateway.gateways.meshcore

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend

internal sealed interface MeshCoreTransmit {
    data class Direct(
        val contactId: String, val publicKey: String, val name: String, val handle: String, val text: String,
    ) : MeshCoreTransmit
    data class Channel(val index: Int, val name: String, val text: String) : MeshCoreTransmit
    data object ZeroHopAdvert : MeshCoreTransmit
}

internal class MeshCoreTransmitUncertain(message: String) : IllegalStateException(message)

internal fun Contact.isEligibleMeshCoreDirect(): Boolean =
    transport == ContactTransport.MESHCORE && gatewayEnabled && verified &&
        reviewStatus == "APPROVED" && canSend(MessageScope.DIRECT)

internal fun validateMeshCoreDirectoryContact(contact: Contact?, request: MeshCoreTransmit.Direct, matchingKeys: Int) {
    require(contact != null && contact.isEligibleMeshCoreDirect()) {
        "Select an approved, verified, enabled MeshCore direct contact."
    }
    require(contact.id == request.contactId && contact.meshCorePublicKey == request.publicKey &&
        contact.displayName == request.name && contact.ehnHandle == request.handle && matchingKeys == 1
    ) { "The contact changed or its key is not unique. Review the directory and confirm again." }
}

internal suspend fun prepareMeshCoreInboxSend(
    dao: GatewayDao,
    state: MeshCoreState,
    recipient: String,
    text: String,
    groupChannel: Int? = null,
    defaultGroup: String = "",
): Result<MeshCoreTransmit> {
    return try {
        if (recipient.startsWith("&")) {
            val group = recipient.removePrefix("&")
            require(group.isEmpty() || (defaultGroup.isNotBlank() && group.equals(defaultGroup, ignoreCase = true))) {
                "Only the configured default group can use the MeshCore group channel."
            }
            require(state.phase == "VERIFIED" && state.channelsComplete && state.verificationId.isNotBlank()) {
                "MeshCore must be verified with a complete channel inventory."
            }
            val channel = requireNotNull(state.groupChannel(groupChannel, defaultGroup)) {
                "Select a configured MeshCore group channel in Settings."
            }
            return Result.success(MeshCoreTransmit.Channel(channel.index, channel.name, meshCoreText(text)))
        }
        require(recipient.startsWith("@") && recipient.length > 1) { "Select a direct @contact." }
        val contact = requireNotNull(dao.findContactsByName(recipient.drop(1)).singleOrNull()) {
            "No unique local contact matches $recipient."
        }
        val key = requireNotNull(contact.meshCorePublicKey) { "Select a MeshCore contact." }
        val request = MeshCoreTransmit.Direct(contact.id, key, contact.displayName, contact.ehnHandle, meshCoreText(text))
        validateMeshCoreDirectoryContact(contact, request, dao.countMeshCoreContactsForKey(key))
        require(state.phase == "VERIFIED" && state.contactsComplete && state.verificationId.isNotBlank()) {
            "MeshCore must be verified with a complete node inventory."
        }
        require(key != state.nodePublicKey && state.contacts.any { it.publicKey == key } &&
            state.contacts.count { it.publicKey.startsWith(key.take(12)) } == 1
        ) { "Select a unique contact from the companion node inventory." }
        Result.success(request)
    } catch (error: IllegalArgumentException) {
        Result.failure(error)
    }
}

internal fun meshCoreOutboundRecord(
    request: MeshCoreTransmit,
    fromInbox: Boolean,
    now: Long,
    groupKey: String = "&",
    scheduledAdvert: Boolean = false,
): Pair<Conversation, Message> {
    val direct = request as? MeshCoreTransmit.Direct
    val channel = request as? MeshCoreTransmit.Channel
    require(!fromInbox || direct != null || channel != null) { "Inbox sending requires a contact or group channel." }
    val conversation = if (fromInbox) {
        if (direct != null) {
            Conversation("meshcore:${direct.contactId}", direct.name, contactId = direct.contactId, createdAt = now, updatedAt = now)
        } else {
            Conversation("mesh-group:$groupKey", "MeshCore group $groupKey", groupKey = groupKey, createdAt = now, updatedAt = now)
        }
    } else {
        Conversation("log-meshcore", "MeshCore diagnostics", createdAt = now, updatedAt = now)
    }
    val message = Message(
        id = newId(if (fromInbox) "meshcore-out" else "meshcore-log"),
        conversationId = conversation.id, direction = "OUTBOUND", sourceTransport = "MESHCORE",
        sourceAddress = null, destinationTransport = "MESHCORE",
        destinationAddress = when (request) {
            is MeshCoreTransmit.Direct -> request.publicKey
            is MeshCoreTransmit.Channel -> "channel ${request.index}"
            MeshCoreTransmit.ZeroHopAdvert -> "zero-hop advert"
        },
        body = when (request) {
            is MeshCoreTransmit.Direct -> request.text
            is MeshCoreTransmit.Channel -> request.text
            MeshCoreTransmit.ZeroHopAdvert -> if (scheduledAdvert) "Scheduled zero-hop advert" else "Manual zero-hop advert"
        },
        state = "SUBMITTING", createdAt = now, updatedAt = now, isEhnTraffic = fromInbox,
        conversationScope = if (fromInbox && channel != null) "GROUP" else "DIRECT",
        groupKey = if (fromInbox && channel != null) groupKey else null,
    )
    return conversation to message
}

internal fun meshCoreText(text: String): String {
    val trimmed = text.trim()
    require(trimmed.isNotEmpty() && trimmed.length <= 133 &&
        trimmed.all { it in ' '..'~' || it in "\r\n\t" }
    ) { "Enter 1-133 bytes of ASCII plaintext." }
    return trimmed
}

internal fun meshCoreTransmitPayload(request: MeshCoreTransmit, timestamp: Long): ByteArray {
    require(timestamp in 0..0xffffffffL) { "Phone time is outside the MeshCore timestamp range." }
    val time = ByteArray(4) { (timestamp shr (8 * it)).toByte() }
    return when (request) {
        is MeshCoreTransmit.Direct -> {
            require(request.publicKey.matches(Regex("[0-9a-f]{64}"))) { "Invalid MeshCore contact key." }
            val prefix = ByteArray(6) { request.publicKey.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            byteArrayOf(2, 0, 0) + time + prefix + meshCoreText(request.text).toByteArray(Charsets.US_ASCII)
        }
        is MeshCoreTransmit.Channel -> {
            require(request.index in 0..255) { "Invalid MeshCore channel." }
            byteArrayOf(3, 0, request.index.toByte()) + time + meshCoreText(request.text).toByteArray(Charsets.US_ASCII)
        }
        MeshCoreTransmit.ZeroHopAdvert -> byteArrayOf(7)
    }
}
