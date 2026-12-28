package org.emergencyham.androidgateway.messaging

import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.isVisibleForGateway
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.data.transportAddress

data class ComposedDestination(
    val endpointAddress: String,
    val displayName: String,
    val verified: Boolean,
)

data class RouteResolution(
    val contact: Contact,
    val route: String,
    val endpointAddress: String,
)

data class ParsedEhnMessage(
    val recipientToken: String,
    val body: String,
    val scope: MessageScope,
)

enum class MessageScope {
    DIRECT,
    GROUP,
    SINK,
}

sealed interface DestinationResolution {
    data class Resolved(val destination: ComposedDestination) : DestinationResolution
    data class Error(val message: String) : DestinationResolution
}

sealed interface MeshInboxSend {
    val channel: Int
    val text: String

    data class Direct(
        val contact: Contact,
        override val channel: Int,
        override val text: String,
    ) : MeshInboxSend

    data class Group(override val channel: Int, override val text: String) : MeshInboxSend
}

class MessageComposer(private val dao: GatewayDao) {
    suspend fun resolveMeshInboxSend(
        recipient: String,
        text: String,
        groupChannel: Int,
        defaultGroup: String,
        primaryChannel: Int?,
        enabledChannels: List<Int>,
        localNodeId: String? = null,
    ): Result<MeshInboxSend> {
        val parsed = parseEhnMessage("$recipient $text").getOrElse { return Result.failure(it) }
        if (parsed.body.toByteArray(Charsets.UTF_8).size > 233) {
            return Result.failure(IllegalArgumentException("Meshtastic text is limited to 233 UTF-8 bytes."))
        }
        val send = when (parsed.scope) {
            MessageScope.GROUP -> {
                if (recipient != "&" && (defaultGroup.isBlank() ||
                    !recipient.removePrefix("&").equals(defaultGroup, ignoreCase = true))) {
                    return Result.failure(IllegalArgumentException("Only & or the configured default group can use the Meshtastic group channel."))
                }
                MeshInboxSend.Group(groupChannel, parsed.body)
            }
            MessageScope.DIRECT -> {
                val contact = dao.findContactsByName(recipient.removePrefix("@")).singleOrNull()
                    ?: return Result.failure(IllegalArgumentException("No unique local contact matches $recipient."))
                if (contact.transport != ContactTransport.MESHTASTIC || !contact.canSend(MessageScope.DIRECT) ||
                    !contact.verified || contact.reviewStatus != "APPROVED" || !contact.gatewayEnabled) {
                    return Result.failure(IllegalArgumentException("Select an approved, enabled Meshtastic Individual/Both contact."))
                }
                if (contact.meshtasticNodeId == localNodeId) {
                    return Result.failure(IllegalArgumentException("Choose another node, not this gateway."))
                }
                val channel = primaryChannel
                    ?: return Result.failure(IllegalArgumentException("No unique primary channel is available."))
                MeshInboxSend.Direct(contact, channel, parsed.body)
            }
            MessageScope.SINK -> return Result.failure(IllegalArgumentException("Sink handling is not implemented."))
        }
        if (send.channel !in enabledChannels) {
            return Result.failure(IllegalArgumentException("Configured Meshtastic channel ${send.channel} is not enabled."))
        }
        return Result.success(send)
    }

    suspend fun resolve(recipient: String): DestinationResolution {
        val input = recipient.trim()
        if (input.isEmpty()) {
            return DestinationResolution.Error("A recipient is required.")
        }
        if (!input.startsWith("@")) {
            return DestinationResolution.Error("Use @contact for named EHN recipients.")
        }

        val name = input.removePrefix("@").trim().replace("_", " ")
        if (name.isEmpty()) {
            return DestinationResolution.Error("Contact name is required after @.")
        }
        val matches = dao.findContactsByName(name)
        if (matches.isEmpty()) {
            return DestinationResolution.Error("No local contact matches $input.")
        }
        if (matches.size > 1) {
            return DestinationResolution.Error("$input matches more than one local contact.")
        }
        return resolveContact(matches.single())
    }

    suspend fun resolveRoute(recipient: String, activeGateway: String): Result<RouteResolution> {
        val name = recipient.removePrefix("@").trim()
        val contact = dao.findContactsByName(name).singleOrNull()
            ?: return Result.failure(IllegalArgumentException("No local contact matches $recipient."))
        if (!contact.canSend(MessageScope.DIRECT)) {
            return Result.failure(
                IllegalArgumentException("${contact.displayName} is not eligible for direct messages."),
            )
        }

        return resolveContactRoute(contact, activeGateway)
    }

    suspend fun resolveGroupRoutes(
        groupToken: String,
        activeGateway: String,
    ): Result<List<RouteResolution>> {
        val members = (if (groupToken == "&") {
            dao.listDefaultGroupMembers()
        } else {
            val group = dao.getGroupByKey(groupToken.removePrefix("&"))
                ?: return Result.failure(IllegalArgumentException("No local group matches $groupToken."))
            dao.listEligibleGroupMembers(group.id)
        }).filter { it.isVisibleForGateway(activeGateway) }
        if (members.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(
                    if (groupToken == "&") {
                        "The default group has no eligible members."
                    } else {
                        "$groupToken has no eligible members."
                    },
                ),
            )
        }
        return Result.success(
            members.map { contact ->
                resolveContactRoute(contact, activeGateway).getOrElse { error ->
                    return Result.failure(
                        IllegalArgumentException("${contact.displayName}: ${error.message}"),
                    )
                }
            },
        )
    }

    private fun resolveContactRoute(
        contact: Contact,
        activeGateway: String,
    ): Result<RouteResolution> {
        if (!contact.enabled) {
            return Result.failure(
                IllegalArgumentException("${contact.displayName} is disabled."),
            )
        }
        if (!contact.isVisibleForGateway(activeGateway)) {
            return Result.failure(
                IllegalArgumentException(
                    "${contact.transport.label} contact is unavailable while $activeGateway is selected.",
                ),
            )
        }
        if (contact.transport == ContactTransport.MESHTASTIC) {
            return Result.failure(
                IllegalArgumentException("Use Gateway > Status > Send or Inbox for manual Meshtastic direct text."),
            )
        }
        if (contact.transport == ContactTransport.MESHCORE) {
            return Result.failure(
                IllegalArgumentException("Use Inbox or Gateway > Status > Send for MeshCore direct text."),
            )
        }
        val routeEnabled = if (contact.transport == ContactTransport.SMS) {
            contact.smsEnabled
        } else {
            contact.gatewayEnabled
        }
        val endpoint = contact.transportAddress
        if (routeEnabled && !endpoint.isNullOrBlank()) {
            return Result.success(RouteResolution(contact, contact.transport.name, endpoint))
        }
        return Result.failure(
            IllegalArgumentException("${contact.displayName} has no enabled route."),
        )
    }

    private fun resolveContact(contact: Contact): DestinationResolution {
        val endpoint = contact.transportAddress
            ?: return DestinationResolution.Error("${contact.displayName} has no enabled endpoint.")
        return DestinationResolution.Resolved(
            ComposedDestination(
                endpointAddress = endpoint,
                displayName = contact.displayName,
                verified = contact.verified,
            ),
        )
    }
}

fun formatManualEhnMessage(senderHandle: String, body: String): Result<String> {
    if (senderHandle.isBlank()) {
        return Result.failure(IllegalArgumentException("Set the gateway EHN handle in Settings before sending from Inbox."))
    }
    if (!senderHandle.matches(Regex("^[A-Za-z0-9_.-]+$"))) {
        return Result.failure(IllegalArgumentException("Gateway EHN handle contains invalid characters; update it in Settings."))
    }
    return Result.success("@$senderHandle: $body")
}

fun formatManualGroupSms(attributedText: String): Result<String> {
    val prefix = Regex("^@([A-Za-z0-9_.-]+): ").find(attributedText)
        ?: return Result.failure(IllegalArgumentException("Group message is missing the gateway sender."))
    return Result.success("&${prefix.groupValues[1]}: ${attributedText.substring(prefix.range.last + 1)}")
}

fun parseEhnMessage(message: String): Result<ParsedEhnMessage> {
    val parts = message.trim().split(Regex("\\s+"), limit = 2)
    if (parts.size != 2 || parts[0].firstOrNull() !in setOf('@', '#', '&')) {
        return Result.failure(
            IllegalArgumentException("Begin with @contact, #sink, or &group."),
        )
    }
    val body = parts[1].trim()
    if (body.isEmpty()) {
        return Result.failure(IllegalArgumentException("The message body is required."))
    }
    val addressToken = parts[0]
    if (addressToken.length == 1 && addressToken != "&") {
        return Result.failure(IllegalArgumentException("A target identifier is required."))
    }
    val identifier = addressToken.drop(1)
    if (identifier.isNotEmpty() && !identifier.matches(Regex("^[A-Za-z0-9_.-]+$"))) {
        return Result.failure(IllegalArgumentException("The target identifier contains invalid characters."))
    }
    return Result.success(
        ParsedEhnMessage(
            recipientToken = addressToken,
            body = body,
            scope = when (addressToken[0]) {
                '&' -> MessageScope.GROUP
                '#' -> MessageScope.SINK
                else -> MessageScope.DIRECT
            },
        ),
    )
}

