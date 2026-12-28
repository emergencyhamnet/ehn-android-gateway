package org.emergencyham.androidgateway.sms

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.parseEhnMessage

sealed interface SmsMeshGroupResult {
    data object NotApplicable : SmsMeshGroupResult
    data class Blocked(val reason: String) : SmsMeshGroupResult
    data class Submitted(val meshWritten: Boolean, val smsSubmitted: Int, val failures: List<String>) : SmsMeshGroupResult
}

class SmsMeshGroupRelay(
    private val dao: GatewayDao,
    private val broadcast: suspend (Contact, String) -> Result<Unit>,
    private val fanout: suspend (String, String, String) -> GroupSmsOutcome,
    private val gateway: String = "MESHTASTIC",
    private val disabledReason: String? = null,
) {
    suspend fun relay(
        source: Contact,
        body: String,
        activeGateway: String,
        defaultGroup: String,
        notificationTimestamp: Long?,
        existingNotification: Boolean,
        now: Long,
        eventKey: String,
    ): SmsMeshGroupResult {
        val parsed = parseEhnMessage(body).getOrNull() ?: return SmsMeshGroupResult.NotApplicable
        if (activeGateway != gateway || parsed.scope != MessageScope.GROUP) return SmsMeshGroupResult.NotApplicable
        if (disabledReason != null) return SmsMeshGroupResult.Blocked(disabledReason)
        val gatewayLabel = if (gateway == "MESHCORE") "MeshCore" else "Meshtastic"
        val group = parsed.recipientToken.removePrefix("&")
        if (group.isNotEmpty() && (defaultGroup.isBlank() || !group.equals(defaultGroup, ignoreCase = true))) {
            return SmsMeshGroupResult.Blocked("Only the configured default group can be relayed to $gatewayLabel.")
        }
        smsMeshSourceProblem(source, notificationTimestamp, existingNotification, now)?.let {
            return SmsMeshGroupResult.Blocked(it)
        }
        if (!reserveSmsMeshRelay(dao, source.id, body, eventKey, now)) {
            return SmsMeshGroupResult.Blocked("Duplicate event or identical message from this sender within 60 seconds.")
        }
        val text = "@${source.ehnHandle}: ${parsed.body}"
        val mesh = if (gateway == "MESHTASTIC" && text.toByteArray(Charsets.UTF_8).size > 233) {
            Result.failure(IllegalArgumentException("Mesh text exceeds 233 UTF-8 bytes."))
        } else {
            broadcast(source, text)
        }
        val sms = fanout(text, defaultGroup.ifBlank { "&" }, source.id)
        val failures = sms.failures.toMutableList()
        mesh.exceptionOrNull()?.let { failures.add("$gatewayLabel: ${it.message ?: "submission failed"}") }
        return SmsMeshGroupResult.Submitted(mesh.isSuccess, sms.submitted, failures)
    }
}
