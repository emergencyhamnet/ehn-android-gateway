package org.emergencyham.androidgateway.sms

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.SmsMeshRelayReceipt
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.gateways.meshcore.meshCoreText
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend
import org.emergencyham.androidgateway.messaging.parseEhnMessage
import java.security.MessageDigest

sealed interface SmsMeshRelayResult {
    data object NotApplicable : SmsMeshRelayResult
    data object UsbWritten : SmsMeshRelayResult
    data object NodeAccepted : SmsMeshRelayResult
    data class Blocked(val reason: String) : SmsMeshRelayResult
    data class Uncertain(val reason: String) : SmsMeshRelayResult
}

class SmsMeshtasticRelay(
    private val dao: GatewayDao,
    private val transmit: suspend (Contact, Contact, String) -> Result<Unit>,
) {
    suspend fun relay(
        source: Contact,
        body: String,
        activeGateway: String,
        notificationTimestamp: Long?,
        existingNotification: Boolean,
        now: Long,
        eventKey: String,
    ): SmsMeshRelayResult = SmsMeshDirectRelay(dao, ContactTransport.MESHTASTIC, transmit).relay(
        source, body, activeGateway, notificationTimestamp, existingNotification, now, eventKey,
    )
}

internal class SmsMeshDirectRelay(
    private val dao: GatewayDao,
    private val gateway: ContactTransport,
    private val transmit: suspend (Contact, Contact, String) -> Result<Unit>,
) {
    init {
        require(gateway == ContactTransport.MESHTASTIC || gateway == ContactTransport.MESHCORE)
    }

    suspend fun relay(
        source: Contact,
        body: String,
        activeGateway: String,
        notificationTimestamp: Long?,
        existingNotification: Boolean,
        now: Long,
        eventKey: String,
    ): SmsMeshRelayResult {
        val parsed = parseEhnMessage(body).getOrNull() ?: return SmsMeshRelayResult.NotApplicable
        if (parsed.scope != MessageScope.DIRECT || activeGateway != gateway.name) {
            return SmsMeshRelayResult.NotApplicable
        }
        val destination = dao.findContactsByName(parsed.recipientToken.removePrefix("@")).singleOrNull()
            ?: return SmsMeshRelayResult.NotApplicable
        if (destination.transport != gateway) return SmsMeshRelayResult.NotApplicable
        fun blocked(reason: String) = SmsMeshRelayResult.Blocked(reason)
        smsMeshSourceProblem(source, notificationTimestamp, existingNotification, now)?.let { return blocked(it) }
        if (!destination.canSend(MessageScope.DIRECT) || !destination.gatewayEnabled ||
            !destination.verified || destination.reviewStatus != "APPROVED"
        ) return blocked("Destination must be an approved, verified, enabled ${gateway.label} direct contact.")
        val text = "@${source.ehnHandle}: ${parsed.body}"
        if (gateway == ContactTransport.MESHTASTIC && text.toByteArray(Charsets.UTF_8).size > 233) {
            return blocked("Relayed text exceeds 233 UTF-8 bytes.")
        }
        if (gateway == ContactTransport.MESHCORE) {
            try {
                meshCoreText(text)
            } catch (error: IllegalArgumentException) {
                return blocked("Relayed MeshCore text: ${error.message}")
            }
        }
        val reserved = reserveSmsMeshRelay(dao, source.id, body, eventKey, now)
        if (!reserved) return blocked("Duplicate event or identical message from this sender within 60 seconds.")
        return transmit(source, destination, text).fold(
            onSuccess = {
                if (gateway == ContactTransport.MESHCORE) SmsMeshRelayResult.NodeAccepted
                else SmsMeshRelayResult.UsbWritten
            },
            onFailure = { SmsMeshRelayResult.Uncertain(it.message ?: "${gateway.label} submission failed.") },
        )
    }

}

internal fun smsMeshSourceProblem(
    source: Contact,
    notificationTimestamp: Long?,
    existingNotification: Boolean,
    now: Long,
): String? {
    if (existingNotification) return EXISTING_NOTIFICATION_REASON
    if (source.transport != ContactTransport.SMS || !source.smsEnabled ||
        !source.enabled || !source.verified || source.reviewStatus != "APPROVED"
    ) return "Sender must be an approved, verified, enabled SMS contact."
    if (notificationTimestamp != null && (notificationTimestamp > now || now - notificationTimestamp > 60_000L)) {
        return "Notification is stale or has a future timestamp; not relayed."
    }
    if (!source.ehnHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))) return "Sender has no valid EHN handle."
    return null
}

internal fun validateSmsMeshRelaySource(source: Contact?, sourceId: String, address: String, handle: String) {
    require(source != null && source.id == sourceId &&
        smsMeshSourceProblem(source, null, false, System.currentTimeMillis()) == null &&
        source.ehnHandle == handle &&
        (source.smsNumber == address || source.rcsName.equals(address, ignoreCase = true))
    ) { "SMS sender is no longer authorized." }
}

internal const val EXISTING_NOTIFICATION_REASON = "Existing notification was not relayed on listener reconnect."

internal fun relayBlockedDetail(prefix: String, reason: String): String =
    if (reason == EXISTING_NOTIFICATION_REASON) {
        "Existing SMS notification skipped on reconnect to avoid replay; original relay status unknown."
    } else {
        "$prefix relay blocked: $reason"
    }

internal suspend fun reserveSmsMeshRelay(
    dao: GatewayDao,
    contactId: String,
    body: String,
    eventKey: String,
    now: Long,
): Boolean {
    fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return dao.reserveSmsMeshRelay(
        SmsMeshRelayReceipt(newId("sms-mesh"), contactId, hash(body), now, hash(eventKey)),
        now - 60_000L,
    )
}
