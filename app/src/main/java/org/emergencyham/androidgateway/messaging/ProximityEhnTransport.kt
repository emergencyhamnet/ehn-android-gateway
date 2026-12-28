package org.emergencyham.androidgateway.messaging

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.first
import org.emergencyham.androidgateway.aprs.formatAprsMessage
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.ProximityAction
import org.emergencyham.androidgateway.data.ProximityDelivery
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreService
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreState
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreTransmit
import org.emergencyham.androidgateway.gateways.meshcore.prepareMeshCoreInboxSend
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticService
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticState
import org.emergencyham.androidgateway.gateways.meshtastic.meshNodeId
import org.emergencyham.androidgateway.position.PhonePositionProvider
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.sms.SmsGateway
import org.emergencyham.androidgateway.usb.Kv4pService

internal interface ProximityGateway {
    suspend fun settings(): StationSettings
    fun phonePositionAllowed(): Boolean
    fun smsAllowed(): Boolean
    fun aprsBlockReason(): String?
    fun meshtasticState(): MeshtasticState
    fun meshCoreState(): MeshCoreState
    suspend fun sendSms(address: String, text: String, group: String?, mayWrite: suspend () -> Boolean): Result<Unit>
    suspend fun sendAprs(
        action: ProximityAction, delivery: ProximityDelivery, text: String, mayWrite: suspend () -> Boolean,
    ): ProximitySubmission
    suspend fun sendMeshtastic(send: MeshInboxSend, mayWrite: suspend () -> Boolean): Result<Unit>
    suspend fun sendMeshCore(
        send: MeshCoreTransmit, verificationId: String, sender: String, group: String, mayWrite: suspend () -> Boolean,
    ): Result<String>
}

internal class AndroidProximityGateway(context: Context) : ProximityGateway {
    private val app = context.applicationContext
    private val settingsStore = StationSettingsStore(app)

    override suspend fun settings(): StationSettings = settingsStore.settings.first()
    override fun phonePositionAllowed(): Boolean = PhonePositionProvider(app).hasPermission()
    override fun smsAllowed(): Boolean = app.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
    override fun aprsBlockReason(): String? = Kv4pService.messageTransmitBlockReason()
    override fun meshtasticState(): MeshtasticState = MeshtasticService.state.value
    override fun meshCoreState(): MeshCoreState = MeshCoreService.state.value
    override suspend fun sendSms(
        address: String, text: String, group: String?, mayWrite: suspend () -> Boolean,
    ): Result<Unit> = SmsGateway(app).sendRelay(address, text, group, mayWrite)
    override suspend fun sendAprs(
        action: ProximityAction, delivery: ProximityDelivery, text: String, mayWrite: suspend () -> Boolean,
    ): ProximitySubmission = Kv4pService.transmitProximity(action, delivery, text, mayWrite)
    override suspend fun sendMeshtastic(send: MeshInboxSend, mayWrite: suspend () -> Boolean): Result<Unit> = when (send) {
        is MeshInboxSend.Direct -> MeshtasticService.transmitDirect(
            send.contact.id, requireNotNull(send.contact.meshtasticNodeId), send.channel, send.text, mayWrite,
        )
        is MeshInboxSend.Group -> MeshtasticService.transmitChannel(send.channel, send.text, mayWrite)
    }
    override suspend fun sendMeshCore(
        send: MeshCoreTransmit, verificationId: String, sender: String, group: String, mayWrite: suspend () -> Boolean,
    ): Result<String> = MeshCoreService.transmitProximityFromInbox(send, verificationId, sender, group, mayWrite)
}

internal class ProximityEhnTransport(
    private val dao: GatewayDao,
    private val gateway: ProximityGateway,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun prepare(action: ProximityAction, delivery: ProximityDelivery): ProximityPreparation {
        val selected = select(action, delivery)
        if (selected !is ProximityPreparation.Ready) return selected
        return ProximityPreparation.Ready {
            val now = clock()
            if (action.expiresAt <= now) return@Ready ProximitySubmission.Expired("Expired before submission")
            if (!dao.claimedProximityDeliveryMaySubmit(action.id, delivery.targetKey, now)) {
                return@Ready ProximitySubmission.Failed("Rule or recipient is no longer eligible.")
            }
            when (val current = select(action, delivery)) {
                is ProximityPreparation.Waiting -> ProximitySubmission.Retryable(current.detail)
                is ProximityPreparation.Rejected -> ProximitySubmission.Failed(current.detail)
                is ProximityPreparation.Ready -> current.submit()
            }
        }
    }

    private suspend fun select(action: ProximityAction, delivery: ProximityDelivery): ProximityPreparation {
        val settings = gateway.settings()
        if (settings.activeGateway != delivery.gateway || settings.gatewayEhnHandle != delivery.senderHandle) {
            return ProximityPreparation.Waiting("Waiting for the original gateway and sender.")
        }
        fun matchesGroup(current: StationSettings): Boolean = delivery.groupName == null ||
            (current.defaultGroup == delivery.groupName && when (delivery.gateway) {
                "MESHTASTIC" -> current.meshtasticGroupChannelIndex == delivery.channelIndex
                "MESHCORE" -> current.meshCoreGroupChannelIndex == delivery.channelIndex
                else -> false
            })
        if (!matchesGroup(settings)) {
            return ProximityPreparation.Waiting("Waiting for the original mesh group settings.")
        }
        val requiresPhone = if (action.event == "MOVED") false else {
            val rule = dao.getProximityRule(action.ruleId)
                ?: return ProximityPreparation.Rejected("The proximity rule no longer exists.")
            rule.contactId == null || rule.referenceType == "PHONE"
        }
        if (requiresPhone && !gateway.phonePositionAllowed()) {
            return ProximityPreparation.Rejected("Phone location permission is unavailable.")
        }
        val parsed = parseEhnMessage(action.message).getOrElse {
            return ProximityPreparation.Rejected(it.message ?: "Invalid EHN message.")
        }
        val text = formatManualEhnMessage(delivery.senderHandle, parsed.body).getOrElse {
            return ProximityPreparation.Rejected(it.message ?: "Invalid sender.")
        }
        suspend fun mayWrite(): Boolean {
            val current = gateway.settings()
            return dao.claimedProximityDeliveryMaySubmit(action.id, delivery.targetKey, clock()) &&
                current.activeGateway == delivery.gateway && current.gatewayEhnHandle == delivery.senderHandle &&
                matchesGroup(current) && (delivery.transport != "SMS" || gateway.smsAllowed()) &&
                (!requiresPhone || gateway.phonePositionAllowed())
        }
        return when (delivery.transport) {
            "SMS" -> {
                if (!gateway.smsAllowed()) return ProximityPreparation.Waiting("SMS permission is unavailable.")
                val smsText = if (delivery.groupKey == null) text else formatManualGroupSms(text).getOrElse {
                    return ProximityPreparation.Rejected(it.message ?: "Invalid group message.")
                }
                ProximityPreparation.Ready {
                    gateway.sendSms(delivery.address, smsText, delivery.groupKey, ::mayWrite).fold(
                        onSuccess = { ProximitySubmission.Submitted("SMS submitted locally; delivery is not confirmed.") },
                        onFailure = { ProximitySubmission.Uncertain("SMS submission may be uncertain: ${it.message}") },
                    )
                }
            }
            "APRS" -> {
                try {
                    formatAprsMessage(delivery.address, text, "1")
                } catch (error: IllegalArgumentException) {
                    return ProximityPreparation.Rejected(error.message ?: "Invalid APRS message.")
                }
                gateway.aprsBlockReason()?.let { return ProximityPreparation.Waiting(it) }
                ProximityPreparation.Ready {
                    gateway.sendAprs(action, delivery, text, ::mayWrite)
                }
            }
            "MESHTASTIC" -> {
                val state = gateway.meshtasticState()
                if (state.phase != "READY" || state.logError != null) {
                    return ProximityPreparation.Waiting("Meshtastic is not ready.")
                }
                val send = MessageComposer(dao).resolveMeshInboxSend(
                    parsed.recipientToken, text, settings.meshtasticGroupChannelIndex, settings.defaultGroup,
                    state.channels.singleOrNull { it.role == "PRIMARY" }?.index, state.channels.map { it.index },
                    state.localNodeNumber?.let(::meshNodeId),
                ).getOrElse { return ProximityPreparation.Rejected(it.message ?: "Invalid Meshtastic route.") }
                val matches = when (send) {
                    is MeshInboxSend.Direct -> send.contact.id == delivery.contactId &&
                        send.contact.meshtasticNodeId == delivery.address
                    is MeshInboxSend.Group -> delivery.contactId == null && send.channel == delivery.channelIndex
                }
                if (!matches) return ProximityPreparation.Rejected("Meshtastic destination changed.")
                ProximityPreparation.Ready {
                    gateway.sendMeshtastic(send, ::mayWrite).fold(
                        onSuccess = { ProximitySubmission.Submitted("Meshtastic write completed; delivery is not confirmed.") },
                        onFailure = { ProximitySubmission.Uncertain("Meshtastic submission may be uncertain: ${it.message}") },
                    )
                }
            }
            "MESHCORE" -> {
                val state = gateway.meshCoreState()
                if (state.phase != "VERIFIED" || state.verificationId.isBlank()) {
                    return ProximityPreparation.Waiting("MeshCore is not verified.")
                }
                val send = prepareMeshCoreInboxSend(
                    dao, state, parsed.recipientToken, text, settings.meshCoreGroupChannelIndex, settings.defaultGroup,
                ).getOrElse { return ProximityPreparation.Rejected(it.message ?: "Invalid MeshCore route.") }
                val matches = when (send) {
                    is MeshCoreTransmit.Direct -> send.contactId == delivery.contactId && send.publicKey == delivery.address
                    is MeshCoreTransmit.Channel -> delivery.contactId == null && send.index == delivery.channelIndex
                    MeshCoreTransmit.ZeroHopAdvert -> false
                }
                if (!matches) return ProximityPreparation.Rejected("MeshCore destination changed.")
                ProximityPreparation.Ready {
                    gateway.sendMeshCore(send, state.verificationId, delivery.senderHandle, settings.defaultGroup, ::mayWrite).fold(
                        onSuccess = { ProximitySubmission.Submitted("MeshCore accepted locally; delivery is not confirmed.") },
                        onFailure = { ProximitySubmission.Uncertain("MeshCore submission may be uncertain: ${it.message}") },
                    )
                }
            }
            else -> ProximityPreparation.Rejected("Unsupported transport ${delivery.transport}.")
        }
    }
}
