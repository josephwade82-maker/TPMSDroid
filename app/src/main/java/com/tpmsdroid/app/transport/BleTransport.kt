package com.tpmsdroid.app.transport

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.tpmsdroid.app.model.ReceiverDevice
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.protocol.LineFramer
import java.util.UUID

/**
 * Bluetooth LE transport using the Nordic UART Service.
 * All GATT state changes run on the main thread.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class BleTransport(context: Context) : ReceiverTransport {
    override var onLine: ((String) -> Unit)? = null
    override var onDisconnected: ((String?) -> Unit)? = null

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val framer = LineFramer()
    private val framerLock = Any()

    private var scanCallback: ScanCallback? = null
    private var finishDiscoveryCb: (() -> Unit)? = null
    private var discoveryTimeout: Runnable? = null
    private val foundDevices = LinkedHashMap<String, ReceiverDevice>()

    private var gatt: BluetoothGatt? = null
    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    private var onReadyCb: (() -> Unit)? = null
    private var onErrorCb: ((String) -> Unit)? = null
    private var notifyDisconnect = false
    private var connectTimeout: Runnable? = null

    private val writeLock = Any()
    private val writeQueue = ArrayDeque<ByteArray>()
    private var writeInFlight = false

    private val adapter: BluetoothAdapter?
        get() = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    // ---------------------------------------------------------------------------------------------
    // Discovery
    // ---------------------------------------------------------------------------------------------

    override fun startDiscovery(
        onDevice: (ReceiverDevice) -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    ) {
        stopScanInternal()

        val btAdapter = adapter
        if (btAdapter == null) {
            onError("This phone has no Bluetooth adapter.")
            return
        }
        if (!btAdapter.isEnabled) {
            onError("Bluetooth is off. Turn it on, then try again.")
            return
        }
        if (!hasPermissions()) {
            onError("Bluetooth permission is missing. Allow it and try again.")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !isLocationEnabled()) {
            onError("Turn on Location to scan for Bluetooth receivers on this Android version.")
            return
        }

        val bleScanner = btAdapter.bluetoothLeScanner
        if (bleScanner == null) {
            onError("Bluetooth LE scanning is not available on this phone.")
            return
        }

        foundDevices.clear()
        finishDiscoveryCb = onFinished

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result, onDevice)
            }

            override fun onScanFailed(errorCode: Int) {
                mainHandler.post {
                    if (scanCallback === this) {
                        stopScanInternal()
                        onError("Bluetooth scan failed (code $errorCode). Try again.")
                    }
                }
            }
        }
        scanCallback = callback

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            bleScanner.startScan(null, settings, callback)
        } catch (_: SecurityException) {
            scanCallback = null
            finishDiscoveryCb = null
            onError("Bluetooth permission is missing. Allow it and try again.")
            return
        } catch (_: RuntimeException) {
            scanCallback = null
            finishDiscoveryCb = null
            onError("Could not start the Bluetooth scan. Check that Bluetooth is on.")
            return
        }

        val timeout = Runnable {
            if (scanCallback != null) {
                val finished = finishDiscoveryCb
                stopScanInternal()
                finished?.invoke()
            }
        }
        discoveryTimeout = timeout
        mainHandler.postDelayed(timeout, DISCOVERY_DURATION_MS)
    }

    override fun stopDiscovery() {
        stopScanInternal()
    }

    private fun stopScanInternal() {
        discoveryTimeout?.let { mainHandler.removeCallbacks(it) }
        discoveryTimeout = null
        finishDiscoveryCb = null

        val callback = scanCallback ?: return
        scanCallback = null
        try {
            adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: Exception) {
            // Bluetooth may have been turned off or permission revoked.
        }
    }

    private fun handleScanResult(result: ScanResult, onDevice: (ReceiverDevice) -> Unit) {
        val device = result.device ?: return
        val record = result.scanRecord

        val advertisedName = record?.deviceName?.trim().orEmpty()
        val name = if (advertisedName.isNotEmpty()) {
            advertisedName
        } else {
            try {
                device.name?.trim().orEmpty()
            } catch (_: SecurityException) {
                ""
            }
        }

        val advertisesNus = record?.serviceUuids?.any { it.uuid == NUS_SERVICE_UUID } == true ||
            record?.serviceData?.keys?.any { it == NUS_SERVICE_UUID } == true
        if (!advertisesNus && !name.contains("TPMS", ignoreCase = true)) return

        val address = try {
            device.address
        } catch (_: SecurityException) {
            return
        }

        val displayName = name.ifEmpty { if (advertisesNus) "TPMS UART receiver" else "TPMS receiver" }
        val detail = buildString {
            append(address)
            if (advertisesNus) append("  ·  UART ready")
        }

        val found = ReceiverDevice(
            id = address,
            name = displayName,
            type = ReceiverType.BLUETOOTH,
            detail = detail,
            rssi = result.rssi,
        )
        foundDevices[address] = found
        onDevice(found)
    }

    // ---------------------------------------------------------------------------------------------
    // Connection
    // ---------------------------------------------------------------------------------------------

    override fun connect(
        device: ReceiverDevice,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        disconnectInternal()

        if (!hasPermissions()) {
            onError("Bluetooth permission is missing. Allow it and try again.")
            return
        }

        val btAdapter = adapter
        if (btAdapter == null) {
            onError("This phone has no Bluetooth adapter.")
            return
        }
        if (!btAdapter.isEnabled) {
            onError("Bluetooth is off. Turn it on, then try again.")
            return
        }

        val remoteDevice = try {
            btAdapter.getRemoteDevice(device.id)
        } catch (_: IllegalArgumentException) {
            onError("The receiver address is not valid.")
            return
        } catch (_: SecurityException) {
            onError("Bluetooth permission is missing. Allow it and try again.")
            return
        }

        onReadyCb = onReady
        onErrorCb = onError
        notifyDisconnect = false
        synchronized(framerLock) { framer.reset() }

        val callback = gattCallback
        val newGatt = try {
            remoteDevice.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (_: SecurityException) {
            clearConnectCallbacks()
            onError("Bluetooth permission is missing. Allow it and try again.")
            return
        }

        if (newGatt == null) {
            clearConnectCallbacks()
            onError("Could not start the Bluetooth connection.")
            return
        }

        gatt = newGatt
        val timeout = Runnable {
            if (gatt === newGatt && onReadyCb != null) {
                failLink("Connection timed out. Keep the receiver nearby and try again.")
            }
        }
        connectTimeout = timeout
        mainHandler.postDelayed(timeout, CONNECT_TIMEOUT_MS)
    }

    override fun disconnect() {
        stopScanInternal()
        disconnectInternal()
    }

    private fun disconnectInternal() {
        clearConnectTimeout()

        val oldGatt = gatt
        gatt = null
        rxCharacteristic = null
        onReadyCb = null
        onErrorCb = null
        notifyDisconnect = false

        synchronized(writeLock) {
            writeQueue.clear()
            writeInFlight = false
        }

        if (oldGatt != null) {
            try {
                oldGatt.disconnect()
            } catch (_: Exception) {
                // Ignore a stale GATT handle.
            }
            try {
                oldGatt.close()
            } catch (_: Exception) {
                // Ignore a stale GATT handle.
            }
        }
        synchronized(framerLock) { framer.reset() }
    }

    private fun clearConnectCallbacks() {
        onReadyCb = null
        onErrorCb = null
        notifyDisconnect = false
    }

    private fun clearConnectTimeout() {
        connectTimeout?.let { mainHandler.removeCallbacks(it) }
        connectTimeout = null
    }

    /** Fails an in-flight link, or reports an unexpected drop on a live link. */
    private fun failLink(message: String) {
        val errorCb = onErrorCb
        val wasLive = notifyDisconnect
        disconnectInternal()
        if (errorCb != null) {
            errorCb.invoke(message)
        } else if (wasLive) {
            onDisconnected?.invoke(message)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            mainHandler.post {
                if (g !== gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failLink("Bluetooth connection failed (code $status).")
                    return@post
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        val started = try {
                            g.discoverServices()
                        } catch (_: SecurityException) {
                            false
                        }
                        if (!started) failLink("Could not read the receiver services.")
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        failLink(
                            if (notifyDisconnect) {
                                "The receiver disconnected."
                            } else {
                                "The receiver disconnected before the link was ready."
                            }
                        )
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            mainHandler.post {
                if (g !== gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failLink("Could not read the receiver services (code $status).")
                    return@post
                }

                val service = g.getService(NUS_SERVICE_UUID)
                val tx = service?.getCharacteristic(NUS_TX_UUID)
                val rx = service?.getCharacteristic(NUS_RX_UUID)
                if (tx == null || rx == null) {
                    failLink("This device is not a TPMS receiver. The required UART service is missing.")
                    return@post
                }

                val subscribed = try {
                    g.setCharacteristicNotification(tx, true)
                } catch (_: SecurityException) {
                    false
                }
                if (!subscribed) {
                    failLink("Could not subscribe to receiver data.")
                    return@post
                }

                val cccd = tx.getDescriptor(CCCD_UUID)
                if (cccd == null) {
                    failLink("The receiver data channel is incomplete.")
                    return@post
                }

                val writeStarted = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                            BluetoothStatusCodes.SUCCESS
                    } else {
                        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        g.writeDescriptor(cccd)
                    }
                } catch (_: SecurityException) {
                    false
                }

                if (!writeStarted) {
                    failLink("Could not enable receiver notifications.")
                    return@post
                }

                rxCharacteristic = rx
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            mainHandler.post {
                if (g !== gatt || descriptor.uuid != CCCD_UUID) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    failLink("Could not enable receiver notifications (code $status).")
                    return@post
                }

                val ready = onReadyCb
                if (ready == null) {
                    failLink("Bluetooth link closed before it was ready.")
                    return@post
                }

                clearConnectTimeout()
                onReadyCb = null
                onErrorCb = null
                notifyDisconnect = true
                ready.invoke()
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (g === gatt && characteristic.uuid == NUS_TX_UUID) deliver(value)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (g !== gatt || characteristic.uuid != NUS_TX_UUID) return
            val value = characteristic.value ?: return
            deliver(value)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            mainHandler.post {
                synchronized(writeLock) {
                    if (g !== gatt) return@synchronized
                    writeInFlight = false
                    drainWritesLocked()
                }
            }
        }
    }

    private fun deliver(value: ByteArray) {
        val lines = synchronized(framerLock) { framer.append(value) }
        for (line in lines) onLine?.invoke(line)
    }

    // ---------------------------------------------------------------------------------------------
    // Commands
    // ---------------------------------------------------------------------------------------------

    override fun send(line: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            enqueueWrite(line)
        } else {
            mainHandler.post { enqueueWrite(line) }
        }
    }

    private fun enqueueWrite(line: String) {
        synchronized(writeLock) {
            if (writeQueue.size >= 16) writeQueue.removeFirst()
            writeQueue.addLast(line.toByteArray(Charsets.UTF_8))
            drainWritesLocked()
        }
    }

    private fun drainWritesLocked() {
        if (writeInFlight) return
        val currentGatt = gatt ?: return
        val rx = rxCharacteristic ?: return
        val payload = writeQueue.removeFirstOrNull() ?: return

        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                currentGatt.writeCharacteristic(
                    rx,
                    payload,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                rx.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                rx.value = payload
                currentGatt.writeCharacteristic(rx)
            }
        } catch (_: SecurityException) {
            false
        }

        if (started) {
            writeInFlight = true
        } else {
            writeQueue.clear()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Permissions and helpers
    // ---------------------------------------------------------------------------------------------

    private fun hasPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun isLocationEnabled(): Boolean {
        val locationManager =
            appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            locationManager.isLocationEnabled
        } else {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    companion object {
        private const val DISCOVERY_DURATION_MS = 12_000L
        private const val CONNECT_TIMEOUT_MS = 15_000L

        val NUS_SERVICE_UUID: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
        val NUS_RX_UUID: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
        val NUS_TX_UUID: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
