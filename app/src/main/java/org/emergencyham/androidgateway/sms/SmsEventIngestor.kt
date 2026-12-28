package org.emergencyham.androidgateway.sms

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.newId
import org.emergencyham.androidgateway.messaging.MessageComposer
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.parseEhnMessage
import org.emergencyham.androidgateway.messaging.InboundMessageRouter
import org.emergencyham.androidgateway.usb.Kv4pService
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticService
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreService
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreTransmit
import org.emergencyham.androidgateway.gateways.meshcore.groupChannel
import org.emergencyham.androidgateway.gateways.meshcore.groupChannelMatchesSession
import java.util.concurrent.ConcurrentHashMap

object SmsEventIngestor {
    private val recent = ConcurrentHashMap<String, Long>()

    fun ingest(
        context: Context,
        sender: String,
        body: String,
        externalKey: String,
        notificationTimestamp: Long? = null,
        existingNotification: Boolean = false,
        onComplete: () -> Unit = {},
    ) {
        val now = System.currentTimeMillis()
        recent.entries.removeIf { now - it.value > 60_000 }
        if (recent.putIfAbsent(externalKey, now) != null) {
            onComplete()
            return
        }
        val errors = CoroutineExceptionHandler { _, error ->
            Log.e("EhnSmsIngestor", "SMS ingestion failed", error)
            SmsRuntime.update { it.copy(lastEvent = "SMS processing failed: ${error.message}") }
        }
        CoroutineScope(Dispatchers.IO + errors).launch {
            ingestInternal(context.applicationContext, sender, body, now, notificationTimestamp, existingNotification, externalKey)
        }.invokeOnCompletion { onComplete() }
    }

    private suspend fun ingestInternal(
        context: Context,
        sender: String,
        body: String,
        now: Long,
        notificationTimestamp: Long?,
        existingNotification: Boolean,
        externalKey: String,
    ) {
        val normalizedSender = sender.trim()
        val dao = GatewayDatabase.get(context).gatewayDao()
        val numberMatches = dao.findBySmsNumber(normalizedSender)
        val rcsMatches = if (numberMatches.isEmpty()) {
            dao.findByRcsName(normalizedSender)
        } else {
            emptyList()
        }
        val matches = (numberMatches + rcsMatches).distinctBy { it.id }
        if (body.trim().equals("register", ignoreCase = true) && matches.isEmpty()) {
            createPendingContact(
                dao = dao,
                sender = normalizedSender,
                smsNumber = numberMatches.firstOrNull()?.smsNumber ?: if (
                    normalizedSender.matches(Regex("^\\+?[0-9 ()-]{7,}$"))
                ) normalizedSender else "",
                rcsName = normalizedSender.takeIf {
                    !it.matches(Regex("^\\+?[0-9 ()-]{7,}$"))
                }.orEmpty(),
            )
        }
        val contactId = matches.singleOrNull()?.id
        val conversationId = "contact:${contactId ?: normalizedSender}"
        val validEhnSyntax = parseEhnMessage(body).isSuccess
        dao.insertConversation(
            Conversation(
                id = conversationId,
                title = matches.singleOrNull()?.displayName ?: normalizedSender,
                contactId = contactId,
                createdAt = now,
                updatedAt = now,
            ),
        )
        val inbound = Message(
                id = newId("message"),
                conversationId = conversationId,
                direction = "INBOUND",
                sourceTransport = "SMS",
                sourceAddress = normalizedSender,
                destinationTransport = "LOCAL",
                destinationAddress = null,
                body = body,
                state = if (matches.size == 1) "RECEIVED" else "UNVERIFIED_SENDER",
                createdAt = now,
                updatedAt = now,
                isEhnTraffic = matches.size == 1 && validEhnSyntax,
            )
        dao.insertMessage(inbound)
        SmsRuntime.update {
            it.copy(
                receiveEnabled = true,
                receivedCount = it.receivedCount + 1,
                lastEvent = if (existingNotification) it.lastEvent else "SMS received from $normalizedSender",
            )
        }
        if (matches.size != 1 || !validEhnSyntax) return
        val settings = StationSettingsStore(context).settings.first()
        if (settings.activeGateway == "MESHTASTIC" || settings.activeGateway == "MESHCORE") {
            dao.setMessageState(inbound.id, "RELAY_PENDING", System.currentTimeMillis())
        }
        if (settings.activeGateway == "MESHCORE") {
            val result = SmsMeshDirectRelay(dao, ContactTransport.MESHCORE) { source, destination, text ->
                dao.setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
                MeshCoreService.relaySmsDirect(
                    source.id, normalizedSender, source.ehnHandle,
                    MeshCoreTransmit.Direct(
                        destination.id, requireNotNull(destination.meshCorePublicKey),
                        destination.displayName, destination.ehnHandle, text,
                    ),
                ).map { Unit }
            }.relay(
                source = matches.single(), body = body, activeGateway = settings.activeGateway,
                notificationTimestamp = notificationTimestamp, existingNotification = existingNotification,
                now = now, eventKey = externalKey,
            )
            if (result != SmsMeshRelayResult.NotApplicable) {
                val detail = when (result) {
                    SmsMeshRelayResult.NodeAccepted -> "SMS relay accepted by the local MeshCore node; RF delivery is not confirmed."
                    is SmsMeshRelayResult.Blocked -> relayBlockedDetail("SMS", result.reason)
                    is SmsMeshRelayResult.Uncertain -> "SMS relay not confirmed; inspect before retrying: ${result.reason}"
                    else -> error("Unexpected MeshCore relay result")
                }
                val state = when (result) {
                    SmsMeshRelayResult.NodeAccepted -> "RELAY_ACCEPTED_LOCAL"
                    is SmsMeshRelayResult.Uncertain -> "RELAY_UNCERTAIN"
                    is SmsMeshRelayResult.Blocked -> "RELAY_BLOCKED"
                    else -> error("Unexpected MeshCore relay result")
                }
                recordRelayStatus(
                    dao, inbound, normalizedSender, detail, state,
                    (result as? SmsMeshRelayResult.Blocked)?.reason, "MESHCORE",
                )
                return
            }
        }
        val meshCoreVerificationId = MeshCoreService.state.value.verificationId
        val groupResult = SmsMeshGroupRelay(
            dao = dao,
            broadcast = { source, text ->
                dao.setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
                if (settings.activeGateway == "MESHCORE") {
                    MeshCoreService.relaySmsGroup(
                        source.id, normalizedSender, source.ehnHandle,
                        settings.meshCoreGroupChannelIndex, settings.defaultGroup, text,
                    ).map { Unit }
                } else {
                    MeshtasticService.relaySmsGroup(
                        source.id, normalizedSender, source.ehnHandle,
                        settings.meshtasticGroupChannelIndex, settings.defaultGroup, text,
                    )
                }
            },
            fanout = { text, groupKey, sourceId ->
                dao.setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
                val sendSms: suspend () -> GroupSmsOutcome = {
                    val current = dao.getContact(sourceId)
                    if (current == null || smsMeshSourceProblem(current, null, false, System.currentTimeMillis()) != null ||
                        current.ehnHandle != matches.single().ehnHandle ||
                        (current.smsNumber != normalizedSender && !current.rcsName.equals(normalizedSender, ignoreCase = true))
                    ) {
                        GroupSmsOutcome(0, listOf("SMS sender is no longer authorized."))
                    } else {
                        GroupSmsFanout(dao) { number, message, group ->
                            if (settings.activeGateway == "MESHCORE" &&
                                !MeshCoreService.state.value.groupChannelMatchesSession(
                                    settings.meshCoreGroupChannelIndex, settings.defaultGroup, meshCoreVerificationId,
                                )
                            ) Result.failure(IllegalStateException("MeshCore group channel is no longer verified."))
                            else SmsGateway(context).sendRelay(number, message, group)
                        }.send(text, groupKey, sourceId)
                    }
                }
                if (settings.activeGateway == "MESHCORE") {
                    MeshCoreService.withSettingsChange {
                        val current = StationSettingsStore(context).settings.first()
                        if (current.activeGateway != "MESHCORE" ||
                            current.meshCoreGroupChannelIndex != settings.meshCoreGroupChannelIndex ||
                            current.defaultGroup != settings.defaultGroup ||
                            MeshCoreService.state.value.groupChannel(current.meshCoreGroupChannelIndex, current.defaultGroup) == null
                        ) GroupSmsOutcome(0, listOf("MeshCore group settings changed before SMS submission."))
                        else sendSms()
                    }
                } else {
                    sendSms()
                }
            },
            gateway = if (settings.activeGateway == "MESHCORE") "MESHCORE" else "MESHTASTIC",
            disabledReason = if (settings.activeGateway == "MESHCORE" && settings.meshCoreGroupChannelIndex == null) {
                "Select a MeshCore group channel in Settings."
            } else null,
        ).relay(
            source = matches.single(),
            body = body,
            activeGateway = settings.activeGateway,
            defaultGroup = settings.defaultGroup,
            notificationTimestamp = notificationTimestamp,
            existingNotification = existingNotification,
            now = now,
            eventKey = externalKey,
        )
        if (groupResult != SmsMeshGroupResult.NotApplicable) {
            val detail = when (groupResult) {
                is SmsMeshGroupResult.Blocked -> relayBlockedDetail("Group", groupResult.reason)
                is SmsMeshGroupResult.Submitted ->
                    "Group relay: Mesh ${if (groupResult.meshWritten) {
                        if (settings.activeGateway == "MESHCORE") "accepted locally" else "USB written"
                    } else "not confirmed"}, " +
                        "${groupResult.smsSubmitted} SMS submitted" +
                        if (groupResult.failures.isEmpty()) "." else "; ${groupResult.failures.joinToString("; ")}"
                SmsMeshGroupResult.NotApplicable -> error("Unexpected group relay result")
            }
            val state = when (groupResult) {
                is SmsMeshGroupResult.Blocked -> "RELAY_BLOCKED"
                is SmsMeshGroupResult.Submitted ->
                    if (groupResult.failures.isEmpty()) "RELAY_GROUP_SUBMITTED" else "RELAY_UNCERTAIN"
                SmsMeshGroupResult.NotApplicable -> error("Unexpected group relay result")
            }
            recordRelayStatus(
                dao, inbound, normalizedSender, detail, state,
                (groupResult as? SmsMeshGroupResult.Blocked)?.reason, settings.activeGateway,
            )
            return
        }
        val relayResult = SmsMeshtasticRelay(dao) { source, destination, text ->
            dao.setMessageState(inbound.id, "RELAY_SUBMITTING", System.currentTimeMillis())
            MeshtasticService.relaySmsDirect(
                source.id, normalizedSender, source.ehnHandle, destination.id,
                requireNotNull(destination.meshtasticNodeId), text,
            )
        }.relay(
            source = matches.single(),
            body = body,
            activeGateway = settings.activeGateway,
            notificationTimestamp = notificationTimestamp,
            existingNotification = existingNotification,
            now = now,
            eventKey = externalKey,
        )
        if (relayResult != SmsMeshRelayResult.NotApplicable) {
            val detail = when (relayResult) {
                SmsMeshRelayResult.UsbWritten -> "SMS relay USB write completed."
                is SmsMeshRelayResult.Blocked -> relayBlockedDetail("SMS", relayResult.reason)
                is SmsMeshRelayResult.Uncertain ->
                    "SMS relay not confirmed; inspect before retrying: ${relayResult.reason}"
                SmsMeshRelayResult.NotApplicable -> error("Unexpected relay result")
                SmsMeshRelayResult.NodeAccepted -> error("Unexpected Meshtastic relay result")
            }
            recordRelayStatus(
                dao, inbound, normalizedSender, detail,
                when (relayResult) {
                    SmsMeshRelayResult.UsbWritten -> "RELAY_USB_WRITTEN"
                    is SmsMeshRelayResult.Uncertain -> "RELAY_UNCERTAIN"
                    else -> "RELAY_BLOCKED"
                },
                (relayResult as? SmsMeshRelayResult.Blocked)?.reason,
            )
            return
        }
        if (settings.activeGateway == "MESHTASTIC" || settings.activeGateway == "MESHCORE") {
            dao.setMessageState(inbound.id, "RECEIVED", System.currentTimeMillis())
        }
        val plans = InboundMessageRouter(dao).plan(
            text = body,
            sourceContact = matches.single(),
            sourceTransport = "SMS",
            activeGateway = settings.activeGateway,
        ).getOrElse { error ->
            SmsRuntime.update { it.copy(lastEvent = "SMS relay blocked: ${error.message}") }
            return
        }
        val results = plans.mapNotNull { plan ->
            when (plan.route.route) {
                "APRS" -> Kv4pService.transmitOnce(
                    plan.route.endpointAddress,
                    plan.body,
                ).also {
                    if (it.isSuccess) {
                        dao.saveReplyContext(
                            org.emergencyham.androidgateway.data.ReplyContext(
                                aprsAddress = plan.route.endpointAddress,
                                contactId = matches.single().id,
                                updatedAt = System.currentTimeMillis(),
                                expiresAt = System.currentTimeMillis() + 2 * 60 * 60 * 1000,
                            ),
                        )
                    }
                }
                "SMS" -> if (plan.route.contact.id == matches.single().id) {
                    null
                } else {
                    SmsGateway(context).send(plan.route.endpointAddress, plan.body)
                }
                else -> null
            }
        }
        SmsRuntime.update {
            it.copy(
                lastEvent = when {
                    results.isEmpty() -> "SMS received; no relay route available"
                    results.all { result -> result.isSuccess } ->
                        "SMS received and ${results.size} relay delivery attempt(s) submitted"
                    else -> "SMS received; one or more relay delivery attempts failed"
                },
            )
        }

    }

    private suspend fun recordRelayStatus(
        dao: org.emergencyham.androidgateway.data.GatewayDao,
        inbound: Message,
        sender: String,
        detail: String,
        state: String,
        blockedReason: String?,
        destinationTransport: String = "MESHTASTIC",
    ) {
        val completedAt = System.currentTimeMillis()
        dao.setMessageState(inbound.id, state, completedAt)
        dao.insertConversation(
            Conversation("log-sms-relay", "SMS relay diagnostics", createdAt = completedAt, updatedAt = completedAt),
        )
        dao.insertMessage(
            Message(
                id = newId("sms-relay-log"), conversationId = "log-sms-relay",
                direction = "INBOUND", sourceTransport = "SMS", sourceAddress = sender,
                destinationTransport = destinationTransport, destinationAddress = null,
                body = detail, state = "RELAY_STATUS", createdAt = completedAt, updatedAt = completedAt,
            ),
        )
        SmsRuntime.update { it.withRelayStatus(detail, blockedReason) }
    }

    private suspend fun createPendingContact(
        dao: org.emergencyham.androidgateway.data.GatewayDao,
        sender: String,
        smsNumber: String,
        rcsName: String,
    ) {
        val existing = dao.findRegistrationCandidate(sms = smsNumber, rcs = rcsName)
        if (existing.isNotEmpty()) return
        dao.insertContact(
            org.emergencyham.androidgateway.data.Contact(
                id = newId("contact"),
                displayName = "Pending: $sender",
                ehnHandle = "pending-${newId("id").takeLast(8)}",
                smsNumber = smsNumber.ifBlank { null },
                rcsName = rcsName.ifBlank { null },
                preferredRoute = "SMS",
                reviewStatus = "PENDING_REVIEW",
                verified = false,
                enabled = false,
                smsEnabled = true,
                gatewayEnabled = false,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }
}

