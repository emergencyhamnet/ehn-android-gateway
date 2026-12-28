package org.emergencyham.androidgateway.gateways.meshtastic

import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend
import org.emergencyham.androidgateway.messaging.parseEhnMessage

internal sealed interface MeshtasticDirectRelayResult {
    data object NotApplicable : MeshtasticDirectRelayResult
    data object Written : MeshtasticDirectRelayResult
    data class Blocked(val reason: String) : MeshtasticDirectRelayResult
    data class Uncertain(val reason: String) : MeshtasticDirectRelayResult
}

internal class MeshtasticDirectRelay(
    private val dao: GatewayDao,
    private val send: suspend (String, String, String, String, String, String) -> Result<Unit>,
) {
    suspend fun relay(event: MeshLogEvent, inbound: Message): MeshtasticDirectRelayResult {
        if (!event.isDirectToLocalNode || !event.isFromRemoteNode) return MeshtasticDirectRelayResult.NotApplicable
        val text = event.text?.trim().orEmpty()
        if (Regex("^@[A-Za-z0-9_.-]+:\\s+\\S").containsMatchIn(text)) return MeshtasticDirectRelayResult.NotApplicable
        val parsed = parseEhnMessage(text).getOrNull() ?: return MeshtasticDirectRelayResult.NotApplicable
        if (parsed.scope != MessageScope.DIRECT) return MeshtasticDirectRelayResult.NotApplicable
        val destination = dao.findContactsByRawHandle(parsed.recipientToken.removePrefix("@")).singleOrNull()
            ?: return MeshtasticDirectRelayResult.NotApplicable
        if (destination.transport != ContactTransport.MESHTASTIC) return MeshtasticDirectRelayResult.NotApplicable
        fun blocked(reason: String) = MeshtasticDirectRelayResult.Blocked(reason)
        if (inbound.protocolMessageId.isNullOrBlank() || inbound.protocolMessageId == "0") {
            return blocked("Mesh packet has no usable ID; duplicate-safe relay is not possible.")
        }
        val source = dao.findRegistrationCandidate(mesh = inbound.sourceAddress.orEmpty()).singleOrNull()
            ?: return blocked("Mesh sender is no longer uniquely identified.")
        if (source.transport != ContactTransport.MESHTASTIC || !source.enabled ||
            !source.gatewayEnabled || !source.verified || source.reviewStatus != "APPROVED"
        ) return blocked("Mesh sender must be an approved, verified, enabled contact.")
        if (destination.id == source.id || destination.meshtasticNodeId == source.meshtasticNodeId) {
            return blocked("A message cannot be relayed back to its sender.")
        }
        if (!destination.canSend(MessageScope.DIRECT) || !destination.gatewayEnabled ||
            !destination.verified || destination.reviewStatus != "APPROVED"
        ) return blocked("Mesh recipient must be an approved, verified, enabled direct contact.")
        val node = destination.meshtasticNodeId
            ?: return blocked("Mesh recipient has no node ID.")
        if (dao.findRegistrationCandidate(mesh = node).singleOrNull()?.id != destination.id) {
            return blocked("Mesh recipient node ID is not unique.")
        }
        if (!source.ehnHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))) {
            return blocked("Mesh sender has no valid EHN handle.")
        }
        val forwarded = "@${source.ehnHandle}: ${parsed.body}"
        if (forwarded.toByteArray(Charsets.UTF_8).size > 233) {
            return blocked("Relayed text exceeds 233 UTF-8 bytes.")
        }
        return send(source.id, requireNotNull(source.meshtasticNodeId), source.ehnHandle, destination.id, node, forwarded).fold(
            onSuccess = { MeshtasticDirectRelayResult.Written },
            onFailure = { MeshtasticDirectRelayResult.Uncertain(it.message ?: "Mesh submission failed.") },
        )
    }
}
