package org.emergencyham.androidgateway.sms

import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.gateways.meshtastic.MeshLogEvent
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend
import org.emergencyham.androidgateway.messaging.parseEhnMessage

sealed interface MeshSmsRelayResult {
    data object NotApplicable : MeshSmsRelayResult
    data object Submitted : MeshSmsRelayResult
    data class Blocked(val reason: String) : MeshSmsRelayResult
    data class Uncertain(val reason: String) : MeshSmsRelayResult
}

class MeshtasticSmsRelay(
    private val dao: GatewayDao,
    private val send: suspend (String, String) -> Result<Unit>,
) {
    suspend fun relay(event: MeshLogEvent, inbound: Message): MeshSmsRelayResult {
        if (!event.isDirectToLocalNode || !event.isFromRemoteNode) return MeshSmsRelayResult.NotApplicable
        val text = event.text?.trim().orEmpty()
        if (Regex("^@[A-Za-z0-9_.-]+:\\s+\\S").containsMatchIn(text)) return MeshSmsRelayResult.NotApplicable
        val parsed = parseEhnMessage(text).getOrNull() ?: return MeshSmsRelayResult.NotApplicable
        if (parsed.scope != MessageScope.DIRECT) return MeshSmsRelayResult.NotApplicable
        val destination = dao.findContactsByName(parsed.recipientToken.removePrefix("@")).singleOrNull()
            ?: return MeshSmsRelayResult.NotApplicable
        if (destination.transport != ContactTransport.SMS) return MeshSmsRelayResult.NotApplicable
        fun blocked(reason: String) = MeshSmsRelayResult.Blocked(reason)
        if (inbound.protocolMessageId.isNullOrBlank() || inbound.protocolMessageId == "0") {
            return blocked("Mesh packet has no usable ID; duplicate-safe relay is not possible.")
        }
        val source = dao.findRegistrationCandidate(mesh = inbound.sourceAddress.orEmpty()).singleOrNull()
            ?: return blocked("Mesh sender is no longer uniquely identified.")
        if (source.transport != ContactTransport.MESHTASTIC || !source.enabled ||
            !source.gatewayEnabled || !source.verified || source.reviewStatus != "APPROVED"
        ) return blocked("Mesh sender must be an approved, verified, enabled contact.")
        if (!destination.canSend(MessageScope.DIRECT) || !destination.smsEnabled ||
            !destination.verified || destination.reviewStatus != "APPROVED"
        ) return blocked("SMS recipient must be an approved, verified, enabled direct contact.")
        val number = destination.smsNumber?.takeIf { it.isNotBlank() }
            ?: return blocked("SMS recipient has no phone number.")
        if (!source.ehnHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))) {
            return blocked("Mesh sender has no valid EHN handle.")
        }
        return send(number, "@${source.ehnHandle}: ${parsed.body}").fold(
            onSuccess = { MeshSmsRelayResult.Submitted },
            onFailure = { MeshSmsRelayResult.Uncertain(it.message ?: "SMS submission failed.") },
        )
    }
}
