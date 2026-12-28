package org.emergencyham.androidgateway.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import org.emergencyham.androidgateway.aprs.AprsReceivedPosition
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticParticipantPosition
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreParticipantPosition
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend
import org.emergencyham.androidgateway.messaging.parseEhnMessage
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.position.PhonePositionCache
import org.emergencyham.androidgateway.position.PhonePositionProvider
import org.emergencyham.androidgateway.settings.StationSettingsStore

private fun ParticipantPosition.toProximityObservation(): ProximityObservation {
    val uncertainty = precisionBits?.let {
        if (it in 1..32) Math.scalb(0.0000001, 32 - it) * 157_500.0 else Double.POSITIVE_INFINITY
    }
    return ProximityObservation(latitude, longitude, receivedAt, acquiredAt, uncertainty)
}

@Dao
interface GatewayDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertContact(contact: Contact)

    @Update
    suspend fun updateContact(contact: Contact)

    @Transaction
    suspend fun updateContactWithPositionPolicy(contact: Contact) {
        val original = getContact(contact.id)
            ?: throw IllegalStateException("Contact no longer exists.")
        val endpointChanged = original.aprsAddress != contact.aprsAddress ||
            original.meshtasticNodeId != contact.meshtasticNodeId ||
            original.meshCorePublicKey != contact.meshCorePublicKey ||
            original.transport != contact.transport
        if (contact.meshCoreRequestsEnabled &&
            original.meshCoreRequestsEnabledAt != contact.meshCoreRequestsEnabledAt
        ) throw IllegalStateException("Position request permission changed. Reopen this contact.")
        val previouslyEligible = original.positionEnabled && original.enabled &&
            original.gatewayEnabled && original.verified && original.reviewStatus == "APPROVED"
        val positionAllowed = contact.positionEnabled && !endpointChanged
        val nowEligible = positionAllowed && contact.enabled && contact.gatewayEnabled &&
            contact.verified && contact.reviewStatus == "APPROVED"
        val enabledAt = when {
            !positionAllowed -> null
            nowEligible && !previouslyEligible -> System.currentTimeMillis()
            else -> original.positionEnabledAt
        }
        val requestsAllowed = contact.meshCoreRequestsEnabled && positionAllowed && !endpointChanged &&
            contact.transport == ContactTransport.MESHCORE
        val wasRequestEligible = original.meshCoreRequestsEnabled && previouslyEligible
        val requestEligible = requestsAllowed && nowEligible
        val pollingAllowed = contact.meshCorePollingEnabled && requestEligible
        require(contact.meshCorePollingIntervalMinutes in StationSettingsStore.SUPPORTED_INTERVALS) {
            "Unsupported position request interval."
        }
        val requestEnabledAt = when {
            !requestsAllowed -> null
            requestEligible && (!wasRequestEligible || (pollingAllowed && !original.meshCorePollingEnabled)) -> maxOf(
                System.currentTimeMillis(),
                (lastMeshCorePositionPermissionAt(contact.id) ?: 0L) + 1L,
            )
            else -> original.meshCoreRequestsEnabledAt
        }
        val updated = contact.copy(
            positionEnabled = positionAllowed, positionEnabledAt = enabledAt,
            meshCoreRequestsEnabled = requestsAllowed, meshCoreRequestsEnabledAt = requestEnabledAt,
            meshCorePollingEnabled = pollingAllowed,
            meshCoreRequestStatus = if (endpointChanged || (!original.meshCoreRequestsEnabled && requestsAllowed) ||
                (pollingAllowed && !original.meshCorePollingEnabled)) null
                else original.meshCoreRequestStatus,
        )
        updateContact(updated)
        if (endpointChanged || !updated.positionEnabled) {
            deleteParticipantPosition(updated.id)
        }
        if (endpointChanged || !nowEligible) {
            deleteMovementRule(updated.id)
            deleteContactProximityRules(updated.id)
        }
    }

    @Query("SELECT * FROM proximity_rules WHERE contactId IS :contactId ORDER BY name, id")
    fun observeProximityRules(contactId: String?): Flow<List<ProximityRule>>

    @Query("SELECT EXISTS(SELECT 1 FROM proximity_rules WHERE enabled = 1 AND (contactId IS NULL OR referenceType = 'PHONE'))")
    fun observePhonePositionNeeded(): Flow<Boolean>

    @Query("SELECT * FROM proximity_rules WHERE contactId IS :contactId")
    suspend fun getProximityRules(contactId: String?): List<ProximityRule>

    @Query("SELECT * FROM proximity_rules WHERE id = :id")
    suspend fun getProximityRule(id: String): ProximityRule?

    @Query("SELECT * FROM proximity_rules WHERE referenceType = 'PHONE'")
    suspend fun getPhoneReferenceRules(): List<ProximityRule>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProximityRule(rule: ProximityRule)

    @Query("DELETE FROM proximity_rules WHERE id = :id")
    suspend fun deleteProximityRuleRow(id: String)

    @Query("DELETE FROM proximity_rules WHERE contactId = :contactId")
    suspend fun deleteContactProximityRuleRows(contactId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProximityAction(action: ProximityAction)

    @Query("SELECT * FROM proximity_actions WHERE id = :id")
    suspend fun getProximityAction(id: String): ProximityAction?

    @Query("SELECT * FROM proximity_actions WHERE ruleId = :ruleId AND event <> 'MOVED' ORDER BY eventAt, id")
    suspend fun getProximityActions(ruleId: String): List<ProximityAction>

    @Query("SELECT * FROM proximity_actions WHERE ruleId = :ruleId AND event <> 'MOVED' ORDER BY eventAt DESC, id DESC LIMIT 1")
    fun observeLatestProximityAction(ruleId: String): Flow<ProximityAction?>

    @Query("SELECT * FROM proximity_actions WHERE ruleId = :contactId AND event = 'MOVED' ORDER BY eventAt DESC, id DESC LIMIT 1")
    fun observeLatestMovementAction(contactId: String): Flow<ProximityAction?>

    @Query("SELECT MAX(eventAt) FROM proximity_actions WHERE ruleId = :ruleId AND event <> 'MOVED' AND ruleConfiguredAt = :configuredAt")
    suspend fun lastAutomaticProximityEventAt(ruleId: String, configuredAt: Long): Long?

    @Query("SELECT * FROM proximity_actions WHERE state = 'PENDING' ORDER BY eventAt, id")
    suspend fun getPendingProximityActions(): List<ProximityAction>

    @Query("SELECT id FROM proximity_actions WHERE state = 'PENDING' ORDER BY eventAt, id")
    fun observePendingProximityActionIds(): Flow<List<String>>

    @Query("SELECT * FROM proximity_actions WHERE state = 'PENDING' " +
        "AND NOT EXISTS (SELECT 1 FROM proximity_deliveries WHERE actionId = proximity_actions.id) ORDER BY eventAt, id")
    suspend fun getUnplannedProximityActions(): List<ProximityAction>

    @Query("UPDATE proximity_actions SET updatedAt = :now, detail = :detail WHERE id = :id AND state = 'PENDING'")
    suspend fun setPendingProximityActionDetail(id: String, now: Long, detail: String)

    @Query("UPDATE proximity_actions SET state = 'FAILED', updatedAt = :now, detail = :detail " +
        "WHERE id = :id AND state = 'PENDING' " +
        "AND NOT EXISTS (SELECT 1 FROM proximity_deliveries WHERE actionId = :id)")
    suspend fun failPendingProximityAction(id: String, now: Long, detail: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProximityDeliveries(deliveries: List<ProximityDelivery>)

    @Query("SELECT * FROM proximity_deliveries WHERE actionId = :actionId ORDER BY targetKey")
    suspend fun getProximityDeliveries(actionId: String): List<ProximityDelivery>

    @Query("SELECT * FROM proximity_deliveries WHERE actionId = :actionId ORDER BY targetKey")
    fun observeProximityDeliveries(actionId: String): Flow<List<ProximityDelivery>>

    @Query("SELECT * FROM proximity_deliveries WHERE actionId = :actionId AND targetKey = :targetKey")
    suspend fun getProximityDelivery(actionId: String, targetKey: String): ProximityDelivery?

    @Query("UPDATE proximity_deliveries SET transportMessageId = :messageId, updatedAt = :now " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'SUBMITTING' " +
        "AND transportMessageId IS NULL")
    suspend fun linkProximityMessageRow(actionId: String, targetKey: String, messageId: String, now: Long): Int

    @Transaction
    suspend fun stageProximityMessage(
        actionId: String, targetKey: String, conversation: Conversation, message: Message, now: Long,
    ): Boolean {
        if (!claimedProximityDeliveryMaySubmit(actionId, targetKey, now)) return false
        val delivery = requireNotNull(getProximityDelivery(actionId, targetKey))
        require(delivery.transportMessageId == null && message.direction == "OUTBOUND" &&
            message.sourceTransport == delivery.transport && message.destinationTransport == delivery.transport &&
            message.sourceAddress == delivery.senderHandle &&
            message.destinationAddress == delivery.address && message.conversationId == conversation.id &&
            message.state == "QUEUED" && message.groupKey == delivery.groupKey
        ) { "Proximity transport message does not match the claimed delivery." }
        insertConversation(conversation)
        insertMessage(message)
        check(linkProximityMessageRow(actionId, targetKey, message.id, now) == 1) {
            "Could not link the proximity transport message."
        }
        return true
    }

    @Query("UPDATE proximity_deliveries SET updatedAt = :now, detail = :detail " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'PENDING'")
    suspend fun setPendingProximityDeliveryDetail(actionId: String, targetKey: String, now: Long, detail: String)

    @Query("UPDATE proximity_deliveries SET state = 'FAILED', updatedAt = :now, detail = :detail " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'PENDING'")
    suspend fun failPendingProximityDeliveryRow(actionId: String, targetKey: String, now: Long, detail: String): Int

    @Query("UPDATE proximity_deliveries SET state = :state, updatedAt = :now, detail = :detail " +
        "WHERE actionId = :actionId AND state = 'PENDING'")
    suspend fun closePendingProximityDeliveries(actionId: String, state: String, now: Long, detail: String)

    @Query("UPDATE proximity_actions SET state = :state, updatedAt = :now, detail = :detail " +
        "WHERE id = :id AND state = 'PENDING'")
    suspend fun closePendingProximityAction(id: String, state: String, now: Long, detail: String): Int

    @Query("UPDATE proximity_deliveries SET state = 'SUBMITTING', updatedAt = :now " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'PENDING'")
    suspend fun markProximityDeliverySubmitting(actionId: String, targetKey: String, now: Long): Int

    @Query("UPDATE proximity_deliveries SET state = :state, updatedAt = :now, detail = :detail " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'SUBMITTING' " +
        "AND :state IN ('SUBMITTED', 'FAILED', 'UNCERTAIN', 'EXPIRED')")
    suspend fun finishProximityDeliveryRow(
        actionId: String, targetKey: String, state: String, now: Long, detail: String,
    ): Int

    @Query("UPDATE proximity_deliveries SET state = 'CANCELLED', updatedAt = :now, detail = :detail " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'PENDING'")
    suspend fun cancelProximityDelivery(actionId: String, targetKey: String, now: Long, detail: String): Int

    @Query("UPDATE proximity_deliveries SET state = 'PENDING', updatedAt = :now, detail = :detail " +
        "WHERE actionId = :actionId AND targetKey = :targetKey AND state = 'SUBMITTING'")
    suspend fun releaseProximityDeliveryRow(actionId: String, targetKey: String, now: Long, detail: String): Int

    @Query("SELECT DISTINCT actionId FROM proximity_deliveries WHERE state = 'SUBMITTING'")
    suspend fun getInterruptedProximityDeliveryActions(): List<String>

    @Query("UPDATE proximity_deliveries SET state = 'UNCERTAIN', updatedAt = :now, " +
        "detail = 'Submission interrupted; inspect delivery before retrying' WHERE state = 'SUBMITTING'")
    suspend fun recoverInterruptedProximityDeliveryRows(now: Long)

    @Query("UPDATE proximity_actions SET state = 'UNCERTAIN', updatedAt = :now, " +
        "detail = 'Submission interrupted; inspect delivery before retrying' WHERE state = 'SUBMITTING'")
    suspend fun recoverInterruptedProximityActionRows(now: Long)

    @Query("UPDATE messages SET state = 'UNCERTAIN', updatedAt = :now " +
        "WHERE state IN ('QUEUED', 'SUBMITTING') AND id IN " +
        "(SELECT transportMessageId FROM proximity_deliveries WHERE state = 'SUBMITTING')")
    suspend fun recoverInterruptedProximityMessages(now: Long)

    @Transaction
    suspend fun completeProximityActionIfFinished(actionId: String, now: Long) {
        val deliveries = getProximityDeliveries(actionId)
        if (deliveries.isEmpty() || deliveries.any { it.state == "PENDING" || it.state == "SUBMITTING" }) return
        check(deliveries.all { it.state in setOf("SUBMITTED", "FAILED", "UNCERTAIN", "EXPIRED", "CANCELLED") }) {
            "Unrecognized proximity delivery state."
        }
        val submitted = deliveries.count { it.state == "SUBMITTED" }
        val state = when {
            deliveries.any { it.state == "UNCERTAIN" } -> "UNCERTAIN"
            submitted == deliveries.size -> "SUBMITTED"
            submitted > 0 -> "PARTIAL"
            deliveries.any { it.state == "FAILED" } -> "FAILED"
            deliveries.any { it.state == "EXPIRED" } -> "EXPIRED"
            else -> "CANCELLED"
        }
        closePendingProximityAction(
            actionId, state, now,
            "$submitted of ${deliveries.size} submissions accepted locally; delivery is not confirmed.",
        )
    }

    @Transaction
    suspend fun cancelPendingActionsForRule(ruleId: String, movement: Boolean, now: Long) {
        for (action in getPendingProximityActions().filter { it.ruleId == ruleId && (it.event == "MOVED") == movement }) {
            val deliveries = getProximityDeliveries(action.id)
            if (deliveries.isEmpty()) {
                closePendingProximityAction(action.id, "CANCELLED", now, "Rule changed or removed")
            } else {
                closePendingProximityDeliveries(action.id, "CANCELLED", now, "Rule changed or removed")
                completeProximityActionIfFinished(action.id, now)
            }
        }
    }

    @Transaction
    suspend fun cancelPendingProximityActions(ruleId: String, now: Long) =
        cancelPendingActionsForRule(ruleId, false, now)

    @Transaction
    suspend fun expirePendingProximityActions(now: Long) {
        for (action in getPendingProximityActions().filter { it.expiresAt <= now }) {
            val deliveries = getProximityDeliveries(action.id)
            if (deliveries.isEmpty()) {
                closePendingProximityAction(action.id, "EXPIRED", now, "Expired before submission")
            } else {
                closePendingProximityDeliveries(action.id, "EXPIRED", now, "Expired before submission")
                completeProximityActionIfFinished(action.id, now)
            }
        }
    }

    @Transaction
    suspend fun recoverInterruptedProximityActions(now: Long) {
        val actionIds = getInterruptedProximityDeliveryActions()
        recoverInterruptedProximityMessages(now)
        recoverInterruptedProximityDeliveryRows(now)
        recoverInterruptedProximityActionRows(now)
        for (actionId in actionIds) completeProximityActionIfFinished(actionId, now)
    }

    @Transaction
    suspend fun validPendingProximityAction(id: String, now: Long): Boolean {
        expirePendingProximityActions(now)
        val action = getProximityAction(id) ?: return false
        if (action.state != "PENDING" || action.eventAt > now || action.expiresAt <= now) return false
        val rule = if (action.event == "MOVED") null else getProximityRule(action.ruleId)
        val movement = if (action.event == "MOVED") getMovementRule(action.ruleId) else null
        val matchesRule = if (action.event == "MOVED") {
            movement != null && movement.enabled && movement.configuredAt == action.ruleConfiguredAt &&
                movement.message.isNotBlank() && movement.message == action.message
        } else rule != null && rule.enabled && rule.configuredAt == action.ruleConfiguredAt &&
            when (action.event) {
                "ENTERED" -> rule.entryAutoEnabled && rule.entryMessage == action.message
                "LEFT" -> rule.exitAutoEnabled && rule.exitMessage == action.message
                else -> false
            }
        val contactId = if (action.event == "MOVED") action.ruleId else rule?.contactId
        val contact = contactId?.let { getContact(it) }
        val matchesContact = if (contactId == null) true else if (contact == null) false else {
            val position = getParticipantPosition(contact.id)
            val matches = when (contact.transport) {
                ContactTransport.APRS -> findPositionContactsByAprsAddress(contact.aprsAddress.orEmpty())
                ContactTransport.MESHTASTIC -> findPositionContactsByMeshtasticAddress(contact.meshtasticNodeId.orEmpty())
                ContactTransport.MESHCORE -> findMeshCoreContactsForKey(contact.meshCorePublicKey.orEmpty())
                else -> emptyList()
            }
            contact.positionEnabled && contact.positionEnabledAt != null &&
                contact.enabled && contact.gatewayEnabled && contact.verified && contact.reviewStatus == "APPROVED" &&
                position != null && position.endpoint == contact.transportAddress &&
                position.receivedAt > contact.positionEnabledAt && matches.singleOrNull()?.id == contact.id
        }
        if (!matchesRule || !matchesContact) {
            cancelPendingActionsForRule(action.ruleId, action.event == "MOVED", now)
            return false
        }
        return true
    }

    @Transaction
    suspend fun createProximityDeliveryPlan(actionId: String, deliveries: List<ProximityDelivery>, now: Long): Boolean {
        if (!validPendingProximityAction(actionId, now)) return false
        if (getProximityDeliveries(actionId).isNotEmpty()) return false
        require(deliveries.isNotEmpty() && deliveries.all {
            it.actionId == actionId && it.targetKey.isNotBlank() &&
                it.gateway in setOf("APRS", "MESHTASTIC", "MESHCORE") &&
                it.transport in setOf("SMS", "APRS", "MESHTASTIC", "MESHCORE") &&
                (it.transport == "SMS" || it.transport == it.gateway) &&
                it.address.isNotBlank() && it.state == "PENDING" &&
                it.senderHandle.matches(Regex("^[A-Za-z0-9_.-]+$")) &&
                (it.groupKey == null || it.groupKey.startsWith("&"))
        }) { "A valid, non-empty delivery plan is required." }
        require(deliveries.map { it.targetKey }.distinct().size == deliveries.size) { "Duplicate delivery target." }
        require(deliveries.map { it.gateway to it.senderHandle }.distinct().size == 1) {
            "A delivery plan must use one gateway and sender."
        }
        insertProximityDeliveries(deliveries)
        return true
    }

    @Transaction
    suspend fun claimProximityDelivery(actionId: String, targetKey: String, now: Long): Boolean {
        if (!validPendingProximityAction(actionId, now)) return false
        val delivery = getProximityDelivery(actionId, targetKey) ?: return false
        if (delivery.state != "PENDING") return false
        if (!eligibleProximityRecipient(delivery)) {
            cancelProximityDelivery(actionId, targetKey, now, "Recipient changed or is no longer eligible")
            completeProximityActionIfFinished(actionId, now)
            return false
        }
        return markProximityDeliverySubmitting(actionId, targetKey, now) == 1
    }

    suspend fun eligibleProximityRecipient(delivery: ProximityDelivery): Boolean {
        val recipient = delivery.contactId?.let { getContact(it) }
        val groupMembers = delivery.groupKey?.let { token ->
            if (token == "&") listDefaultGroupMembers()
            else getGroupByKey(token.removePrefix("&"))?.takeIf { it.enabled }
                ?.let { listEligibleGroupMembers(it.id) }.orEmpty()
        }
        return if (delivery.contactId == null) {
            delivery.groupKey != null && delivery.channelIndex != null &&
                delivery.transport in setOf("MESHTASTIC", "MESHCORE")
        } else {
            recipient != null && recipient.transport.name == delivery.transport &&
                recipient.transportAddress == delivery.address && recipient.verified &&
                recipient.reviewStatus == "APPROVED" &&
                recipient.canSend(if (delivery.groupKey == null) MessageScope.DIRECT else MessageScope.GROUP) &&
                (groupMembers == null || groupMembers.any { it.id == recipient.id }) &&
                (if (recipient.transport == ContactTransport.SMS) recipient.smsEnabled else recipient.gatewayEnabled)
        }
    }

    @Transaction
    suspend fun claimedProximityDeliveryMaySubmit(actionId: String, targetKey: String, now: Long): Boolean {
        if (!validPendingProximityAction(actionId, now)) return false
        val delivery = getProximityDelivery(actionId, targetKey) ?: return false
        return delivery.state == "SUBMITTING" && eligibleProximityRecipient(delivery)
    }

    @Transaction
    suspend fun finishProximityDelivery(
        actionId: String, targetKey: String, state: String, now: Long, detail: String,
    ): Boolean {
        if (finishProximityDeliveryRow(actionId, targetKey, state, now, detail) != 1) return false
        completeProximityActionIfFinished(actionId, now)
        return true
    }

    @Transaction
    suspend fun releaseProximityDelivery(actionId: String, targetKey: String, now: Long, detail: String): Boolean {
        if (releaseProximityDeliveryRow(actionId, targetKey, now, detail) != 1) return false
        validPendingProximityAction(actionId, now)
        return true
    }

    @Transaction
    suspend fun failPendingProximityDelivery(actionId: String, targetKey: String, now: Long, detail: String) {
        expirePendingProximityActions(now)
        if (failPendingProximityDeliveryRow(actionId, targetKey, now, detail) == 1) {
            completeProximityActionIfFinished(actionId, now)
        }
    }

    @Transaction
    suspend fun deleteProximityRule(id: String) {
        cancelPendingProximityActions(id, System.currentTimeMillis())
        deleteProximityRuleRow(id)
    }

    @Transaction
    suspend fun deleteContactProximityRules(contactId: String) {
        val now = System.currentTimeMillis()
        for (rule in getProximityRules(contactId)) cancelPendingProximityActions(rule.id, now)
        deleteContactProximityRuleRows(contactId)
    }

    @Transaction
    suspend fun configureProximityRule(rule: ProximityRule, expectedConfiguredAt: Long?) {
        val existing = getProximityRule(rule.id)
        check(existing?.configuredAt == expectedConfiguredAt && (existing == null || existing.contactId == rule.contactId)) {
            "Proximity rule changed. Reopen it."
        }
        require(rule.name.isNotBlank()) { "Enter a location name." }
        require(rule.referenceType == "FIXED" || (rule.referenceType == "PHONE" && rule.contactId != null)) {
            "Choose a valid proximity reference."
        }
        require(rule.latitude.isFinite() && rule.latitude in -90.0..90.0 &&
            rule.longitude.isFinite() && rule.longitude in -180.0..180.0
        ) { "Enter valid decimal latitude and longitude." }
        require(rule.radiusMeters in 25..50_000) { "Radius must be between 25 and 50000 metres." }
        require(rule.maxAgeSeconds in 10..86_400) { "Maximum position age must be between 10 and 86400 seconds." }
        require(rule.minReportingIntervalSeconds in 0..86400) { "Reporting interval must be between 0 and 86400 seconds." }
        for (message in listOf(rule.entryMessage, rule.exitMessage)) {
            if (message.isNotBlank()) {
                val parsed = parseEhnMessage(message).getOrThrow()
                require(parsed.scope != MessageScope.SINK) { "Use an @contact or &group destination." }
            }
        }
        require(!rule.entryAutoEnabled || rule.entryMessage.isNotBlank()) { "Enter an automatic entering message." }
        require(!rule.exitAutoEnabled || rule.exitMessage.isNotBlank()) { "Enter an automatic leaving message." }
        if (rule.contactId != null) {
            val contact = getContact(rule.contactId)
            require(contact != null && contact.positionEnabled && contact.positionEnabledAt != null &&
                contact.enabled && contact.gatewayEnabled && contact.verified && contact.reviewStatus == "APPROVED"
            ) { "Save an approved, verified contact with position collection enabled first." }
        }
        val now = System.currentTimeMillis()
        cancelPendingProximityActions(rule.id, now)
        val configured = rule.copy(
            name = rule.name.trim(), entryMessage = rule.entryMessage.trim(), exitMessage = rule.exitMessage.trim(),
            configuredAt = maxOf(now, (existing?.configuredAt ?: 0L) + 1),
            inside = null, lastObservationAt = null, lastFixAt = null,
            lastReferenceReceivedAt = null, lastReferenceFixAt = null,
            lastEventAt = null, lastEvent = null, lastEventMessage = null,
        )
        val phone = PhonePositionCache.current()?.let { (position, receivedAt) ->
            ProximityObservation(position.latitude, position.longitude, receivedAt, position.timestamp, position.accuracyMeters.toDouble())
        }
        val participant = configured.contactId?.let { id ->
            getContact(id)?.let { eligibleParticipantProximityPosition(it) }?.toProximityObservation()
        }
        val position = if (configured.contactId == null) phone else participant
        val reference = if (configured.referenceType == "PHONE") phone else null
        saveProximityRule(
            if (position == null) configured
            else evaluateProximity(configured, position, now, reference, useExistingForBaseline = true),
        )
    }

    suspend fun eligibleParticipantProximityPosition(contact: Contact): ParticipantPosition? {
        if (!contact.positionEnabled || !contact.enabled || !contact.gatewayEnabled ||
            !contact.verified || contact.reviewStatus != "APPROVED"
        ) return null
        val position = getParticipantPosition(contact.id) ?: return null
        if (contact.positionEnabledAt?.let { position.receivedAt <= it } != false ||
            position.endpoint != contact.transportAddress || position.transport != contact.transport.name
        ) return null
        val matches = when (contact.transport) {
            ContactTransport.APRS -> findPositionContactsByAprsAddress(contact.aprsAddress.orEmpty())
            ContactTransport.MESHTASTIC -> findPositionContactsByMeshtasticAddress(contact.meshtasticNodeId.orEmpty())
            ContactTransport.MESHCORE -> findMeshCoreContactsForKey(contact.meshCorePublicKey.orEmpty())
            else -> emptyList()
        }
        return position.takeIf { matches.singleOrNull()?.id == contact.id }
    }

    @Transaction
    suspend fun recordPhonePositionForProximity(context: Context, position: PhonePosition, receivedAt: Long) {
        val observation = ProximityObservation(
            position.latitude, position.longitude, receivedAt, position.timestamp,
            position.accuracyMeters.toDouble(),
        )
        evaluateProximityRules(null, observation, receivedAt)
        if (!PhonePositionProvider(context).hasPermission()) {
            resetPhoneReferenceBaselines()
            return
        }
        if (PhonePositionCache.current() == null) resetPhoneReferenceBaselines()
        PhonePositionCache.save(context, position, receivedAt)
        for (rule in getPhoneReferenceRules()) {
            val contactId = requireNotNull(rule.contactId)
            val contact = getContact(contactId)
            val participant = contact?.let { eligibleParticipantProximityPosition(it) }
            if (participant == null) {
                if (rule.inside != null) saveProximityRule(rule.copy(inside = null))
                continue
            }
            val updated = evaluateProximity(rule, participant.toProximityObservation(), receivedAt, observation)
            if (updated != rule) saveProximityEvaluation(rule, updated)
        }
    }

    suspend fun resetPhoneReferenceBaselines() {
        for (rule in getPhoneReferenceRules()) {
            saveProximityRule(rule.copy(
                inside = null, lastObservationAt = null, lastFixAt = null,
                lastReferenceReceivedAt = null, lastReferenceFixAt = null,
            ))
        }
    }

    @Transaction
    suspend fun evaluateProximityRules(contactId: String?, position: ProximityObservation, now: Long) {
        for (rule in getProximityRules(contactId)) {
            val reference = if (rule.referenceType == "PHONE") {
                PhonePositionCache.current()?.let { (phone, receivedAt) ->
                    ProximityObservation(phone.latitude, phone.longitude, receivedAt, phone.timestamp, phone.accuracyMeters.toDouble())
                }
            } else null
            val updated = evaluateProximity(rule, position, now, reference)
            if (updated != rule) saveProximityEvaluation(rule, updated)
        }
    }

    @Transaction
    suspend fun saveProximityEvaluation(before: ProximityRule, updated: ProximityRule) {
        saveProximityRule(updated)
        if (updated.lastEventAt == null ||
            (updated.lastEventAt == before.lastEventAt && updated.lastEvent == before.lastEvent)
        ) return
        val automatic = when (updated.lastEvent) {
            "ENTERED" -> updated.entryAutoEnabled
            "LEFT" -> updated.exitAutoEnabled
            else -> false
        }
        if (!automatic) return
        val previous = lastAutomaticProximityEventAt(updated.id, updated.configuredAt)
        if (previous != null && updated.lastEventAt - previous < updated.minReportingIntervalSeconds * 1_000L) return
        val message = requireNotNull(updated.lastEventMessage).takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Automatic proximity event has no message.")
        insertProximityAction(
            ProximityAction(
                id = newId("proximity-action"), ruleId = updated.id, ruleConfiguredAt = updated.configuredAt,
                event = requireNotNull(updated.lastEvent), message = message, eventAt = updated.lastEventAt,
                expiresAt = updated.lastEventAt + 600_000L, state = "PENDING", updatedAt = updated.lastEventAt,
            ),
        )
    }

    @Query("SELECT * FROM movement_rules WHERE contactId = :contactId")
    fun observeMovementRule(contactId: String): Flow<MovementRule?>

    @Query("SELECT * FROM movement_rules WHERE contactId = :contactId")
    suspend fun getMovementRule(contactId: String): MovementRule?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMovementRule(rule: MovementRule)

    @Query("DELETE FROM movement_rules WHERE contactId = :contactId")
    suspend fun deleteMovementRuleRow(contactId: String)

    @Transaction
    suspend fun deleteMovementRule(contactId: String) {
        cancelPendingActionsForRule(contactId, true, System.currentTimeMillis())
        deleteMovementRuleRow(contactId)
    }

    @Transaction
    suspend fun configureMovementRule(
        contactId: String, enabled: Boolean, threshold: Int, allowUnknownFix: Boolean,
        allowUnknownPrecision: Boolean, expectedConfiguredAt: Long?, message: String = "",
    ) {
        val existing = getMovementRule(contactId)
        check(existing?.configuredAt == expectedConfiguredAt) { "Movement rule changed. Reopen this contact." }
        if (!enabled) {
            deleteMovementRule(contactId)
            return
        }
        require(threshold in 25..5000) { "Movement threshold must be between 25 and 5000 metres." }
        val text = message.trim()
        if (text.isNotBlank()) {
            val parsed = parseEhnMessage(text).getOrThrow()
            require(parsed.scope != MessageScope.SINK) { "Use an @contact or &group destination." }
        }
        val contact = getContact(contactId)
        require(contact != null && contact.positionEnabled && contact.positionEnabledAt != null &&
            contact.enabled && contact.gatewayEnabled && contact.verified && contact.reviewStatus == "APPROVED"
        ) { "An eligible contact with position collection enabled is required." }
        if (existing != null && existing.thresholdMeters == threshold &&
            existing.allowUnknownFixTime == allowUnknownFix && existing.allowUnknownPrecision == allowUnknownPrecision &&
            existing.message == text
        ) return
        val now = maxOf(System.currentTimeMillis(), (existing?.configuredAt ?: 0L) + 1)
        cancelPendingActionsForRule(contactId, true, now)
        saveMovementRule(MovementRule(
            contactId = contactId, enabled = true, thresholdMeters = threshold,
            allowUnknownFixTime = allowUnknownFix, allowUnknownPrecision = allowUnknownPrecision,
            configuredAt = now, lastAlertAt = existing?.lastAlertAt,
            lastAlertDistanceMeters = existing?.lastAlertDistanceMeters, message = text,
        ))
    }

    @Transaction
    suspend fun savePositionAndEvaluateMovement(position: ParticipantPosition) {
        saveParticipantPosition(position)
        val now = System.currentTimeMillis()
        val rule = getMovementRule(position.contactId)
        if (rule != null) {
            val updated = evaluateMovement(rule, position, now)
            if (updated != rule) {
                saveMovementRule(updated)
                if (updated.lastAlertAt != null && updated.lastAlertAt != rule.lastAlertAt && updated.message.isNotBlank()) {
                    insertProximityAction(ProximityAction(
                        id = newId("movement-action"), ruleId = updated.contactId, ruleConfiguredAt = updated.configuredAt,
                        event = "MOVED", message = updated.message, eventAt = updated.lastAlertAt,
                        expiresAt = updated.lastAlertAt + 600_000, state = "PENDING", updatedAt = updated.lastAlertAt,
                    ))
                }
            }
        }
        if (position.precisionBits != null && position.precisionBits !in 1..32) return
        evaluateProximityRules(position.contactId, position.toProximityObservation(), now)
    }

    suspend fun resetAmbiguousMovementBaselines(contacts: List<Contact>) {
        for (contact in contacts) {
            for (proximity in getProximityRules(contact.id)) {
                saveProximityRule(proximity.copy(
                    inside = null, lastObservationAt = null, lastFixAt = null,
                    lastReferenceReceivedAt = null, lastReferenceFixAt = null,
                ))
            }
            val rule = getMovementRule(contact.id) ?: continue
            saveMovementRule(rule.copy(
                baselineLatitude = null, baselineLongitude = null, baselinePrecisionBits = null,
                lastObservationAt = null, lastFixAt = null,
            ))
        }
    }

    @Query("SELECT * FROM participant_positions WHERE contactId = :contactId")
    fun observeParticipantPosition(contactId: String): Flow<ParticipantPosition?>

    @Query("SELECT * FROM participant_positions WHERE contactId = :contactId")
    suspend fun getParticipantPosition(contactId: String): ParticipantPosition?

    @Query("SELECT * FROM contacts WHERE id = :contactId")
    fun observeContact(contactId: String): Flow<Contact?>

    @Query("DELETE FROM participant_positions WHERE contactId = :contactId")
    suspend fun deleteParticipantPosition(contactId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveParticipantPosition(position: ParticipantPosition)

    @Query("SELECT * FROM contacts WHERE aprsAddress = :address LIMIT 2")
    suspend fun findPositionContactsByAprsAddress(address: String): List<Contact>

    @Query("SELECT * FROM contacts WHERE meshtasticNodeId = :address LIMIT 2")
    suspend fun findPositionContactsByMeshtasticAddress(address: String): List<Contact>

    @Transaction
    suspend fun recordAprsPosition(
        endpoint: String,
        position: AprsReceivedPosition,
        receivedAt: Long,
    ) {
        val contacts = findPositionContactsByAprsAddress(endpoint)
        if (contacts.size > 1) resetAmbiguousMovementBaselines(contacts)
        val contact = contacts.singleOrNull() ?: return
        if (!contact.enabled || !contact.gatewayEnabled || !contact.verified ||
            contact.reviewStatus != "APPROVED" || !contact.positionEnabled
        ) return
        val enabledAt = contact.positionEnabledAt ?: return
        if (receivedAt <= enabledAt) return
        val previous = getParticipantPosition(contact.id)
        if (previous != null && previous.receivedAt > receivedAt) return
        savePositionAndEvaluateMovement(
            ParticipantPosition(
                contactId = contact.id,
                transport = "APRS",
                endpoint = endpoint,
                latitude = position.latitude,
                longitude = position.longitude,
                receivedAt = receivedAt,
                provenance = "LIVE_RF",
                reportedTimestamp = position.reportedTimestamp,
            ),
        )
    }

    @Transaction
    suspend fun recordMeshtasticPosition(position: MeshtasticParticipantPosition) {
        val contacts = findPositionContactsByMeshtasticAddress(position.endpoint)
        if (contacts.size > 1) resetAmbiguousMovementBaselines(contacts)
        val contact = contacts.singleOrNull() ?: return
        if (contact.transport != ContactTransport.MESHTASTIC || !contact.enabled ||
            !contact.gatewayEnabled || !contact.verified ||
            contact.reviewStatus != "APPROVED" || !contact.positionEnabled
        ) return
        val enabledAt = contact.positionEnabledAt ?: return
        if (position.receivedAt <= enabledAt) return
        val previous = getParticipantPosition(contact.id)
        if (previous != null && previous.receivedAt > position.receivedAt) return
        savePositionAndEvaluateMovement(
            ParticipantPosition(
                contactId = contact.id,
                transport = "MESHTASTIC",
                endpoint = position.endpoint,
                latitude = position.latitude,
                longitude = position.longitude,
                receivedAt = position.receivedAt,
                acquiredAt = position.acquiredAt,
                provenance = "RECEIVED_PACKET",
                precisionBits = position.precisionBits,
            ),
        )
    }

    @Transaction
    suspend fun recordMeshCorePosition(position: MeshCoreParticipantPosition) {
        val contacts = findMeshCoreContactsForKey(position.endpoint)
        if (contacts.size > 1) resetAmbiguousMovementBaselines(contacts)
        val contact = contacts.singleOrNull() ?: return
        if (contact.transport != ContactTransport.MESHCORE || !contact.enabled ||
            !contact.gatewayEnabled || !contact.verified ||
            contact.reviewStatus != "APPROVED" || !contact.positionEnabled
        ) return
        val enabledAt = contact.positionEnabledAt ?: return
        if (position.receivedAt <= enabledAt) return
        val previous = getParticipantPosition(contact.id)
        if (previous != null && previous.receivedAt > position.receivedAt) return
        if (previous?.lastMeshCoreAdvertTimestamp?.let { position.advertTimestamp <= it } == true) return
        savePositionAndEvaluateMovement(
            ParticipantPosition(
                contactId = contact.id,
                transport = "MESHCORE",
                endpoint = position.endpoint,
                latitude = position.latitude,
                longitude = position.longitude,
                receivedAt = position.receivedAt,
                provenance = "SIGNED_ADVERTISEMENT",
                reportedTimestamp = position.advertTimestamp.toString(),
                lastMeshCoreAdvertTimestamp = position.advertTimestamp,
            ),
        )
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeshCorePositionRequest(request: MeshCorePositionRequest)

    @Query("SELECT * FROM meshcore_position_requests WHERE id = :id")
    suspend fun getMeshCorePositionRequest(id: String): MeshCorePositionRequest?

    @Query("SELECT MAX(createdAt) FROM meshcore_position_requests")
    suspend fun lastMeshCorePositionRequestAt(): Long?

    @Query("SELECT MAX(createdAt) FROM meshcore_position_requests WHERE endpoint = :endpoint")
    suspend fun lastMeshCorePositionRequestAt(endpoint: String): Long?

    @Query("SELECT MAX(createdAt) FROM meshcore_position_requests WHERE contactId = :contactId AND permissionAt = :permissionAt")
    suspend fun lastScheduledMeshCorePositionRequestAt(contactId: String, permissionAt: Long): Long?

    @Query("SELECT EXISTS(SELECT 1 FROM meshcore_position_requests WHERE state IN ('SUBMITTING', 'SUBMITTED'))")
    suspend fun hasActiveMeshCorePositionRequest(): Boolean

    @Query("SELECT * FROM contacts WHERE meshCorePollingEnabled = 1 ORDER BY displayName, id")
    suspend fun getMeshCorePollingContacts(): List<Contact>

    @Query("SELECT MAX(permissionAt) FROM meshcore_position_requests WHERE contactId = :contactId")
    suspend fun lastMeshCorePositionPermissionAt(contactId: String): Long?

    @Query("DELETE FROM meshcore_position_requests WHERE createdAt < :before")
    suspend fun deleteOldMeshCorePositionRequests(before: Long)

    @Query(
        "UPDATE meshcore_position_requests SET state = :state, updatedAt = :now " +
            "WHERE id = :id AND state IN ('SUBMITTING', 'SUBMITTED')",
    )
    suspend fun finishMeshCorePositionRequest(id: String, state: String, now: Long): Int

    @Query("UPDATE meshcore_position_requests SET state = 'SUBMITTED', updatedAt = :now WHERE id = :id AND state = 'SUBMITTING'")
    suspend fun markMeshCorePositionSubmitted(id: String, now: Long): Int

    @Query(
        "UPDATE contacts SET meshCoreRequestStatus = 'Request interrupted; outcome uncertain. Requests paused.', " +
            "meshCoreRequestsEnabled = 0, meshCoreRequestsEnabledAt = NULL, meshCorePollingEnabled = 0 " +
            "WHERE EXISTS (SELECT 1 FROM meshcore_position_requests AS r " +
            "WHERE r.contactId = contacts.id AND r.endpoint = contacts.meshCorePublicKey " +
            "AND r.permissionAt = contacts.meshCoreRequestsEnabledAt AND r.state IN ('SUBMITTING', 'SUBMITTED'))",
    )
    suspend fun markInterruptedMeshCorePositionContacts(): Int

    @Query("UPDATE meshcore_position_requests SET state = 'UNCERTAIN', updatedAt = :now WHERE state IN ('SUBMITTING', 'SUBMITTED')")
    suspend fun recoverMeshCorePositionRequests(now: Long): Int

    @Query(
        "UPDATE contacts SET meshCoreRequestStatus = :status, " +
            "meshCoreRequestsEnabled = CASE WHEN :disable THEN 0 ELSE meshCoreRequestsEnabled END, " +
            "meshCoreRequestsEnabledAt = CASE WHEN :disable THEN NULL ELSE meshCoreRequestsEnabledAt END, " +
            "meshCorePollingEnabled = CASE WHEN :disable THEN 0 ELSE meshCorePollingEnabled END " +
            "WHERE id = :id AND meshCorePublicKey = :endpoint AND meshCoreRequestsEnabled = 1 " +
            "AND meshCoreRequestsEnabledAt = :permissionAt",
    )
    suspend fun updateMeshCoreRequestStatus(
        id: String, endpoint: String, permissionAt: Long, status: String, disable: Boolean,
    ): Int

    @Transaction
    suspend fun recoverInterruptedMeshCorePositionRequests(now: Long) {
        markInterruptedMeshCorePositionContacts()
        recoverMeshCorePositionRequests(now)
    }

    @Transaction
    suspend fun markMeshCorePositionRequestSubmitted(request: MeshCorePositionRequest, now: Long) {
        if (markMeshCorePositionSubmitted(request.id, now) == 1) {
            updateMeshCoreRequestStatus(
                request.contactId, request.endpoint, request.permissionAt,
                "Request submitted; waiting for a response.", false,
            )
        }
    }

    @Transaction
    suspend fun failMeshCorePositionRequest(request: MeshCorePositionRequest, state: String, status: String, now: Long) {
        if (finishMeshCorePositionRequest(request.id, state, now) == 1) {
            updateMeshCoreRequestStatus(
                request.contactId, request.endpoint, request.permissionAt,
                if (state == "UNCERTAIN") "$status Requests paused." else status, state == "UNCERTAIN",
            )
        }
    }

    @Transaction
    suspend fun beginMeshCorePositionRequest(
        contactId: String, endpoint: String, now: Long, scheduled: Boolean = false,
    ): MeshCorePositionRequest {
        val contact = getContact(contactId)
        require(contact != null && contact.transport == ContactTransport.MESHCORE &&
            contact.meshCorePublicKey == endpoint && contact.enabled && contact.gatewayEnabled &&
            contact.verified && contact.reviewStatus == "APPROVED" && contact.positionEnabled &&
            contact.meshCoreRequestsEnabled && countMeshCoreContactsForKey(endpoint) == 1
        ) { "An approved, unique contact with position and request permission is required." }
        val permissionAt = requireNotNull(contact.meshCoreRequestsEnabledAt) {
            "Save the contact's request permission before requesting a position."
        }
        if (scheduled) {
            require(contact.meshCorePollingEnabled &&
                contact.meshCorePollingIntervalMinutes in StationSettingsStore.SUPPORTED_INTERVALS
            ) { "Scheduled position requests are disabled." }
            require(!hasActiveMeshCorePositionRequest()) { "A position request is still in progress." }
            lastScheduledMeshCorePositionRequestAt(contactId, permissionAt)?.let {
                require(now >= it && now - it >= contact.meshCorePollingIntervalMinutes * 60_000L) {
                    "The position request interval has not elapsed."
                }
            }
        }
        require(contact.positionEnabledAt != null && now > permissionAt && now > contact.positionEnabledAt) {
            "Wait until after request permission is saved."
        }
        lastMeshCorePositionRequestAt()?.let {
            require(now >= it && now - it >= 60_000) { "Wait at least one minute between MeshCore requests." }
        }
        lastMeshCorePositionRequestAt(endpoint)?.let {
            require(now >= it && now - it >= 300_000) { "Wait at least five minutes between requests to this contact." }
        }
        deleteOldMeshCorePositionRequests(now - 86_400_000)
        val request = MeshCorePositionRequest(
            id = newId("meshcore-position-request"), contactId = contactId, endpoint = endpoint,
            permissionAt = permissionAt, createdAt = now, updatedAt = now, state = "SUBMITTING",
        )
        insertMeshCorePositionRequest(request)
        updateMeshCoreRequestStatus(contactId, endpoint, permissionAt, "Submitting position request.", false)
        return request
    }

    @Transaction
    suspend fun finishMeshCorePositionResponse(
        request: MeshCorePositionRequest, latitude: Double?, longitude: Double?, receivedAt: Long,
    ): String {
        val stored = getMeshCorePositionRequest(request.id) ?: return "Request no longer exists."
        if (stored.state !in setOf("SUBMITTING", "SUBMITTED")) return "Request is no longer active."
        val contact = getContact(request.contactId)
        val eligible = contact != null && contact.transport == ContactTransport.MESHCORE &&
            contact.meshCorePublicKey == request.endpoint && contact.enabled && contact.gatewayEnabled &&
            contact.verified && contact.reviewStatus == "APPROVED" && contact.positionEnabled &&
            contact.meshCoreRequestsEnabled && contact.meshCoreRequestsEnabledAt == request.permissionAt &&
            contact.positionEnabledAt != null && receivedAt > contact.positionEnabledAt &&
            receivedAt > request.permissionAt && countMeshCoreContactsForKey(request.endpoint) == 1
        if (!eligible) {
            finishMeshCorePositionRequest(request.id, "REVOKED", receivedAt)
            return "Request permission changed; response not stored."
        }
        if (latitude == null || longitude == null) {
            finishMeshCorePositionRequest(request.id, "NO_POSITION", receivedAt)
            updateMeshCoreRequestStatus(
                request.contactId, request.endpoint, request.permissionAt,
                "Response contained no position; requests disabled.", true,
            )
            return "Response contained no position; requests disabled."
        }
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "Invalid telemetry position." }
        val previous = getParticipantPosition(request.contactId)
        val status = if (previous != null && previous.receivedAt > receivedAt) {
            "Response received; a newer position is already stored."
        } else {
            savePositionAndEvaluateMovement(
                ParticipantPosition(
                    contactId = request.contactId, transport = "MESHCORE", endpoint = request.endpoint,
                    latitude = latitude, longitude = longitude, receivedAt = receivedAt,
                    provenance = "REQUEST_RESPONSE",
                    lastMeshCoreAdvertTimestamp = previous?.lastMeshCoreAdvertTimestamp,
                ),
            )
            "Position response received."
        }
        finishMeshCorePositionRequest(request.id, "RESPONSE", receivedAt)
        updateMeshCoreRequestStatus(request.contactId, request.endpoint, request.permissionAt, status, false)
        return status
    }

    @androidx.room.Delete
    suspend fun deleteContact(contact: Contact)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveGroup(group: Group)

    @Query("SELECT * FROM groups WHERE enabled = 1 ORDER BY displayName")
    fun observeGroups(): Flow<List<Group>>

    @Query("SELECT * FROM groups WHERE (:key = '' AND isDefault = 1) OR (:key <> '' AND groupKey = :key) LIMIT 1")
    suspend fun getGroupByKey(key: String): Group?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addGroupMember(member: GroupMember)

    @Query("DELETE FROM group_members WHERE groupId = :groupId")
    suspend fun clearGroupMembers(groupId: String)

    @Query(
        """
        SELECT contacts.* FROM contacts
        JOIN group_members ON group_members.contactId = contacts.id
        WHERE group_members.groupId = :groupId
          AND contacts.enabled = 1
          AND contacts.messagingMode IN ('GROUP', 'BOTH')
        ORDER BY contacts.displayName
        """
    )
    suspend fun listEligibleGroupMembers(groupId: String): List<Contact>

    @Query(
        """
        SELECT * FROM contacts
        WHERE enabled = 1
          AND messagingMode IN ('GROUP', 'BOTH')
          AND (
            (gatewayEnabled = 1 AND aprsAddress IS NOT NULL)
            OR (gatewayEnabled = 1 AND meshtasticNodeId IS NOT NULL)
            OR (smsEnabled = 1 AND smsNumber IS NOT NULL)
          )
        ORDER BY displayName
        """
    )
    suspend fun listDefaultGroupMembers(): List<Contact>

    @Query("SELECT * FROM contacts ORDER BY displayName")
    fun observeContacts(): Flow<List<Contact>>

    @Query(
        "SELECT * FROM contacts WHERE " +
            "(aprsAddress = :aprs OR smsNumber = :sms OR rcsName = :rcs OR meshtasticNodeId = :mesh) " +
            "AND (:aprs <> '' OR :sms <> '' OR :rcs <> '' OR :mesh <> '')"
    )
    suspend fun findRegistrationCandidate(
        aprs: String = "",
        sms: String = "",
        rcs: String = "",
        mesh: String = "",
    ): List<Contact>

    @Query(
        "SELECT * FROM contacts WHERE lower(ehnHandle) = lower(:handle) LIMIT 2"
    )
    suspend fun findContactsByRawHandle(handle: String): List<Contact>

    @Query("SELECT * FROM contacts WHERE id = :id")
    suspend fun getContact(id: String): Contact?

    @Query("SELECT COUNT(*) FROM contacts WHERE meshCorePublicKey = :key")
    suspend fun countMeshCoreContactsForKey(key: String): Int

    @Query("SELECT * FROM contacts WHERE meshCorePublicKey = :key LIMIT 2")
    suspend fun findMeshCoreContactsForKey(key: String): List<Contact>

    @Query(
        """
        SELECT * FROM contacts
        WHERE enabled = 1
          AND (
            lower(ehnHandle) = lower(:name)
          )
        LIMIT 2
        """
    )
    suspend fun findContactsByName(name: String): List<Contact>

    @Query("SELECT * FROM contacts WHERE aprsAddress = :address AND enabled = 1 LIMIT 2")
    suspend fun findByAprsAddress(address: String): List<Contact>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConversation(conversation: Conversation): Long

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): Conversation?

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<Conversation>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMessage(message: Message)

    @Update
    suspend fun updateMessage(message: Message)

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getMessage(id: String): Message?

    @Query(
        "SELECT * FROM messages WHERE sourceTransport = 'MESHCORE' AND direction = 'INBOUND' " +
            "AND state = 'REGISTRATION_WAITING' AND destinationAddress = :nodeKey ORDER BY createdAt"
    )
    suspend fun pendingMeshCoreRegistrations(nodeKey: String): List<Message>

    @Query(
        "SELECT * FROM messages WHERE sourceTransport = 'MESHCORE' AND direction = 'INBOUND' " +
            "AND state = 'GROUP_WAITING' AND sourceAddress = :nodeKey ORDER BY createdAt"
    )
    suspend fun pendingMeshCoreGroupMessages(nodeKey: String): List<Message>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPendingMeshCoreInbox(pending: PendingMeshCoreInbox)

    @Query("SELECT * FROM pending_meshcore_inbox WHERE localNodeKey = :nodeKey ORDER BY rowid")
    suspend fun pendingMeshCoreInbox(nodeKey: String): List<PendingMeshCoreInbox>

    @Query("DELETE FROM pending_meshcore_inbox WHERE logMessageId = :logMessageId")
    suspend fun deletePendingMeshCoreInbox(logMessageId: String)

    @Query(
        "SELECT * FROM messages WHERE sourceTransport = 'MESHTASTIC' " +
            "AND direction = 'INBOUND' AND isEhnTraffic = 1 " +
            "AND sourceAddress = :sender AND protocolMessageId = :packetId LIMIT 1"
    )
    suspend fun findMeshtasticInboxPacket(sender: String, packetId: String): Message?

    @Query(
        "UPDATE messages SET state = 'UNCERTAIN', updatedAt = :now " +
            "WHERE ((direction = 'OUTBOUND' AND state IN ('QUEUED', 'SUBMITTING')) " +
            "OR (direction = 'INBOUND' AND sourceTransport <> 'MESHCORE' " +
            "AND state IN ('RELAY_PENDING', 'RELAY_SUBMITTING'))) " +
            "AND createdAt < :startedAt"
    )
    suspend fun recoverInterruptedOutbound(now: Long, startedAt: Long): Int

    @Query(
        "UPDATE messages SET state = 'UNCERTAIN', updatedAt = :now " +
            "WHERE direction = 'INBOUND' AND sourceTransport <> 'MESHCORE' " +
            "AND state IN ('RELAY_PENDING', 'RELAY_SUBMITTING')"
    )
    suspend fun recoverInterruptedInboundRelays(now: Long): Int

    @Query(
        "UPDATE messages SET state = 'UNCERTAIN', updatedAt = :now " +
            "WHERE sourceTransport = 'MESHCORE' AND direction = 'INBOUND' " +
            "AND state IN ('RELAY_PENDING', 'RELAY_SUBMITTING')"
    )
    suspend fun recoverInterruptedMeshCoreRelays(now: Long): Int

    @Query(
        "UPDATE messages SET state = 'RELAY_SUBMITTING', updatedAt = :now " +
            "WHERE id = :messageId AND state = 'RELAY_PENDING'"
    )
    suspend fun claimPendingMeshCoreRelay(messageId: String, now: Long): Int

    @Query(
        "UPDATE messages SET state = :state, updatedAt = :now " +
            "WHERE id = :messageId AND state IN ('RELAY_PENDING', 'RELAY_SUBMITTING')"
    )
    suspend fun finishMeshCoreRelay(messageId: String, state: String, now: Long): Int

    @Query(
        """
        SELECT * FROM messages
        WHERE sourceTransport = 'APRS'
          AND state = 'SUBMITTED_TO_TNC'
          AND updatedAt < :timeoutCutoff
        """
    )
    suspend fun listTimedOutAprsOutbound(timeoutCutoff: Long): List<Message>

    @Query(
        "UPDATE messages SET state = :state, updatedAt = :now WHERE id = :messageId"
    )
    suspend fun setMessageState(messageId: String, state: String, now: Long)

    @Insert
    suspend fun insertGroupDelivery(delivery: GroupDelivery)

    @Query("SELECT * FROM group_deliveries ORDER BY createdAt DESC LIMIT :limit")
    fun observeGroupDeliveries(limit: Int = 50): Flow<List<GroupDelivery>>

    @Query(
        """
        UPDATE group_deliveries
        SET completedCount = (
            SELECT COUNT(*) FROM messages
            WHERE groupDeliveryId = group_deliveries.id
              AND state IN ('DELIVERED', 'ACKNOWLEDGED', 'FAILED', 'REJECTED', 'UNCERTAIN')
        ),
        successfulCount = (
            SELECT COUNT(*) FROM messages
            WHERE groupDeliveryId = group_deliveries.id
              AND state IN ('DELIVERED', 'ACKNOWLEDGED')
        ),
        failedCount = (
            SELECT COUNT(*) FROM messages
            WHERE groupDeliveryId = group_deliveries.id
              AND state IN ('FAILED', 'REJECTED')
        ),
        uncertainCount = (
            SELECT COUNT(*) FROM messages
            WHERE groupKey = group_deliveries.groupKey
              AND createdAt >= group_deliveries.createdAt
              AND state = 'UNCERTAIN'
        ),
        updatedAt = :now
        WHERE id = :id
        """
    )
    suspend fun refreshGroupDelivery(id: String, now: Long)

    @Query("SELECT id FROM group_deliveries WHERE groupKey = :groupKey ORDER BY createdAt DESC")
    suspend fun groupDeliveryIdsForKey(groupKey: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveReplyContext(context: ReplyContext)

    @Query(
        "SELECT * FROM reply_contexts " +
            "WHERE aprsAddress = :address AND expiresAt >= :now LIMIT 1"
    )
    suspend fun getReplyContext(address: String, now: Long): ReplyContext?

    @Query("SELECT * FROM contacts WHERE id = :id AND enabled = 1 LIMIT 1")
    suspend fun getEnabledContact(id: String): Contact?

    @Query(
        """
        SELECT * FROM messages
        WHERE direction = 'OUTBOUND'
          AND sourceTransport = 'APRS'
          AND destinationAddress = :senderAddress
          AND protocolMessageId = :protocolMessageId
          AND state IN ('SUBMITTED_TO_TNC', 'AWAITING_ACK', 'UNCERTAIN')
        ORDER BY createdAt DESC
        LIMIT 1
        """
    )
    suspend fun findAwaitingAprsMessage(
        senderAddress: String,
        protocolMessageId: String,
    ): Message?

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt")
    fun observeMessages(conversationId: String): Flow<List<Message>>

    @Query(
        """
        SELECT * FROM messages
        WHERE isEhnTraffic = 1
          AND state <> 'UNVERIFIED_SENDER'
          AND body <> ''
        ORDER BY createdAt DESC
        LIMIT :limit
        """
    )
    fun observeRecentMessages(limit: Int = 100): Flow<List<Message>>

    @Query("SELECT * FROM contacts WHERE smsNumber = :number AND enabled = 1 LIMIT 2")
    suspend fun findBySmsNumber(number: String): List<Contact>

    @Query(
        "SELECT * FROM contacts WHERE lower(rcsName) = lower(:name) " +
            "AND enabled = 1 LIMIT 2"
    )
    suspend fun findByRcsName(name: String): List<Contact>

    @Query("SELECT * FROM delivery_attempts WHERE messageId IN (:messageIds)")
    suspend fun deliveryAttemptsForMessages(messageIds: List<String>): List<DeliveryAttempt>

    @Query(
        "SELECT * FROM messages WHERE sourceTransport = :transport " +
            "ORDER BY createdAt DESC LIMIT :limit"
    )
    fun observeTransportMessages(transport: String, limit: Int = 200): Flow<List<Message>>

    @Query(
        "SELECT * FROM messages WHERE conversationId = 'log-meshcore' " +
            "AND sourceTransport = 'MESHCORE' AND direction = 'INBOUND' AND sourceAddress IS NULL " +
            "AND destinationAddress GLOB 'channel [0-9]*' " +
            "AND substr(destinationAddress, 9) NOT GLOB '*[^0-9]*' " +
            "AND CAST(substr(destinationAddress, 9) AS INTEGER) BETWEEN 0 AND 255 " +
            "ORDER BY createdAt DESC"
    )
    fun observeMeshCoreChannelMessages(): Flow<List<Message>>

    @Query(
        "SELECT * FROM messages WHERE conversationId = 'log-meshtastic' " +
            "AND sourceTransport = 'MESHTASTIC' AND direction = 'INBOUND' " +
            "AND destinationAddress = 'broadcast' AND state IN ('TEXT_RX', 'REGISTRATION_IGNORED') " +
            "ORDER BY createdAt DESC"
    )
    fun observeMeshtasticChannelMessages(): Flow<List<Message>>

    @Query(
        "SELECT * FROM messages WHERE (sourceTransport = 'APRS_FRAME' " +
            "OR (sourceTransport = 'APRS' AND direction = 'OUTBOUND')) " +
            "AND (:positionsOnly = 0 OR state LIKE 'POSITION_%') " +
            "ORDER BY createdAt DESC LIMIT :limit"
    )
    fun observeAprsTraffic(positionsOnly: Boolean, limit: Int = 200): Flow<List<Message>>

    @Query(
        "SELECT * FROM messages WHERE (sourceTransport = 'APRS_FRAME' " +
            "OR (sourceTransport = 'APRS' AND direction = 'OUTBOUND')) " +
            "AND (:positionsOnly = 0 OR state LIKE 'POSITION_%') " +
            "AND createdAt >= :since ORDER BY createdAt"
    )
    suspend fun aprsTrafficSince(positionsOnly: Boolean, since: Long): List<Message>

    @Query(
        "SELECT * FROM messages WHERE sourceTransport = :transport " +
            "AND createdAt >= :since ORDER BY createdAt"
    )
    suspend fun transportMessagesSince(transport: String, since: Long): List<Message>

    @Query(
        """
        DELETE FROM messages
        WHERE isEhnTraffic = 0 AND createdAt < :cutoff
        """
    )
    suspend fun pruneTransportMessages(cutoff: Long): Int

    @Query("DELETE FROM received_packets WHERE receivedAt < :cutoff")
    suspend fun pruneReceivedPackets(cutoff: Long): Int

    @Query("SELECT COUNT(*) FROM messages")
    suspend fun messageCount(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDeliveryAttempt(attempt: DeliveryAttempt)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReceivedPacket(packet: ReceivedPacket): Long

    @Query(
        "SELECT EXISTS(SELECT 1 FROM sms_mesh_relay_receipts " +
            "WHERE contactId = :contactId AND bodyHash = :bodyHash AND receivedAt >= :since)"
    )
    suspend fun hasRecentSmsMeshRelay(contactId: String, bodyHash: String, since: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSmsMeshRelayReceipt(receipt: SmsMeshRelayReceipt): Long

    @Query("DELETE FROM sms_mesh_relay_receipts WHERE receivedAt < :cutoff")
    suspend fun pruneSmsMeshRelayReceipts(cutoff: Long)

    @Transaction
    suspend fun reserveSmsMeshRelay(receipt: SmsMeshRelayReceipt, since: Long): Boolean {
        pruneSmsMeshRelayReceipts(receipt.receivedAt - 30L * 24 * 60 * 60 * 1000)
        if (hasRecentSmsMeshRelay(receipt.contactId, receipt.bodyHash, since)) return false
        return insertSmsMeshRelayReceipt(receipt) != -1L
    }

    @Query("SELECT * FROM received_packets ORDER BY receivedAt DESC LIMIT :limit")
    suspend fun recentPackets(limit: Int): List<ReceivedPacket>

    @Query("SELECT COUNT(*) FROM received_packets")
    suspend fun packetCount(): Int

    @Transaction
    suspend fun insertMessageAndAttempt(message: Message, attempt: DeliveryAttempt) {
        insertMessage(message)
        insertDeliveryAttempt(attempt)
    }
}

