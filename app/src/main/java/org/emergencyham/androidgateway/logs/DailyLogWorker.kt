package org.emergencyham.androidgateway.logs

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.data.GatewayDatabase

internal fun dailySnapshotTransports(settings: StationSettings): List<String> {
    if (!settings.dailyLogExportEnabled) return emptyList()
    return buildList {
        if (settings.gatewayLogEnabled) add("APRS")
        if (settings.smsLogEnabled) add("SMS")
        if (settings.gatewayLogEnabled) {
            add("MESHTASTIC")
            add("MESHCORE")
        }
    }
}

class DailyLogWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val settings = StationSettingsStore(applicationContext).settings.first()
        val transports = dailySnapshotTransports(settings)
        if (transports.isNotEmpty()) {
            val exporter = TransportLogExporter(applicationContext)
            val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
            transports.forEach { exporter.export(it, since) }
        }
        val cutoff =
            System.currentTimeMillis() - TimeUnit.DAYS.toMillis(settings.logRetentionDays.toLong())
        GatewayDatabase.get(applicationContext).gatewayDao().apply {
            pruneTransportMessages(cutoff)
            pruneReceivedPackets(cutoff)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "ehn_daily_transport_logs"

        fun configure(context: Context, @Suppress("UNUSED_PARAMETER") enabled: Boolean) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<DailyLogWorker>(24, TimeUnit.HOURS).build(),
            )
        }
    }
}

