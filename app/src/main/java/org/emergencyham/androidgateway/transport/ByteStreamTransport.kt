package org.emergencyham.androidgateway.transport

enum class ByteStreamConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    PERMISSION_REQUIRED,
    ERROR,
}

enum class ByteStreamTransportKind {
    USB_SERIAL,
    BLUETOOTH_LE,
    BLUETOOTH_CLASSIC,
}

data class ByteStreamConnectionState(
    val kind: ByteStreamTransportKind = ByteStreamTransportKind.USB_SERIAL,
    val phase: ByteStreamConnectionPhase = ByteStreamConnectionPhase.DISCONNECTED,
    val detail: String = "Not connected",
)

interface ByteStreamListener {
    // Chunks may split or combine protocol frames; delivery must preserve byte order.
    fun onBytesReceived(bytes: ByteArray)
    fun onConnectionStateChanged(state: ByteStreamConnectionState)
}

interface ByteStreamTransport : AutoCloseable {
    val kind: ByteStreamTransportKind

    fun connect(listener: ByteStreamListener)

    /**
     * Queues bytes in transport order. A successful return means accepted by the local
     * transport queue; completion reports the link write result. Immediate rejection does
     * not invoke the callback.
     */
    fun write(
        bytes: ByteArray,
        onComplete: (Result<Unit>) -> Unit,
    ): Result<Unit>

    override fun close()
}
