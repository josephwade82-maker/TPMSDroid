package com.tpmsdroid.app

import android.app.Application
import com.tpmsdroid.app.model.LinkState
import com.tpmsdroid.app.model.ReceiverDevice
import com.tpmsdroid.app.model.ReceiverHealth
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.protocol.TpmsProtocol
import com.tpmsdroid.app.transport.ReceiverTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TpmsViewModelTest {
    private val usbDevice = ReceiverDevice(
        id = "usb-receiver-1",
        name = "TPMS receiver",
        type = ReceiverType.USB,
        detail = "USB serial",
    )

    @Test
    fun statusLineUpdatesReceiverHealth() {
        val (viewModel, transport) = connectedViewModel()

        transport.emitLine(READY_STATUS)
        assertEquals(ReceiverHealth(true, 0, 0, 15, 12), viewModel.uiState.value.receiverHealth)

        transport.emitLine(BUSY_STATUS)
        assertEquals(
            ReceiverHealth(false, 3, 7, 123456, 4294967295),
            viewModel.uiState.value.receiverHealth,
        )

        // Invalid status lines do not replace the last good health.
        transport.emitLine("""{"type":"status","cc1101Ready":false}""")
        assertEquals(
            ReceiverHealth(false, 3, 7, 123456, 4294967295),
            viewModel.uiState.value.receiverHealth,
        )
        assertTrue(viewModel.uiState.value.sensors.isEmpty())
        assertEquals(0, viewModel.uiState.value.totalFrames)
    }

    @Test
    fun statusLineIsIgnoredUntilLinkIsConnected() {
        val transport = FakeTransport()
        val viewModel = createViewModel(transport)

        viewModel.connectTo(usbDevice)
        transport.emitLine(READY_STATUS)
        assertNull(viewModel.uiState.value.receiverHealth)

        transport.completeConnect()
        transport.emitLine(READY_STATUS)
        assertEquals(ReceiverHealth(true, 0, 0, 15, 12), viewModel.uiState.value.receiverHealth)
    }

    @Test
    fun disconnectClearsReceiverHealth() {
        val (viewModel, transport) = connectedViewModel()
        transport.emitLine(READY_STATUS)
        assertNotNull(viewModel.uiState.value.receiverHealth)

        viewModel.disconnect()

        assertNull(viewModel.uiState.value.receiverHealth)
        assertEquals(LinkState.Disconnected, viewModel.uiState.value.link)
        assertEquals(1, transport.disconnectCalls)
        assertNull(transport.onLine)
        assertNull(transport.onDisconnected)
    }

    @Test
    fun linkLossClearsReceiverHealth() {
        val (viewModel, transport) = connectedViewModel()
        transport.emitLine(READY_STATUS)
        assertNotNull(viewModel.uiState.value.receiverHealth)

        transport.loseLink("USB receiver connection was lost.")

        assertNull(viewModel.uiState.value.receiverHealth)
        assertEquals(LinkState.Disconnected, viewModel.uiState.value.link)
        assertEquals("USB receiver connection was lost.", viewModel.uiState.value.errorMessage)
        assertNull(transport.onLine)
        assertNull(transport.onDisconnected)
    }

    @Test
    fun linkLossWithoutReasonUsesFallbackMessage() {
        val (viewModel, transport) = connectedViewModel()
        transport.emitLine(READY_STATUS)

        transport.loseLink(null)

        assertNull(viewModel.uiState.value.receiverHealth)
        assertEquals(LinkState.Disconnected, viewModel.uiState.value.link)
        assertEquals("The receiver disconnected.", viewModel.uiState.value.errorMessage)
    }

    private fun createViewModel(usbTransport: FakeTransport): TpmsViewModel {
        return TpmsViewModel(
            application = Application(),
            bleTransport = FakeTransport(),
            usbTransport = usbTransport,
        )
    }

    private fun connectedViewModel(): Pair<TpmsViewModel, FakeTransport> {
        val transport = FakeTransport()
        val viewModel = createViewModel(transport)
        viewModel.connectTo(usbDevice)
        transport.completeConnect()
        assertEquals(LinkState.Connected(usbDevice, isScanning = true), viewModel.uiState.value.link)
        assertEquals(TpmsProtocol.startScanCommand(), transport.sent.last())
        return viewModel to transport
    }

    private class FakeTransport : ReceiverTransport {
        override var onLine: ((String) -> Unit)? = null
        override var onDisconnected: ((String?) -> Unit)? = null

        private var onReady: (() -> Unit)? = null
        val sent = mutableListOf<String>()
        var disconnectCalls = 0

        override fun startDiscovery(
            onDevice: (ReceiverDevice) -> Unit,
            onFinished: () -> Unit,
            onError: (String) -> Unit,
        ) = Unit

        override fun stopDiscovery() = Unit

        override fun connect(
            device: ReceiverDevice,
            onReady: () -> Unit,
            onError: (String) -> Unit,
        ) {
            this.onReady = onReady
        }

        override fun disconnect() {
            disconnectCalls++
        }

        override fun send(line: String) {
            sent += line
        }

        fun completeConnect() {
            onReady?.invoke()
        }

        fun emitLine(line: String) {
            onLine?.invoke(line)
        }

        fun loseLink(reason: String?) {
            onDisconnected?.invoke(reason)
        }
    }

    companion object {
        private const val READY_STATUS =
            """{"type":"status","cc1101Ready":true,"queueDrops":0,"bleNotifyFailures":0,"decodeRows":15,"decodeFrames":12}"""
        private const val BUSY_STATUS =
            """{"type":"status","cc1101Ready":false,"queueDrops":3,"bleNotifyFailures":7,"decodeRows":123456,"decodeFrames":4294967295}"""
    }
}
