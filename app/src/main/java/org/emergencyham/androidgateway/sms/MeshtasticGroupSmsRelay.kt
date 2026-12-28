package org.emergencyham.androidgateway.sms

import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.gateways.meshtastic.MeshLogEvent

sealed interface MeshGroupSmsResult {
    data object NotApplicable : MeshGroupSmsResult
    data class Blocked(val reason: String) : MeshGroupSmsResult
    data class Submitted(val outcome: GroupSmsOutcome) : MeshGroupSmsResult
}

class MeshtasticGroupSmsRelay(
    private val dao: GatewayDao,
    private val fanout: suspend (String, String, String) -> GroupSmsOutcome,
) {
    suspend fun relay(
        event: MeshLogEvent,
        inbound: Message,
        groupChannel: Int,
        defaultGroup: String,
    ): MeshGroupSmsResult {
        if (inbound.conversationScope != "GROUP" || !event.isFromRemoteNode ||
            !(event.isDirectToLocalNode || (event.destination == "broadcast" && event.channelIndex == groupChannel))
        ) return MeshGroupSmsResult.NotApplicable
        val group = defaultGroup.ifBlank { "&" }
        if (!inbound.groupKey.equals(group, ignoreCase = true)) {
            return MeshGroupSmsResult.Blocked("Only the configured default group can relay to SMS.")
        }
        if (inbound.protocolMessageId.isNullOrBlank() || inbound.protocolMessageId == "0") {
            return MeshGroupSmsResult.Blocked("Mesh packet has no usable ID; duplicate-safe relay is not possible.")
        }
        val source = dao.findRegistrationCandidate(mesh = inbound.sourceAddress.orEmpty()).singleOrNull()
            ?: return MeshGroupSmsResult.Blocked("Mesh sender is no longer uniquely identified.")
        if (source.transport != ContactTransport.MESHTASTIC || !source.enabled ||
            !source.gatewayEnabled || !source.verified || source.reviewStatus != "APPROVED" ||
            !source.ehnHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))
        ) return MeshGroupSmsResult.Blocked("Mesh sender must be an approved, verified, enabled contact with a valid handle.")
        return MeshGroupSmsResult.Submitted(fanout("@${source.ehnHandle}: ${inbound.body}", group, source.id))
    }
}
