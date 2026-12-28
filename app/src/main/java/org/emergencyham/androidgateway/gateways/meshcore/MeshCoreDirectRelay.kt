package org.emergencyham.androidgateway.gateways.meshcore

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.parseEhnMessage

internal data class MeshCoreDirectCandidate(
    override val messageId: String,
    val localNodeKey: String,
    val verificationId: String,
    val sourceId: String,
    override val sourceKey: String,
    val sourceHandle: String,
    val request: MeshCoreTransmit.Direct,
) : MeshCoreRelayCandidate

internal sealed interface MeshCoreDirectPreparation {
    data object NotApplicable : MeshCoreDirectPreparation
    data class Blocked(val reason: String) : MeshCoreDirectPreparation
    data class Ready(val candidate: MeshCoreDirectCandidate) : MeshCoreDirectPreparation
}

internal suspend fun prepareMeshCoreDirectRelay(
    dao: GatewayDao,
    state: MeshCoreState,
    source: Contact,
    messageId: String,
    senderTimestamp: Long?,
    text: String,
    now: Long,
): MeshCoreDirectPreparation {
    val parsed = parseEhnMessage(text).getOrNull() ?: return MeshCoreDirectPreparation.NotApplicable
    if (parsed.scope != MessageScope.DIRECT) return MeshCoreDirectPreparation.NotApplicable
    val destination = dao.findContactsByRawHandle(parsed.recipientToken.removePrefix("@")).singleOrNull()
        ?: return MeshCoreDirectPreparation.NotApplicable
    if (destination.transport != ContactTransport.MESHCORE) return MeshCoreDirectPreparation.NotApplicable
    fun blocked(reason: String) = MeshCoreDirectPreparation.Blocked(reason)
    val sourceKey = requireNotNull(source.meshCorePublicKey)
    val key = destination.meshCorePublicKey ?: return blocked("Mesh recipient has no node key.")
    if (destination.id == source.id || key == sourceKey) return blocked("A message cannot be relayed back to its sender.")
    if (!source.ehnHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))) return blocked("Mesh sender has no valid EHN handle.")
    if (senderTimestamp == null || senderTimestamp == 0L) {
        return blocked("MeshCore sender timestamp is unavailable; duplicate-safe relay is not possible.")
    }
    val forwarded = try {
        meshCoreText("@${source.ehnHandle}: ${parsed.body}")
    } catch (error: IllegalArgumentException) {
        return blocked("Relayed MeshCore text: ${error.message}")
    }
    val request = MeshCoreTransmit.Direct(destination.id, key, destination.displayName, destination.ehnHandle, forwarded)
    val candidate = MeshCoreDirectCandidate(
        messageId, state.nodePublicKey, state.verificationId, source.id, sourceKey, source.ehnHandle, request,
    )
    try {
        validateMeshCoreDirectRelay(dao, state, candidate)
    } catch (error: IllegalArgumentException) {
        return blocked(error.message ?: "Mesh relay is not eligible.")
    }
    if (!reserveMeshCoreRelay(dao, "meshcore-direct", state.nodePublicKey, sourceKey, senderTimestamp, text, now)) {
        return blocked("Duplicate MeshCore message; mesh text not sent again.")
    }
    return MeshCoreDirectPreparation.Ready(candidate)
}

internal suspend fun validateMeshCoreDirectRelay(
    dao: GatewayDao,
    state: MeshCoreState,
    candidate: MeshCoreDirectCandidate,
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
    val request = candidate.request
    require(request.publicKey != state.nodePublicKey && request.publicKey != candidate.sourceKey &&
        state.contacts.any { it.publicKey == request.publicKey } &&
        state.contacts.count { it.publicKey.startsWith(request.publicKey.take(12)) } == 1 &&
        dao.findContactsByRawHandle(request.handle).singleOrNull()?.id == request.contactId
    ) { "MeshCore recipient must uniquely match the companion inventory." }
    validateMeshCoreDirectoryContact(
        dao.getContact(request.contactId), request, dao.countMeshCoreContactsForKey(request.publicKey),
    )
}
