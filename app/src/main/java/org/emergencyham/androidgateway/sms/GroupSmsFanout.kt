package org.emergencyham.androidgateway.sms

import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.transport
import org.emergencyham.androidgateway.messaging.MessageScope
import org.emergencyham.androidgateway.messaging.canSend

data class GroupSmsOutcome(val submitted: Int, val failures: List<String>)

class GroupSmsFanout(
    private val dao: GatewayDao,
    private val sendSms: suspend (String, String, String) -> Result<Unit>,
) {
    suspend fun send(text: String, groupKey: String, sourceContactId: String? = null): GroupSmsOutcome {
        val sourceNumber = sourceContactId?.let { dao.getContact(it)?.smsNumber }
        val members = dao.listDefaultGroupMembers()
            .filter { it.id != sourceContactId && it.transport == ContactTransport.SMS }
            .filter { it.canSend(MessageScope.GROUP) && it.smsEnabled && it.verified && it.reviewStatus == "APPROVED" }
            .filter { !it.smsNumber.isNullOrBlank() }
            .filter { sourceNumber == null || it.smsNumber != sourceNumber }
            .distinctBy { it.smsNumber }
        var submitted = 0
        val failures = mutableListOf<String>()
        for (member in members) {
            val current = dao.getContact(member.id)
            if (current == null || current.transport != ContactTransport.SMS ||
                !current.canSend(MessageScope.GROUP) || !current.smsEnabled ||
                !current.verified || current.reviewStatus != "APPROVED" ||
                current.smsNumber != member.smsNumber
            ) {
                failures.add("${member.displayName}: contact changed before submission")
                continue
            }
            sendSms(requireNotNull(current.smsNumber), text, groupKey).fold(
                onSuccess = { submitted++ },
                onFailure = { failures.add("${member.displayName}: ${it.message ?: "SMS submission failed"}") },
            )
        }
        return GroupSmsOutcome(submitted, failures)
    }
}
