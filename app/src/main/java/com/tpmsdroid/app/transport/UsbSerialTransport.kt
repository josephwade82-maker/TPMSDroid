package com.tpmsdroid.app.transport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import com.tpmsdroid.app.model.ReceiverDevice
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.protocol.LineFramer
import java.util.Locale
import java.util.concurrent.Executors

/**
 * USB serial transport for ESP32 boards with a USB-UART bridge or native USB CDC.
 * Port settings: 115200 baud, 8N1.
 */
class UsbSerialTransport(context: Context) : ReceiverTransport {
    override var onLine: ((String) -> Unit)? = null
    override var onDisconnected: ((String?) -> Unit)? = null

    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val framer = LineFramer()
    private val framerLock = Any()
    private val writeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tpms-usb-write").apply { isDaemon = true }
    }

    private var port: UsbSerialPort? = null
    private var connection: UsbDeviceConnection? = null
    private var ioManager: SerialInputOutputManager? = null
    private var ioThread: Thread? = null
    private var activeDeviceId: Int? = null
    private var openNotified = false

    private var pendingDriver: UsbSerialDriver? = null
    private var onReadyCb: (() -> Unit)? = null
    private var onErrorCb: ((String) -> Unit)? = null
    private var receiversRegistered = false

    private val permissionAction = "${appContext.packageName}.USB_PERMISSION"

    private val ioListener = object : SerialInputOutputManager.Listener {
        override fun onNewData(data: ByteArray) {
            val lines = synchronized(framerLock) { framer.append(data) }
            for (line in lines) onLine?.invoke(line)
        }

        override fun onRunError(e: Exception) {
            val failedPort = port
            mainHandler.post {
                if (failedPort != null && port === failedPort && openNotified) {
                    closePort()
                    unregisterReceivers()
                    onDisconnected?.invoke("USB receiver connection was lost.")
                }
            }
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> handlePermissionResult(intent)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> handleDetached(intent)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Discovery
    // ---------------------------------------------------------------------------------------------

    override fun startDiscovery(
        onDevice: (ReceiverDevice) -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val drivers = try {
            UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        } catch (_: Exception) {
            emptyList()
        }

        if (drivers.isEmpty()) {
            onError("No USB receiver found. Connect the ESP32 by USB, then try again.")
            return
        }

        drivers.forEach { onDevice(it.toReceiverDevice()) }
        onFinished()
    }

    override fun stopDiscovery() = Unit

    private fun UsbSerialDriver.toReceiverDevice(): ReceiverDevice {
        val usbDevice = this.device
        val hexIds = String.format(Locale.US, "%04X:%04X", usbDevice.vendorId, usbDevice.productId)
        val productName = usbDevice.productName?.trim().orEmpty()
        return ReceiverDevice(
            id = "usb-${usbDevice.deviceId}",
            name = productName.ifEmpty { "USB serial receiver" },
            type = ReceiverType.USB,
            detail = "VID:PID $hexIds  ·  115200 8N1",
            rssi = null,
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Connection
    // ---------------------------------------------------------------------------------------------

    override fun connect(
        device: ReceiverDevice,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        closeActiveLink()
        ensureReceiversRegistered()

        val driver = try {
            UsbSerialProber.getDefaultProber()
                .findAllDrivers(usbManager)
                .firstOrNull { "usb-${it.device.deviceId}" == device.id }
        } catch (_: Exception) {
            null
        }

        if (driver == null) {
            unregisterReceivers()
            onError("This USB receiver is no longer attached.")
            return
        }

        pendingDriver = driver
        onReadyCb = onReady
        onErrorCb = onError

        val usbDevice = driver.device
        if (usbManager.hasPermission(usbDevice)) {
            openDriver(driver)
            return
        }

        try {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val permissionIntent = Intent(permissionAction).setPackage(appContext.packageName)
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                usbDevice.deviceId,
                permissionIntent,
                flags,
            )
            usbManager.requestPermission(usbDevice, pendingIntent)
        } catch (_: Exception) {
            failConnect("Could not request USB access. Reconnect the receiver and try again.")
        }
    }

    override fun disconnect() {
        pendingDriver = null
        onReadyCb = null
        onErrorCb = null
        closePort()
        unregisterReceivers()
    }

    private fun closeActiveLink() {
        pendingDriver = null
        onReadyCb = null
        onErrorCb = null
        closePort()
    }

    private fun openDriver(driver: UsbSerialDriver) {
        val usbDevice = driver.device
        val usbConnection = try {
            usbManager.openDevice(usbDevice)
        } catch (_: SecurityException) {
            null
        }
        if (usbConnection == null) {
            failConnect("Could not open the USB receiver. Reconnect it and try again.")
            return
        }

        val serialPort = driver.ports.firstOrNull()
        if (serialPort == null) {
            runCatching { usbConnection.close() }
            failConnect("This USB device has no serial port.")
            return
        }

        try {
            serialPort.open(usbConnection)
            try {
                serialPort.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            } catch (_: Exception) {
                // Some CDC implementations do not expose line coding changes.
            }
            try {
                serialPort.setDTR(true)
            } catch (_: Exception) {
                // Optional control line.
            }
            try {
                serialPort.setRTS(true)
            } catch (_: Exception) {
                // Optional control line.
            }
        } catch (_: Exception) {
            runCatching { serialPort.close() }
            runCatching { usbConnection.close() }
            failConnect("Could not open the USB serial port. Close other serial apps and try again.")
            return
        }

        synchronized(framerLock) { framer.reset() }
        connection = usbConnection
        port = serialPort
        activeDeviceId = usbDevice.deviceId
        pendingDriver = null

        val manager = SerialInputOutputManager(serialPort, ioListener)
        ioManager = manager
        ioThread = Thread(manager, "tpms-usb-io").apply { start() }
        openNotified = true

        val ready = onReadyCb
        onReadyCb = null
        onErrorCb = null
        ready?.invoke()
    }

    /** Expected connection loss: close the port and tell the controller. */
    private fun failConnect(message: String) {
        val callback = onErrorCb
        closeActiveLink()
        unregisterReceivers()
        callback?.invoke(message)
    }

    private fun handlePermissionResult(intent: Intent) {
        val target = pendingDriver ?: return
        val usbDevice = intent.usbDevice()
        if (usbDevice == null) {
            failConnect("USB permission response was incomplete. Try again.")
            return
        }
        if (usbDevice.deviceId != target.device.deviceId) return

        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
        if (granted) {
            openDriver(target)
        } else {
            failConnect("USB permission was denied. Allow access to the receiver and try again.")
        }
    }

    private fun handleDetached(intent: Intent) {
        val usbDevice = intent.usbDevice() ?: return
        if (usbDevice.deviceId == pendingDriver?.device?.deviceId) {
            failConnect("USB receiver was unplugged.")
        } else if (usbDevice.deviceId == activeDeviceId) {
            closePort()
            unregisterReceivers()
            onDisconnected?.invoke("USB receiver was unplugged.")
        }
    }

    private fun closePort() {
        openNotified = false
        val manager = ioManager
        val currentPort = port
        val currentConnection = connection
        val currentThread = ioThread

        ioManager = null
        port = null
        connection = null
        ioThread = null
        activeDeviceId = null

        manager?.let { runCatching { it.stop() } }
        currentPort?.let { runCatching { it.close() } }
        currentConnection?.let { runCatching { it.close() } }
        currentThread?.interrupt()
        synchronized(framerLock) { framer.reset() }
    }

    // ---------------------------------------------------------------------------------------------
    // Commands
    // ---------------------------------------------------------------------------------------------

    override fun send(line: String) {
        val currentPort = port ?: return
        val payload = line.toByteArray(Charsets.UTF_8)
        writeExecutor.execute {
            try {
                currentPort.write(payload, WRITE_TIMEOUT_MS)
            } catch (_: Exception) {
                // The read thread reports a lost link. A single failed write is not fatal.
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Receivers and helpers
    // ---------------------------------------------------------------------------------------------

    private fun ensureReceiversRegistered() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            appContext,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiversRegistered = true
    }

    private fun unregisterReceivers() {
        if (!receiversRegistered) return
        receiversRegistered = false
        runCatching { appContext.unregisterReceiver(usbReceiver) }
    }

    private fun Intent.usbDevice(): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    companion object {
        private const val WRITE_TIMEOUT_MS = 1000
    }
}
