package com.tpmsdroid.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tpmsdroid.app.model.DiscoveryState
import com.tpmsdroid.app.model.LinkState
import com.tpmsdroid.app.model.ReceiverDevice
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.model.SensorInfo
import com.tpmsdroid.app.model.TpmsUiState
import com.tpmsdroid.app.protocol.TpmsProtocol
import com.tpmsdroid.app.transport.BleTransport
import com.tpmsdroid.app.transport.ReceiverTransport
import com.tpmsdroid.app.transport.UsbSerialTransport
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

class TpmsViewModel(
    application: Application,
    private val bleTransport: ReceiverTransport = BleTransport(application),
    private val usbTransport: ReceiverTransport = UsbSerialTransport(application),
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(TpmsUiState())
    val uiState: StateFlow<TpmsUiState> = _uiState.asStateFlow()

    private var activeTransport: ReceiverTransport? = null
    private var discoveryToken = 0
    private var demoJob: Job? = null

    // ---------------------------------------------------------------------------------------------
    // Receiver discovery
    // ---------------------------------------------------------------------------------------------

    fun selectTransport(type: ReceiverType) {
        if (type == ReceiverType.DEMO) return
        if (_uiState.value.link !is LinkState.Disconnected) return
        _uiState.update { it.copy(selectedType = type) }
    }

    fun findReceivers(type: ReceiverType) {
        if (type == ReceiverType.DEMO) return
        cancelDiscoveryInternal()

        _uiState.update {
            it.copy(
                selectedType = type,
                discovery = DiscoveryState(type = type),
                errorMessage = null,
            )
        }
        val token = ++discoveryToken
        val transport = transportFor(type)
        wireCallbacks(transport)

        transport.startDiscovery(
            onDevice = { device ->
                if (discoveryToken == token) {
                    _uiState.update { state ->
                        val discovery = state.discovery ?: return@update state
                        if (discovery.type != type) return@update state
                        val exists = discovery.devices.any { it.id == device.id }
                        val devices = if (exists) {
                            discovery.devices.map { if (it.id == device.id) device else it }
                        } else {
                            discovery.devices + device
                        }
                        state.copy(discovery = discovery.copy(devices = devices, error = null))
                    }
                }
            },
            onFinished = {
                if (discoveryToken == token) {
                    _uiState.update { state ->
                        val discovery = state.discovery ?: return@update state
                        state.copy(discovery = discovery.copy(isScanning = false))
                    }
                }
            },
            onError = { message ->
                if (discoveryToken == token) {
                    _uiState.update { state ->
                        val discovery = state.discovery ?: return@update state
                        state.copy(discovery = discovery.copy(isScanning = false, error = message))
                    }
                }
            },
        )
    }

    fun cancelDiscovery() {
        cancelDiscoveryInternal()
    }

    private fun cancelDiscoveryInternal() {
        discoveryToken++
        bleTransport.stopDiscovery()
        usbTransport.stopDiscovery()
        _uiState.update { state ->
            if (state.discovery == null) state else state.copy(discovery = null)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Link handling
    // ---------------------------------------------------------------------------------------------

    fun connectTo(device: ReceiverDevice) {
        if (device.type == ReceiverType.DEMO) return
        if (_uiState.value.link !is LinkState.Disconnected) return

        discoveryToken++
        bleTransport.stopDiscovery()
        usbTransport.stopDiscovery()

        _uiState.update {
            it.copy(
                discovery = null,
                errorMessage = null,
                link = LinkState.Connecting(device),
            )
        }

        val transport = transportFor(device.type)
        activeTransport = transport
        wireCallbacks(transport)
        transport.connect(
            device = device,
            onReady = {
                if (activeTransport === transport) onLinkReady(device, transport)
            },
            onError = { message ->
                if (activeTransport === transport) onLinkFailed(transport, message)
            },
        )
    }

    private fun wireCallbacks(transport: ReceiverTransport) {
        transport.onLine = { line -> handleLine(line) }
        transport.onDisconnected = { reason -> handleTransportLost(transport, reason) }
    }

    private fun onLinkReady(device: ReceiverDevice, transport: ReceiverTransport) {
        if (activeTransport !== transport) return
        val link = _uiState.value.link
        if (link !is LinkState.Connecting || link.device.id != device.id) return

        _uiState.update {
            it.copy(
                link = LinkState.Connected(device, isScanning = true),
                sensors = emptyList(),
                totalFrames = 0,
                receiverHealth = null,
                errorMessage = null,
            )
        }
        transport.send(TpmsProtocol.startScanCommand())
    }

    private fun onLinkFailed(transport: ReceiverTransport, message: String) {
        if (activeTransport !== transport) return
        activeTransport = null
        transport.onLine = null
        transport.onDisconnected = null
        _uiState.update {
            it.copy(link = LinkState.Disconnected, receiverHealth = null, errorMessage = message)
        }
    }

    private fun handleTransportLost(transport: ReceiverTransport, reason: String?) {
        if (activeTransport !== transport) return
        activeTransport = null
        transport.onLine = null
        transport.onDisconnected = null
        val fallback = if (_uiState.value.link is LinkState.Connected) {
            "The receiver disconnected."
        } else {
            "Could not connect to the receiver."
        }
        _uiState.update {
            it.copy(
                link = LinkState.Disconnected,
                receiverHealth = null,
                errorMessage = reason ?: fallback,
            )
        }
    }

    fun disconnect() {
        cancelDiscoveryInternal()
        stopActiveLink()
        _uiState.update {
            it.copy(link = LinkState.Disconnected, receiverHealth = null, errorMessage = null)
        }
    }

    private fun stopActiveLink() {
        demoJob?.cancel()
        demoJob = null

        val transport = activeTransport
        activeTransport = null
        if (transport != null) {
            transport.onLine = null
            transport.onDisconnected = null
        }
        bleTransport.disconnect()
        usbTransport.disconnect()
    }

    // ---------------------------------------------------------------------------------------------
    // Scan control
    // ---------------------------------------------------------------------------------------------

    fun toggleScan() {
        val link = _uiState.value.link as? LinkState.Connected ?: return
        val nextScanning = !link.isScanning

        if (link.device.type == ReceiverType.DEMO) {
            _uiState.update { state ->
                val current = state.link as? LinkState.Connected ?: return@update state
                if (current.device.type != ReceiverType.DEMO) return@update state
                state.copy(link = current.copy(isScanning = nextScanning))
            }
        } else {
            val transport = activeTransport ?: return
            transport.send(
                if (nextScanning) TpmsProtocol.startScanCommand() else TpmsProtocol.stopScanCommand()
            )
            _uiState.update { state ->
                val current = state.link as? LinkState.Connected ?: return@update state
                state.copy(link = current.copy(isScanning = nextScanning))
            }
        }
    }

    fun clearSensors() {
        _uiState.update { it.copy(sensors = emptyList(), totalFrames = 0) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    // ---------------------------------------------------------------------------------------------
    // Demo stream
    // ---------------------------------------------------------------------------------------------

    fun startDemo() {
        cancelDiscoveryInternal()
        stopActiveLink()
        demoJob?.cancel()

        val entries = createDemoSensors()
        _uiState.update {
            it.copy(
                link = LinkState.Connected(DEMO_DEVICE, isScanning = true),
                sensors = emptyList(),
                totalFrames = 0,
                receiverHealth = null,
                discovery = null,
                errorMessage = null,
            )
        }

        demoJob = viewModelScope.launch {
            entries.forEachIndexed { index, (id, protocol) ->
                delay(if (index == 0) 300L else 600L)
                if (isDemoScanning()) emitDemoReading(id, protocol)
            }

            while (isActive) {
                delay(Random.nextLong(900L, 1600L))
                if (!isDemoScanning()) continue
                val (id, protocol) = entries[Random.nextInt(entries.size)]
                emitDemoReading(id, protocol)
            }
        }
    }

    private fun createDemoSensors(): List<Pair<String, String>> {
        val protocols = listOf("Schrader", "Continental", "Generic FSK", "Toyota")
        val usedIds = mutableSetOf<String>()

        return protocols.map { protocol ->
            var id: String
            do {
                id = (1..4).joinToString("") { "%02X".format(Random.nextInt(256)) }
            } while (!usedIds.add(id))
            id to protocol
        }
    }

    private fun isDemoScanning(): Boolean {
        val link = _uiState.value.link as? LinkState.Connected ?: return false
        return link.device.type == ReceiverType.DEMO && link.isScanning
    }

    private fun emitDemoReading(id: String, protocol: String) {
        val rssi = -46 - Random.nextInt(30)
        handleLine(
            """{"type":"sensor","id":"$id","protocol":"$protocol","rssi":$rssi,"freqMhz":315.0}"""
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Sensor aggregation
    // ---------------------------------------------------------------------------------------------

    private fun handleLine(line: String) {
        val health = TpmsProtocol.parseStatusLine(line)
        if (health != null) {
            val link = _uiState.value.link
            if (link is LinkState.Connected && link.device.type != ReceiverType.DEMO) {
                _uiState.update { it.copy(receiverHealth = health) }
            }
            return
        }
        val reading = TpmsProtocol.parseSensorLine(line) ?: return
        val now = System.currentTimeMillis()

        _uiState.update { state ->
            val existing = state.sensors.firstOrNull { it.id == reading.id }
            val updated = if (existing == null) {
                SensorInfo(
                    id = reading.id,
                    firstSeenAt = now,
                    lastSeenAt = now,
                    reads = 1,
                    rssi = reading.rssi,
                    bestRssi = reading.rssi,
                    freqMhz = reading.freqMhz,
                    protocol = reading.protocol,
                    wheel = reading.wheel,
                    pressureKpa = reading.pressureKpa,
                    tempC = reading.tempC,
                    batteryOk = reading.batteryOk,
                )
            } else {
                existing.copy(
                    lastSeenAt = now,
                    reads = existing.reads + 1,
                    rssi = reading.rssi ?: existing.rssi,
                    bestRssi = maxOfNullable(existing.bestRssi, reading.rssi),
                    freqMhz = reading.freqMhz ?: existing.freqMhz,
                    protocol = reading.protocol ?: existing.protocol,
                    wheel = reading.wheel ?: existing.wheel,
                    pressureKpa = reading.pressureKpa ?: existing.pressureKpa,
                    tempC = reading.tempC ?: existing.tempC,
                    batteryOk = reading.batteryOk ?: existing.batteryOk,
                )
            }

            val sensors = if (existing == null) {
                state.sensors + updated
            } else {
                state.sensors.map { if (it.id == updated.id) updated else it }
            }
            state.copy(sensors = sensors, totalFrames = state.totalFrames + 1)
        }
    }

    private fun maxOfNullable(first: Int?, second: Int?): Int? {
        return when {
            first == null -> second
            second == null -> first
            else -> maxOf(first, second)
        }
    }

    private fun transportFor(type: ReceiverType): ReceiverTransport {
        return when (type) {
            ReceiverType.USB -> usbTransport
            ReceiverType.BLUETOOTH -> bleTransport
            ReceiverType.DEMO -> throw IllegalArgumentException("Demo is not a hardware transport")
        }
    }

    override fun onCleared() {
        demoJob?.cancel()
        bleTransport.disconnect()
        usbTransport.disconnect()
        super.onCleared()
    }

    companion object {
        private val DEMO_DEVICE = ReceiverDevice(
            id = "demo",
            name = "TPMS-SDR Demo",
            type = ReceiverType.DEMO,
            detail = "Simulated 315 MHz feed",
        )
    }
}
