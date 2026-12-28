package org.emergencyham.androidgateway.position

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.emergencyham.androidgateway.MainActivity
import org.emergencyham.androidgateway.R
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.settings.StationSettingsStore

class PhonePositionService : Service() {
    private val errors = CoroutineExceptionHandler { _, error ->
        Log.e("EhnPosition", "Phone position monitoring failed", error)
        PhonePositionStore.reportError("Phone position monitoring failed: ${error.message}")
        stopSelf()
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Phone position", NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val open = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ehn_app_icon)
                .setContentTitle("EHN phone position")
                .setContentText("Phone position monitoring is active")
                .setContentIntent(open)
                .setOngoing(true)
                .build()
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (error: SecurityException) {
            Log.w("EhnPosition", "Cannot start phone location service", error)
            PhonePositionStore.reportError("Open the app and grant precise location access to resume phone position.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (monitoringStarted) return START_NOT_STICKY
        monitoringStarted = true
        PhonePositionStore.setMonitoring(true)
        scope.launch {
            val settings = StationSettingsStore(this@PhonePositionService).settings
            val rules = GatewayDatabase.get(this@PhonePositionService).gatewayDao().observePhonePositionNeeded()
            combine(settings, rules, ::phonePositionNeeded).distinctUntilChanged().collectLatest { needed ->
                if (!needed) {
                    stopSelf()
                } else {
                    while (isActive) {
                        PhonePositionStore.refresh(this@PhonePositionService)
                        delay(60_000L)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private var monitoringStarted = false

    override fun onDestroy() {
        scope.cancel()
        PhonePositionStore.setMonitoring(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "ehn_phone_position"
        private const val NOTIFICATION_ID = 4104

        fun start(context: Context) {
            context.startForegroundService(Intent(context, PhonePositionService::class.java))
        }
    }
}
