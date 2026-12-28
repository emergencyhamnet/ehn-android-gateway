package org.emergencyham.androidgateway.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.SmsManager
import android.util.Log
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.DeliveryAttempt
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsGateway(private val context: Context) {
    fun send(
        phoneNumber: String,
        text: String,
        groupKey: String? = null,
        groupDeliveryId: String? = null,
    ): Result<Unit> {
        val destination = phoneNumber.trim()
        if (destination.isEmpty()) return Result.failure(IllegalArgumentException("SMS number is required."))
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("SMS message is required."))
        CoroutineScope(Dispatchers.IO).launch {
            submit(destination, text, groupKey, groupDeliveryId) { true }
        }
        return Result.success(Unit)
    }

    suspend fun sendRelay(
        phoneNumber: String, text: String, groupKey: String? = null, maySubmit: suspend () -> Boolean = { true },
    ): Result<Unit> {
        val destination = phoneNumber.trim()
        if (destination.isEmpty()) return Result.failure(IllegalArgumentException("SMS number is required."))
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("SMS message is required."))
        return submit(destination, text, groupKey, null, maySubmit)
    }

    private suspend fun submit(
        destination: String,
        text: String,
        groupKey: String?,
        groupDeliveryId: String?,
        maySubmit: suspend () -> Boolean,
    ): Result<Unit> {
        val messageId = newId("message")
        val now = System.currentTimeMillis()
        val message = Message(
            id = messageId,
            conversationId = "sms:$destination",
            direction = "OUTBOUND",
            sourceTransport = "SMS",
            sourceAddress = null,
            destinationTransport = "SMS",
            destinationAddress = destination,
            body = text,
            state = "QUEUED",
            conversationScope = if (groupKey == null) "DIRECT" else "GROUP",
            groupKey = groupKey,
            groupDeliveryId = groupDeliveryId,
            isEhnTraffic = true,
            createdAt = now,
            updatedAt = now,
        )
        val dao = GatewayDatabase.get(context).gatewayDao()
        var persisted = false
        var submissionStarted = false
        return try {
                dao.insertConversation(
                    Conversation(
                        id = message.conversationId,
                        title = destination,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
                dao.insertMessage(message)
                persisted = true
                val parts = SmsManager.getDefault().divideMessage(text)
                val sentIntents = ArrayList(parts.indices.map {
                    statusIntent(SmsStatusReceiver.ACTION_SENT, messageId, it, parts.size)
                })
                val deliveredIntents = ArrayList(parts.indices.map {
                    statusIntent(SmsStatusReceiver.ACTION_DELIVERED, messageId, it, parts.size)
                })
                check(maySubmit()) { "Message is no longer eligible for submission." }
                dao.updateMessage(message.copy(state = "SUBMITTING", updatedAt = System.currentTimeMillis()))
                check(maySubmit()) { "Message is no longer eligible for submission." }
                submissionStarted = true
                SmsManager.getDefault().sendMultipartTextMessage(
                    destination,
                    null,
                    parts,
                    sentIntents,
                    deliveredIntents,
                )
                SmsRuntime.update {
                    it.copy(
                        sendEnabled = true,
                        sentCount = it.sentCount + 1,
                        lastEvent = "SMS submitted locally to $destination",
                    )
                }
                Result.success(Unit)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Log.e("EhnSmsGateway", "SMS submission failed", exception)
            if (persisted) {
                try {
                    dao.setMessageState(
                        messageId,
                        if (submissionStarted) "UNCERTAIN" else "FAILED",
                        System.currentTimeMillis(),
                    )
                } catch (persistenceError: Exception) {
                    Log.e("EhnSmsGateway", "Could not record SMS submission failure", persistenceError)
                }
            }
            val detail = if (submissionStarted) {
                "SMS submission uncertain; check before retrying: ${exception.message}"
            } else {
                "SMS submission failed: ${exception.message}"
            }
            SmsRuntime.update { it.copy(lastEvent = detail) }
            Result.failure(IllegalStateException(detail, exception))
        }
    }

    private fun statusIntent(action: String, messageId: String, partIndex: Int, partCount: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SmsStatusReceiver::class.java)
                .setAction(action)
                .setData(Uri.parse("ehn-sms://status/$messageId/$partIndex"))
                .putExtra(SmsStatusReceiver.EXTRA_MESSAGE_ID, messageId)
                .putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, partIndex)
                .putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, partCount),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

