package org.emergencyham.androidgateway.transport.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import org.emergencyham.androidgateway.transport.ByteStreamTransportKind

fun interface UsbSerialDeviceSelector {
    fun matches(device: UsbDevice): Boolean
}

data class UsbSerialSettings(
    val baudRate: Int,
    val dataBits: Int = UsbSerialPort.DATABITS_8,
    val stopBits: Int = UsbSerialPort.STOPBITS_1,
    val parity: Int = UsbSerialPort.PARITY_NONE,
    val flowControl: UsbSerialPort.FlowControl = UsbSerialPort.FlowControl.NONE,
    val portIndex: Int = 0,
    val dtr: Boolean? = null,
    val rts: Boolean? = null,
) {
    init {
        require(baudRate > 0)
        require(portIndex >= 0)
    }
}

class UsbSerialByteStreamTransport(
    context: Context,
    private val selector: UsbSerialDeviceSelector,
    private val settings: UsbSerialSettings,
    private val onSelectedDeviceDetached: () -> Unit = {},
    private val reconnectAfterDetach: Boolean = true,
) : ByteStreamTransport {
    override val kind = ByteStreamTransportKind.USB_SERIAL

    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(UsbManager::class.java)
    private val reader: ExecutorService =
        Executors.newSingleThreadExecutor { Thread(it, "usb-byte-stream-reader") }
    private val writer: ExecutorService =
        Executors.newSingleThreadExecutor { Thread(it, "usb-byte-stream-writer") }
    private val connector: ExecutorService =
        Executors.newSingleThreadExecutor { Thread(it, "usb-byte-stream-connector") }
    private val opening = AtomicBoolean(false)
    private val open = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val deviceLock = Any()
    @Volatile private var listener: ByteStreamListener? = null
    @Volatile private var serialPort: UsbSerialPort? = null
    @Volatile private var deviceConnection: UsbDeviceConnection? = null

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = getUsbDevice(intent) ?: return
            if (!selector.matches(device)) return
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                connect(listener ?: return)
            } else {
                updateState(
                    ByteStreamConnectionPhase.PERMISSION_REQUIRED,
                    "USB permission was denied",
                )
            }
        }
    }

    private val deviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = getUsbDevice(intent) ?: return
                    if (selector.matches(device)) connect(listener ?: return)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = getUsbDevice(intent)
                    if (device == null || selector.matches(device)) {
                        onSelectedDeviceDetached()
                        if (reconnectAfterDetach) {
                            closeDevice(
                                ByteStreamConnectionPhase.DISCONNECTED,
                                "USB serial device disconnected",
                            )
                        } else {
                            close()
                        }
                    }
                }
            }
        }
    }

    private var receiversRegistered = false

    @Synchronized
    override fun connect(listener: ByteStreamListener) {
        if (closed.get()) {
            listener.onConnectionStateChanged(
                ByteStreamConnectionState(
                        kind = kind,
                        phase = ByteStreamConnectionPhase.ERROR,
                        detail = "USB transport is closed",
                ),
            )
            return
        }
        this.listener = listener
        registerReceivers()
        val matchingDevices = usbManager.deviceList.values.filter(selector::matches)
        if (matchingDevices.isEmpty()) {
            updateState(
                ByteStreamConnectionPhase.DISCONNECTED,
                "Selected USB serial device is not connected",
            )
            return
        }
        if (matchingDevices.size > 1) {
            closeDevice(
                ByteStreamConnectionPhase.ERROR,
                "Multiple USB serial devices match; select one device explicitly",
            )
            return
        }
        val device = matchingDevices.single()
        if (usbManager.hasPermission(device)) {
            openDevice(device)
        } else {
            updateState(
                ByteStreamConnectionPhase.PERMISSION_REQUIRED,
                "Allow USB access to the selected serial device",
            )
            val permissionIntent = PendingIntent.getBroadcast(
                appContext,
                USB_PERMISSION_REQUEST_CODE,
                Intent(USB_PERMISSION_ACTION).setPackage(appContext.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            usbManager.requestPermission(device, permissionIntent)
        }
    }

    override fun write(
        bytes: ByteArray,
        onComplete: (Result<Unit>) -> Unit,
    ): Result<Unit> {
        val activePort = serialPort
        if (!open.get() || activePort == null) {
            return Result.failure(IllegalStateException("USB serial device is not connected"))
        }
        val payload = bytes.copyOf()
        return try {
            writer.execute {
                try {
                    if (closed.get() || !open.get() || serialPort !== activePort) {
                        throw IOException("USB connection changed before queued write")
                    }
                    activePort.write(payload, IO_TIMEOUT_MS)
                    onComplete(Result.success(Unit))
                } catch (exception: IOException) {
                    if (serialPort === activePort) {
                        closeDevice(
                            ByteStreamConnectionPhase.ERROR,
                            "USB serial write failed: ${exception.message}",
                        )
                    }
                    onComplete(Result.failure(exception))
                }
            }
            Result.success(Unit)
        } catch (exception: java.util.concurrent.RejectedExecutionException) {
            Result.failure(exception)
        }
    }

    @Synchronized
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        closeDevice(ByteStreamConnectionPhase.DISCONNECTED, "USB transport stopped")
        if (receiversRegistered) {
            appContext.unregisterReceiver(permissionReceiver)
            appContext.unregisterReceiver(deviceReceiver)
            receiversRegistered = false
        }
        reader.shutdownNow()
        writer.shutdown()
        connector.shutdownNow()
    }

    private fun registerReceivers() {
        if (receiversRegistered) return
        val permissionFilter = IntentFilter(USB_PERMISSION_ACTION)
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(
                permissionReceiver,
                permissionFilter,
                Context.RECEIVER_NOT_EXPORTED,
            )
            appContext.registerReceiver(
                deviceReceiver,
                filter,
                Context.RECEIVER_EXPORTED,
            )
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(permissionReceiver, permissionFilter)
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(deviceReceiver, filter)
        }
        receiversRegistered = true
    }

    private fun openDevice(device: UsbDevice) {
        if (closed.get() || open.get() || !opening.compareAndSet(false, true)) return
        updateState(ByteStreamConnectionPhase.CONNECTING, "Opening USB serial device")
        try {
            connector.execute { openDeviceOnWorker(device) }
        } catch (exception: java.util.concurrent.RejectedExecutionException) {
            opening.set(false)
            updateState(
                ByteStreamConnectionPhase.ERROR,
                "USB connection could not be scheduled: ${exception.message}",
            )
        }
    }

    private fun openDeviceOnWorker(device: UsbDevice) {
        try {
            val connection = usbManager.openDevice(device)
            if (connection == null) {
                updateState(ByteStreamConnectionPhase.ERROR, "Android could not open USB device")
                return
            }
            deviceConnection = connection
            val driver = UsbSerialProber.getDefaultProber().probeDevice(device)
            if (driver == null) {
                connection.close()
                deviceConnection = null
                updateState(ByteStreamConnectionPhase.ERROR, "Unsupported USB serial device")
                return
            }
            val port = driver.ports.getOrNull(settings.portIndex)
            if (port == null) {
                connection.close()
                deviceConnection = null
                updateState(ByteStreamConnectionPhase.ERROR, "Configured USB serial port is absent")
                return
            }
            try {
                port.open(connection)
                port.setParameters(
                    settings.baudRate,
                    settings.dataBits,
                    settings.stopBits,
                    settings.parity,
                )
                port.setFlowControl(settings.flowControl)
                settings.dtr?.let { port.dtr = it }
                settings.rts?.let { port.rts = it }
            } catch (exception: IOException) {
                try {
                    port.close()
                } catch (_: IOException) {
                    // Preserve the original setup failure.
                }
                connection.close()
                deviceConnection = null
                updateState(
                    ByteStreamConnectionPhase.ERROR,
                    "USB serial setup failed: ${exception.message}",
                )
                return
            }
            val selectionChanged = synchronized(deviceLock) {
                if (closed.get() || !selector.matches(device) ||
                    usbManager.deviceList[device.deviceName]?.deviceId != device.deviceId ||
                    usbManager.deviceList.values.count(selector::matches) != 1
                ) {
                    try {
                        port.close()
                    } catch (_: IOException) {
                        // The detached port may already be closed.
                    }
                    connection.close()
                    deviceConnection = null
                    true
                } else {
                    serialPort = port
                    open.set(true)
                    false
                }
            }
            if (selectionChanged) {
                if (!closed.get()) {
                    updateState(ByteStreamConnectionPhase.ERROR, "USB selection changed; reconnect with one matching device.")
                }
                return
            }
            updateState(
                ByteStreamConnectionPhase.CONNECTED,
                "${settings.baudRate} baud, ${settings.dataBits}-bit serial",
            )
            reader.execute { readLoop(port) }
        } catch (exception: SecurityException) {
            updateState(
                ByteStreamConnectionPhase.ERROR,
                "USB security error: ${exception.message}",
            )
        } finally {
            opening.set(false)
        }
    }

    private fun readLoop(port: UsbSerialPort) {
        val buffer = ByteArray(512)
        while (open.get() && !closed.get() && serialPort === port) {
            try {
                val count = port.read(buffer, READ_TIMEOUT_MS)
                if (count > 0 && open.get() && !closed.get() && serialPort === port) {
                    listener?.onBytesReceived(buffer.copyOf(count))
                }
            } catch (exception: IOException) {
                if (open.get() && serialPort === port) {
                    closeDevice(
                        ByteStreamConnectionPhase.ERROR,
                        "USB serial read failed: ${exception.message}",
                    )
                }
                return
            }
        }
    }

    private fun closeDevice(phase: ByteStreamConnectionPhase, detail: String) {
        synchronized(deviceLock) {
            open.set(false)
            val port = serialPort
            serialPort = null
            if (port != null) {
                try {
                    port.close()
                } catch (_: IOException) {
                    // Closing an already-detached USB port is best effort.
                }
            }
            deviceConnection?.close()
            deviceConnection = null
        }
        updateState(phase, detail)
    }

    private fun updateState(phase: ByteStreamConnectionPhase, detail: String) {
        listener?.onConnectionStateChanged(
            ByteStreamConnectionState(
                kind = kind,
                phase = phase,
                detail = detail,
            ),
        )
    }

    private fun getUsbDevice(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

    companion object {
        private const val USB_PERMISSION_ACTION =
            "org.emergencyham.androidgateway.action.USB_SERIAL_PERMISSION"
        private const val USB_PERMISSION_REQUEST_CODE = 81
        private const val IO_TIMEOUT_MS = 2_000
        private const val READ_TIMEOUT_MS = 500
    }
}
