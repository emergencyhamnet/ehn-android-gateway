package org.emergencyham.androidgateway.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import java.util.concurrent.atomic.AtomicInteger

class SmsInboundReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val groups = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            .groupBy { it.originatingAddress.orEmpty() }
        if (groups.isEmpty()) return
        val pending = goAsync()
        val remaining = AtomicInteger(groups.size)
        groups
            .forEach { (sender, parts) ->
                val body = parts.joinToString("") { it.messageBody.orEmpty() }
                SmsEventIngestor.ingest(
                    context,
                    sender.ifBlank { "unknown" },
                    body,
                    "broadcast:${sender}|${body}|${parts.joinToString(",") { it.timestampMillis.toString() }}",
                    onComplete = { if (remaining.decrementAndGet() == 0) pending.finish() },
                )
            }
    }
}

