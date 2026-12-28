package org.emergencyham.androidgateway.transport.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

// connectedDevice foreground services require USB authorization before promotion.
class UsbSerialPermissionGate(
    private val context: Context,
    private val onResult: (Result<Unit>) -> Unit,
) : AutoCloseable {
    private val manager = context.getSystemService(UsbManager::class.java)
    private val action = "${context.packageName}.USB_SERVICE_PERMISSION"
    private var registered = false
    private var pendingDeviceId: Int? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                ?: return
            if (device.deviceId != pendingDeviceId) return
            pendingDeviceId = null
            onResult(
                if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) &&
                    manager.hasPermission(device)
                ) {
                    Result.success(Unit)
                } else {
                    Result.failure(IllegalStateException("USB access was denied. Allow access before connecting."))
                },
            )
        }
    }

    fun request(selector: UsbSerialDeviceSelector): Result<Boolean> {
        val devices = manager.deviceList.values.filter(selector::matches)
        if (devices.size != 1) {
            return Result.failure(
                IllegalStateException(
                    if (devices.isEmpty()) "The selected gateway's USB device is not connected."
                    else "Multiple matching USB devices are connected; select one device.",
                ),
            )
        }
        val device = devices.single()
        if (manager.hasPermission(device)) return Result.success(true)
        if (!registered) {
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            registered = true
        }
        if (pendingDeviceId != device.deviceId) {
            pendingDeviceId = device.deviceId
            manager.requestPermission(
                device,
                PendingIntent.getBroadcast(
                    context, 0, Intent(action).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                ),
            )
        }
        return Result.success(false)
    }

    override fun close() {
        if (registered) context.unregisterReceiver(receiver)
        registered = false
        pendingDeviceId = null
    }
}
