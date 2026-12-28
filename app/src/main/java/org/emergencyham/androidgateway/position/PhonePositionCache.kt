package org.emergencyham.androidgateway.position

import android.content.Context

internal object PhonePositionCache {
    private data class Entry(val position: PhonePosition, val receivedAt: Long, val context: Context)
    @Volatile private var entry: Entry? = null

    fun current(): Pair<PhonePosition, Long>? {
        val saved = entry ?: return null
        if (!PhonePositionProvider(saved.context).hasPermission()) {
            entry = null
            return null
        }
        return saved.position to saved.receivedAt
    }

    fun save(context: Context, position: PhonePosition, receivedAt: Long) {
        entry = Entry(position, receivedAt, context.applicationContext)
    }

    fun clear() {
        entry = null
    }
}
