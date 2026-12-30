package com.tpmsdroid.app.transport

import com.tpmsdroid.app.model.ReceiverDevice

interface ReceiverTransport {
    var onLine: ((String) -> Unit)?
    var onDisconnected: ((String?) -> Unit)?

    fun startDiscovery(
        onDevice: (ReceiverDevice) -> Unit,
        onFinished: () -> Unit,
        onError: (String) -> Unit,
    )

    fun stopDiscovery()

    fun connect(
        device: ReceiverDevice,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    )

    fun disconnect()

    fun send(line: String)
}
