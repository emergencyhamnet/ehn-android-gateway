package org.emergencyham.androidgateway.messaging

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery
import org.emergencyham.androidgateway.data.isVisibleForGateway
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.data.transportAddress
import org.emergencyham.androidgateway.settings.StationSettings

internal class ProximityDeliveryPlanner(private val dao: GatewayDao) {
    suspend fun plan(action: ProximityAction, settings: StationSettings, now: Long): Result<List<ProximityDelivery>> {
        return try {
            val parsed = parseEhnMessage(action.message).getOrThrow()
            require(parsed.scope != MessageScope.SINK) { "Sink delivery is not implemented." }
            formatManualEhnMessage(settings.gatewayEhnHandle, parsed.body).getOrThrow()
            val gateway = settings.activeGateway
            require(gateway in setOf("APRS", "MESHTASTIC", "MESHCORE")) { "Select a supported gateway." }
            val deliveries = if (parsed.scope == MessageScope.DIRECT) {
                val recipient = requireNotNull(dao.findContactsByName(parsed.recipientToken.drop(1)).singleOrNull()) {
                    "No unique local contact matches ${parsed.recipientToken}."
                }
                listOf(contactDelivery(action, recipient, gateway, null, settings.gatewayEhnHandle, now))
            } else if (gateway == "APRS") {
                if (parsed.recipientToken != "&") {
                    require(dao.getGroupByKey(parsed.recipientToken.drop(1))?.enabled == true) {
                        "The selected group is unavailable."
                    }
                }
                val routes = MessageComposer(dao).resolveGroupRoutes(parsed.recipientToken, gateway).getOrThrow()
                routes.map { route ->
                    contactDelivery(action, route.contact, gateway, parsed.recipientToken, settings.gatewayEhnHandle, now)
                }
            } else {
                require(parsed.recipientToken == "&" ||
                    (settings.defaultGroup.isNotBlank() &&
                        parsed.recipientToken.drop(1).equals(settings.defaultGroup, ignoreCase = true))
                ) { "Only the configured default group can use the mesh group channel." }
                val channel = if (gateway == "MESHTASTIC") settings.meshtasticGroupChannelIndex else {
                    require(settings.defaultGroup.isNotBlank()) { "Configure the MeshCore default group." }
                    requireNotNull(settings.meshCoreGroupChannelIndex) { "Select a MeshCore group channel." }
                }
                require(channel in 0..if (gateway == "MESHTASTIC") 7 else 255) { "Invalid mesh group channel." }
                val broadcast = ProximityDelivery(
                    actionId = action.id, targetKey = "CHANNEL:$gateway:$channel", gateway = gateway,
                    transport = gateway, address = "channel:$channel", contactId = null, groupKey = "&",
                    channelIndex = channel, state = "PENDING", updatedAt = now, senderHandle = settings.gatewayEhnHandle,
                    groupName = settings.defaultGroup,
                )
                val sms = dao.listDefaultGroupMembers()
                    .filter { it.transport == ContactTransport.SMS && it.smsEnabled && it.verified &&
                        it.reviewStatus == "APPROVED" && it.canSend(MessageScope.GROUP) && !it.smsNumber.isNullOrBlank() }
                    .distinctBy { it.smsNumber }
                    .map { contactDelivery(action, it, gateway, "&", settings.gatewayEhnHandle, now)
                        .copy(groupName = settings.defaultGroup, channelIndex = channel) }
                listOf(broadcast) + sms
            }
            require(deliveries.isNotEmpty()) { "The destination has no eligible recipients." }
            Result.success(deliveries)
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        } catch (error: IllegalStateException) {
            Result.failure(error)
        }
    }

    private fun contactDelivery(
        action: ProximityAction,
        contact: Contact,
        gateway: String,
        group: String?,
        sender: String,
        now: Long,
    ): ProximityDelivery {
        require(contact.verified && contact.reviewStatus == "APPROVED" &&
            contact.canSend(if (group == null) MessageScope.DIRECT else MessageScope.GROUP) &&
            contact.isVisibleForGateway(gateway)
        ) { "${contact.displayName} is not an eligible destination." }
        val routeEnabled = if (contact.transport == ContactTransport.SMS) contact.smsEnabled else contact.gatewayEnabled
        val address = contact.transportAddress
        require(routeEnabled && !address.isNullOrBlank()) { "${contact.displayName} has no enabled route." }
        return ProximityDelivery(
            actionId = action.id, targetKey = "CONTACT:${contact.id}", gateway = gateway,
            transport = contact.transport.name, address = address, contactId = contact.id,
            groupKey = group, channelIndex = null, state = "PENDING", updatedAt = now, senderHandle = sender,
        )
    }
}
