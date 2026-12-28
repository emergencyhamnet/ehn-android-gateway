package org.emergencyham.androidgateway.gateways.kv4p

import android.hardware.usb.UsbDevice
import org.emergencyham.androidgateway.transport.usb.UsbSerialDeviceSelector
import org.emergencyham.androidgateway.transport.usb.UsbSerialSettings

object Kv4pUsbProfile {
    val selector = UsbSerialDeviceSelector { device: UsbDevice ->
        device.vendorId == VENDOR_ID && device.productId == PRODUCT_ID
    }

    val serialSettings = UsbSerialSettings(baudRate = 115_200)

    private const val VENDOR_ID = 4292
    private const val PRODUCT_ID = 60000
}
