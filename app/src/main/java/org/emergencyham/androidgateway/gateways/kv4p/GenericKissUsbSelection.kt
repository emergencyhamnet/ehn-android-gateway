package org.emergencyham.androidgateway.gateways.kv4p

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import org.emergencyham.androidgateway.transport.usb.UsbSerialDeviceSelector

object GenericKissUsbSelection {
    private val selection = UsbAttachmentSelection()
    private var registeredContext: Context? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            clearIfDetached(device)
        }
    }

    @Synchronized
    private fun clearIfDetached(device: UsbDevice?) {
        if (device == null || selection.matches(device.identity())) clear()
    }

    @Synchronized
    fun select(context: Context, device: UsbDevice) {
        clear()
        val appContext = context.applicationContext
        ContextCompat.registerReceiver(
            appContext, receiver, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        registeredContext = appContext
        selection.select(device.identity())
        val attached = appContext.getSystemService(UsbManager::class.java).deviceList[device.deviceName]
        if (attached == null || attached.deviceId != device.deviceId) {
            clear()
            throw IllegalStateException("Selected USB device was disconnected; select it again.")
        }
    }

    @Synchronized
    fun clear() {
        selection.clear()
        registeredContext?.unregisterReceiver(receiver)
        registeredContext = null
    }

    private fun UsbDevice.identity() = UsbAttachmentIdentity(deviceId, deviceName, vendorId, productId)

    val selector = UsbSerialDeviceSelector { device -> selection.matches(device.identity()) }

    fun hasSelection(): Boolean = selection.current() != null

    fun selectedDeviceSelector(): UsbSerialDeviceSelector? {
        val identity = selection.current() ?: return null
        return UsbSerialDeviceSelector { candidate -> identity == candidate.identity() }
    }
}
