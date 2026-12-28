package org.emergencyham.androidgateway.gateways.kv4p

internal data class UsbAttachmentIdentity(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
)

internal class UsbAttachmentSelection {
    @Volatile private var selected: UsbAttachmentIdentity? = null

    fun select(identity: UsbAttachmentIdentity) {
        selected = identity
    }

    fun clear() {
        selected = null
    }

    fun current(): UsbAttachmentIdentity? = selected

    fun matches(identity: UsbAttachmentIdentity): Boolean = selected == identity
}
