package org.emergencyham.androidgateway.logs

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Message
import java.time.LocalDate

class TransportLogExporter(private val context: Context) {
    suspend fun export(transport: String, since: Long): String {
        val dao = GatewayDatabase.get(context).gatewayDao()
        val messages = when (transport) {
            "APRS_FRAMES" -> dao.aprsTrafficSince(false, since)
            "APRS_POSITIONS" -> dao.aprsTrafficSince(true, since)
            else -> dao.transportMessagesSince(transport, since)
        }
        val fileName = "ehn-${transport.lowercase()}-${LocalDate.now()}-${System.currentTimeMillis()}.csv"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension("csv"))
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/EHN Gateway Logs")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Android could not create the log export.")
        resolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
            writer.appendLine("timestamp,direction,source,destination,state,message")
            messages.forEach { writer.appendLine(it.toCsv()) }
        } ?: error("Android could not open the log export.")
        return fileName
    }
}

private fun Message.toCsv(): String =
    listOf(
        createdAt.toString(),
        direction,
        sourceAddress.orEmpty(),
        destinationAddress.orEmpty(),
        state,
        body,
    ).joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }

