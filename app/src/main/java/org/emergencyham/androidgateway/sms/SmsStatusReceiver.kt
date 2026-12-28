package org.emergencyham.androidgateway.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.emergencyham.androidgateway.data.DeliveryAttempt
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.newId

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getStringExtra(EXTRA_MESSAGE_ID) ?: return
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        if (partCount <= 0 || partIndex !in 0 until partCount) {
            Log.e("EhnSmsStatus", "Invalid SMS part callback")
            return
        }
        val state = when (intent.action) {
            ACTION_SENT -> if (resultCode == Activity.RESULT_OK) "SUBMITTED" else "FAILED"
            ACTION_DELIVERED -> if (resultCode == Activity.RESULT_OK) "DELIVERED" else "UNCERTAIN"
            else -> return
        }
        val pending = goAsync()
        val code = resultCode
        CoroutineScope(Dispatchers.IO).launch {
            try {
            val db = GatewayDatabase.get(context)
            val dao = db.gatewayDao()
            var aggregate = state
            db.withTransaction {
                dao.insertDeliveryAttempt(
                    DeliveryAttempt(
                        id = newId("attempt"),
                        messageId = messageId,
                        transport = "SMS",
                        attemptNumber = partIndex + 1,
                        outcome = state,
                        errorDetail = if (code == Activity.RESULT_OK) null else "resultCode=$code",
                        attemptedAt = System.currentTimeMillis(),
                    ),
                )
                aggregate = aggregateSmsStatus(partCount, dao.deliveryAttemptsForMessages(listOf(messageId)))
                dao.getMessage(messageId)?.let {
                    dao.updateMessage(it.copy(state = aggregate, updatedAt = System.currentTimeMillis()))
                }
            }
            dao.getMessage(messageId)?.groupKey?.let { groupKey ->
                dao.groupDeliveryIdsForKey(groupKey).forEach {
                    dao.refreshGroupDelivery(it, System.currentTimeMillis())
                }
            }
            SmsRuntime.update {
                it.copy(lastEvent = "SMS $aggregate for message $messageId")
            }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("EhnSmsStatus", "Could not record SMS delivery status", error)
                SmsRuntime.update { it.copy(lastEvent = "SMS delivery status could not be recorded: ${error.message}") }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SENT = "org.emergencyham.androidgateway.SMS_SENT"
        const val ACTION_DELIVERED = "org.emergencyham.androidgateway.SMS_DELIVERED"
        const val EXTRA_MESSAGE_ID = "messageId"
        const val EXTRA_PART_INDEX = "partIndex"
        const val EXTRA_PART_COUNT = "partCount"
    }
}

internal fun aggregateSmsStatus(partCount: Int, attempts: List<DeliveryAttempt>): String {
    val relevant = attempts.filter { it.attemptNumber in 1..partCount }
    if (relevant.filter { it.outcome == "DELIVERED" }.map { it.attemptNumber }.toSet().size == partCount) {
        return "DELIVERED"
    }
    if (relevant.any { it.outcome == "FAILED" }) return "FAILED"
    if (relevant.any { it.outcome == "UNCERTAIN" }) return "UNCERTAIN"
    if (relevant.filter { it.outcome == "SUBMITTED" || it.outcome == "DELIVERED" }
            .map { it.attemptNumber }.toSet().size == partCount
    ) return "SUBMITTED"
    return "SUBMITTING"
}

