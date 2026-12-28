package org.emergencyham.androidgateway.gateways.meshcore

import java.security.MessageDigest
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ReceivedPacket
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend
import org.emergencyham.androidgateway.messaging.parseEhnMessage

internal sealed interface MeshCoreRelayCandidate {
    val messageId: String
    val sourceKey: String
}

internal data class MeshCoreSmsCandidate(
    override val messageId: String,
    val localNodeKey: String,
    val verificationId: String,
    val sourceId: String,
    override val sourceKey: String,
    val sourceHandle: String,
    val destinationId: String,
    val destinationHandle: String,
    val destinationNumber: String,
    val text: String,
) : MeshCoreRelayCandidate

internal sealed interface MeshCoreSmsPreparation {
    data object NotApplicable : MeshCoreSmsPreparation
    data class Blocked(val reason: String) : MeshCoreSmsPreparation
    data class Ready(val candidate: MeshCoreSmsCandidate) : MeshCoreSmsPreparation
}

internal suspend fun prepareMeshCoreSmsRelay(
    dao: GatewayDao,
    state: MeshCoreState,
    source: Contact,
    messageId: String,
    senderTimestamp: Long?,
    text: String,
    now: Long,
): MeshCoreSmsPreparation {
    val parsed = parseEhnMessage(text).getOrNull() ?: return MeshCoreSmsPreparation.NotApplicable
    if (parsed.scope != MessageScope.DIRECT) return MeshCoreSmsPreparation.NotApplicable
    val destination = dao.findContactsByRawHandle(parsed.recipientToken.removePrefix("@")).singleOrNull()
        ?: return MeshCoreSmsPreparation.NotApplicable
    if (destination.transport != ContactTransport.SMS) return MeshCoreSmsPreparation.NotApplicable
    if (!destination.canSend(MessageScope.DIRECT) || !destination.smsEnabled ||
        !destination.verified || destination.reviewStatus != "APPROVED"
    ) return MeshCoreSmsPreparation.Blocked("SMS recipient must be an approved, verified, enabled direct contact.")
    val number = destination.smsNumber?.takeIf { it.isNotBlank() }
        ?: return MeshCoreSmsPreparation.Blocked("SMS recipient has no phone number.")
    if (!source.ehnHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))) {
        return MeshCoreSmsPreparation.Blocked("MeshCore sender has no valid EHN handle.")
    }
    if (senderTimestamp == null || senderTimestamp == 0L) {
        return MeshCoreSmsPreparation.Blocked("MeshCore sender timestamp is unavailable; duplicate-safe relay is not possible.")
    }
    val key = requireNotNull(source.meshCorePublicKey)
    if (!reserveMeshCoreRelay(dao, "meshcore-sms", state.nodePublicKey, key, senderTimestamp, text, now)) {
        return MeshCoreSmsPreparation.Blocked("Duplicate MeshCore message; SMS not sent again.")
    }
    return MeshCoreSmsPreparation.Ready(
        MeshCoreSmsCandidate(
            messageId, state.nodePublicKey, state.verificationId, source.id, key, source.ehnHandle,
            destination.id, destination.ehnHandle, number, "@${source.ehnHandle}: ${parsed.body}",
        ),
    )
}

internal suspend fun reserveMeshCoreRelay(
    dao: GatewayDao,
    namespace: String,
    localNodeKey: String,
    sourceKey: String,
    senderTimestamp: Long,
    text: String,
    now: Long,
): Boolean {
    val digest = MessageDigest.getInstance("SHA-256")
    for (part in listOf(localNodeKey, sourceKey, senderTimestamp.toString(), text)) {
        digest.update(part.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
    }
    val deduplicationKey = "$namespace:" + digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    return dao.insertReceivedPacket(
        ReceivedPacket(
            id = newId(namespace), deduplicationKey = deduplicationKey,
            sourceAddress = sourceKey, destinationAddress = localNodeKey,
            protocolMessageId = senderTimestamp.toString(), information = "", receivedAt = now,
        ),
    ) != -1L
}

internal suspend fun validateMeshCoreSmsRelay(
    dao: GatewayDao,
    state: MeshCoreState,
    candidate: MeshCoreSmsCandidate,
) {
    require(state.phase == "VERIFIED" && state.contactsComplete &&
        state.nodePublicKey == candidate.localNodeKey && state.verificationId == candidate.verificationId &&
        candidate.sourceKey != state.nodePublicKey &&
        state.contacts.count { it.publicKey.startsWith(candidate.sourceKey.take(12)) } == 1 &&
        state.contacts.any { it.publicKey == candidate.sourceKey }
    ) { "MeshCore node inventory changed before relay." }
    val source = dao.findMeshCoreContactsForKey(candidate.sourceKey).singleOrNull()
    require(source != null && source.id == candidate.sourceId && source.ehnHandle == candidate.sourceHandle &&
        source.transport == ContactTransport.MESHCORE && source.enabled && source.gatewayEnabled &&
        source.verified && source.reviewStatus == "APPROVED"
    ) { "MeshCore sender is no longer authorized." }
    val destination = dao.getContact(candidate.destinationId)
    require(destination != null && destination.ehnHandle == candidate.destinationHandle &&
        destination.transport == ContactTransport.SMS && destination.smsNumber == candidate.destinationNumber &&
        destination.smsEnabled && destination.verified && destination.reviewStatus == "APPROVED" &&
        destination.canSend(MessageScope.DIRECT)
    ) { "SMS recipient changed or is no longer authorized." }
}
