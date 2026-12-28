package org.emergencyham.androidgateway.gateways.meshtastic

import org.emergencyham.androidgateway.transport.usb.UsbSerialDeviceSelector
import org.emergencyham.androidgateway.transport.usb.UsbSerialSettings

object MeshtasticUsbProfile {
    fun selector(vendorId: Int, productId: Int) = UsbSerialDeviceSelector { device ->
        device.vendorId == vendorId && device.productId == productId
    }
    val serialSettings = UsbSerialSettings(baudRate = 115200, dtr = true, rts = true)
}
