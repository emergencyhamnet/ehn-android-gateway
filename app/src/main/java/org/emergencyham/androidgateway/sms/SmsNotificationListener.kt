package org.emergencyham.androidgateway.sms

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import java.security.MessageDigest

class SmsNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(notification: StatusBarNotification) {
        if (notification.packageName != "com.google.android.apps.messaging") return
        process(notification)
    }

    override fun onListenerConnected() {
        activeNotifications
            .filter { it.packageName == "com.google.android.apps.messaging" }
            .forEach { process(it, existingNotification = true) }
    }

    private fun process(notification: StatusBarNotification, existingNotification: Boolean = false) {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(
            notification.notification,
        )
        val newest = style?.messages?.maxByOrNull { it.timestamp }
        val sender = newest?.person?.name?.toString()?.trim()
            ?: newest?.sender?.toString()?.trim()
            ?: notification.notification.extras
                .getCharSequence("android.title")
                ?.toString()
                ?.trim()
                .orEmpty()
        val body = newest?.text?.toString()?.trim()
            ?: notification.notification.extras
                .getCharSequence("android.text")
                ?.toString()
                ?.trim()
                .orEmpty()
        if (sender.isEmpty() || body.isEmpty()) {
            Log.d(TAG, "Messages notification has no usable sender/body")
            return
        }
        val key = MessageDigest.getInstance("SHA-256")
            .digest("${notification.key}|$sender|$body|${newest?.timestamp ?: notification.postTime}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        Log.d(TAG, "ingest source=GoogleMessages sender=${sender.length} body=${body.length}")
        SmsEventIngestor.ingest(
            this, sender, body, "notification:$key",
            notificationTimestamp = newest?.timestamp ?: notification.postTime,
            existingNotification = existingNotification,
        )
    }

    companion object {
        private const val TAG = "EhnSmsListener"
    }
}

