package com.tpmsdroid.app.model

enum class ReceiverType(val label: String) {
    BLUETOOTH("Bluetooth"),
    USB("USB"),
    DEMO("Demo"),
}

data class ReceiverDevice(
    val id: String,
    val name: String,
    val type: ReceiverType,
    val detail: String,
    val rssi: Int? = null,
)

data class SensorReading(
    val id: String,
    val rssi: Int? = null,
    val freqMhz: Double? = null,
    val protocol: String? = null,
    val wheel: String? = null,
    val pressureKpa: Double? = null,
    val tempC: Double? = null,
    val batteryOk: Boolean? = null,
)

data class ReceiverHealth(
    val cc1101Ready: Boolean,
    val queueDrops: Long,
    val bleNotifyFailures: Long,
    val decodeRows: Long,
    val decodeFrames: Long,
)

data class SensorInfo(
    val id: String,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val reads: Int,
    val rssi: Int?,
    val bestRssi: Int?,
    val freqMhz: Double?,
    val protocol: String?,
    val wheel: String?,
    val pressureKpa: Double?,
    val tempC: Double?,
    val batteryOk: Boolean?,
)

sealed interface LinkState {
    data object Disconnected : LinkState
    data class Connecting(val device: ReceiverDevice) : LinkState
    data class Connected(val device: ReceiverDevice, val isScanning: Boolean) : LinkState
}

data class DiscoveryState(
    val type: ReceiverType,
    val devices: List<ReceiverDevice> = emptyList(),
    val isScanning: Boolean = true,
    val error: String? = null,
)

data class TpmsUiState(
    val link: LinkState = LinkState.Disconnected,
    val selectedType: ReceiverType = ReceiverType.BLUETOOTH,
    val discovery: DiscoveryState? = null,
    val sensors: List<SensorInfo> = emptyList(),
    val totalFrames: Int = 0,
    val receiverHealth: ReceiverHealth? = null,
    val errorMessage: String? = null,
)
