package com.tpmsdroid.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tpmsdroid.app.model.LinkState
import com.tpmsdroid.app.model.ReceiverDevice
import com.tpmsdroid.app.model.ReceiverHealth
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.model.SensorInfo
import com.tpmsdroid.app.model.TpmsUiState
import com.tpmsdroid.app.ui.theme.Alert
import com.tpmsdroid.app.ui.theme.Card
import com.tpmsdroid.app.ui.theme.CardHigh
import com.tpmsdroid.app.ui.theme.Dim
import com.tpmsdroid.app.ui.theme.Ink
import com.tpmsdroid.app.ui.theme.Live
import com.tpmsdroid.app.ui.theme.Muted
import com.tpmsdroid.app.ui.theme.Paper
import com.tpmsdroid.app.ui.theme.Signal
import com.tpmsdroid.app.ui.theme.Stroke
import com.tpmsdroid.app.ui.theme.TpmsText

@Composable
fun ReceiverPanel(
    state: TpmsUiState,
    onSelectTransport: (ReceiverType) -> Unit,
    onFind: () -> Unit,
    onDemo: () -> Unit,
    onCancelConnect: () -> Unit,
    onToggleScan: () -> Unit,
    onDisconnect: () -> Unit,
    onDismissError: () -> Unit,
) {
    val link = state.link
    val error = state.errorMessage
    val badge = when (link) {
        LinkState.Disconnected -> {
            if (state.discovery != null) "SEARCHING" to Signal else "NOT LINKED" to Muted
        }

        is LinkState.Connecting -> "LINKING" to Signal
        is LinkState.Connected -> when {
            link.device.type == ReceiverType.DEMO && link.isScanning -> "DEMO · LIVE" to Signal
            link.device.type == ReceiverType.DEMO -> "DEMO · PAUSED" to Signal
            link.isScanning -> "LIVE" to Live
            else -> "PAUSED" to Signal
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = Card,
        border = BorderStroke(1.dp, Stroke.copy(alpha = 0.9f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("RECEIVER LINK", style = TpmsText.Overline, color = Muted)
                Spacer(Modifier.weight(1f))
                StatusBadge(text = badge.first, color = badge.second)
            }

            if (error != null) {
                Spacer(Modifier.height(12.dp))
                ErrorBanner(message = error, onDismiss = onDismissError)
            }

            when (link) {
                LinkState.Disconnected -> DisconnectedContent(
                    selectedType = state.selectedType,
                    isSearching = state.discovery != null,
                    onSelectTransport = onSelectTransport,
                    onFind = onFind,
                    onDemo = onDemo,
                )

                is LinkState.Connecting -> ConnectingContent(
                    device = link.device,
                    onCancel = onCancelConnect,
                )

                is LinkState.Connected -> ConnectedContent(
                    link = link,
                    sensors = state.sensors,
                    totalFrames = state.totalFrames,
                    receiverHealth = state.receiverHealth,
                    onToggleScan = onToggleScan,
                    onDisconnect = onDisconnect,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.DisconnectedContent(
    selectedType: ReceiverType,
    isSearching: Boolean,
    onSelectTransport: (ReceiverType) -> Unit,
    onFind: () -> Unit,
    onDemo: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        RadarGraphic(active = isSearching, blipCount = 0)
    }
    Spacer(Modifier.height(12.dp))
    Text("Link your ESP32 SDR.", style = TpmsText.DisplayMedium, color = Paper)
    Spacer(Modifier.height(6.dp))
    Text(
        text = "Start a scan to capture sensor IDs from 315 MHz TPMS broadcasts.",
        style = TpmsText.Body,
        color = Muted,
    )
    Spacer(Modifier.height(18.dp))
    TransportSelector(
        selected = selectedType,
        enabled = !isSearching,
        onSelect = onSelectTransport,
    )
    Spacer(Modifier.height(12.dp))
    val isUsb = selectedType == ReceiverType.USB
    SignalButton(
        text = when {
            isSearching -> "Searching for receivers…"
            isUsb -> "Find USB receiver"
            else -> "Find Bluetooth receiver"
        },
        onClick = onFind,
        enabled = !isSearching,
        leadingIcon = if (isUsb) Icons.Rounded.Usb else Icons.Rounded.Bluetooth,
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(
        onClick = onDemo,
        enabled = !isSearching,
        modifier = Modifier.align(Alignment.CenterHorizontally),
        colors = ButtonDefaults.textButtonColors(
            contentColor = Muted,
            disabledContentColor = Dim,
        ),
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = "Run demo signal",
            style = TpmsText.LabelSmall,
            color = if (isSearching) Dim else Muted,
        )
    }
}

@Composable
private fun ColumnScope.ConnectingContent(device: ReceiverDevice, onCancel: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        RadarGraphic(active = true, blipCount = 0)
    }
    Spacer(Modifier.height(12.dp))
    Text("Linking receiver", style = TpmsText.DisplayMedium, color = Paper)
    Spacer(Modifier.height(6.dp))
    Text(
        text = "Connecting to ${device.name}. Keep it powered and nearby.",
        style = TpmsText.Body,
        color = Muted,
    )
    Spacer(Modifier.height(18.dp))
    QuietButton(
        text = "Cancel link",
        onClick = onCancel,
        leadingIcon = Icons.Rounded.Close,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ColumnScope.ConnectedContent(
    link: LinkState.Connected,
    sensors: List<SensorInfo>,
    totalFrames: Int,
    receiverHealth: ReceiverHealth?,
    onToggleScan: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val device = link.device
    val subtitle = when (device.type) {
        ReceiverType.DEMO -> "Demo signal · simulated sensor IDs"
        ReceiverType.BLUETOOTH -> "${device.name} · Bluetooth LE"
        ReceiverType.USB -> "${device.name} · USB serial"
    }

    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        RadarGraphic(active = link.isScanning, blipCount = sensors.size)
    }
    Spacer(Modifier.height(10.dp))
    Text(
        text = if (link.isScanning) "Scanning 315 MHz" else "Scan paused",
        style = TpmsText.DisplayMedium,
        color = Paper,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(5.dp))
    Text(
        text = subtitle,
        style = TpmsText.BodySmall,
        color = Muted,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))

    StatsStrip(
        sensorCount = sensors.size,
        totalFrames = totalFrames,
        peakRssi = sensors.mapNotNull { it.bestRssi }.maxOrNull(),
    )
    if (receiverHealth != null) {
        Spacer(Modifier.height(12.dp))
        ReceiverHealthCard(receiverHealth)
    }
    Spacer(Modifier.height(14.dp))

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (link.isScanning) {
            QuietButton(
                text = "Pause scan",
                onClick = onToggleScan,
                leadingIcon = Icons.Rounded.Pause,
                contentColor = Signal,
                borderColor = Signal.copy(alpha = 0.32f),
                modifier = Modifier.weight(1f),
            )
        } else {
            SignalButton(
                text = "Resume scan",
                onClick = onToggleScan,
                leadingIcon = Icons.Rounded.PlayArrow,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.width(10.dp))
        QuietButton(
            text = "Disconnect",
            onClick = onDisconnect,
            leadingIcon = Icons.Rounded.Close,
        )
    }
}

@Composable
private fun ReceiverHealthCard(health: ReceiverHealth) {
    val readyColor = if (health.cc1101Ready) Live else Alert
    val hasIssues = health.queueDrops > 0L || health.bleNotifyFailures > 0L
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Ink)
            .border(1.dp, Stroke, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("RECEIVER HEALTH", style = TpmsText.Overline, color = Muted)
            Spacer(Modifier.weight(1f))
            StatusBadge(
                text = if (health.cc1101Ready) "CC1101 READY" else "CC1101 NOT READY",
                color = readyColor,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Decoded ${health.decodeFrames} frames from ${health.decodeRows} rows",
            style = TpmsText.BodySmall,
            color = Paper,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Queue drops ${health.queueDrops} · BLE notify failures ${health.bleNotifyFailures}",
            style = TpmsText.BodySmall,
            color = if (hasIssues) Alert else Muted,
        )
    }
}

@Composable
private fun TransportSelector(
    selected: ReceiverType,
    enabled: Boolean,
    onSelect: (ReceiverType) -> Unit,
) {
    val options = listOf(ReceiverType.BLUETOOTH, ReceiverType.USB)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink)
            .border(1.dp, Stroke, RoundedCornerShape(16.dp))
            .padding(4.dp),
    ) {
        options.forEach { type ->
            val isSelected = type == selected
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) CardHigh else Color.Transparent)
                    .border(
                        width = 1.dp,
                        color = if (isSelected) Signal.copy(alpha = 0.42f) else Color.Transparent,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .clickable(enabled = enabled, role = Role.RadioButton) { onSelect(type) }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (type == ReceiverType.BLUETOOTH) {
                        Icons.Rounded.Bluetooth
                    } else {
                        Icons.Rounded.Usb
                    },
                    contentDescription = null,
                    tint = if (isSelected) Signal else Muted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = type.label,
                    style = TpmsText.Label.copy(fontSize = 14.sp),
                    color = if (isSelected) Paper else Muted,
                )
            }
        }
    }
}

@Composable
private fun StatsStrip(sensorCount: Int, totalFrames: Int, peakRssi: Int?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Ink)
            .border(1.dp, Stroke, RoundedCornerShape(18.dp))
            .padding(horizontal = 6.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatCell(value = sensorCount.toString().padStart(2, '0'), label = "SENSORS")
        StatDivider()
        StatCell(value = totalFrames.toString(), label = "FRAMES")
        StatDivider()
        StatCell(
            value = peakRssi?.toString() ?: "—",
            unit = if (peakRssi != null) "dBm" else null,
            label = "PEAK RSSI",
        )
    }
}

@Composable
private fun RowScope.StatCell(value: String, unit: String? = null, label: String) {
    Column(
        modifier = Modifier.weight(1f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = TpmsText.MonoValue,
                color = Paper,
                maxLines = 1,
            )
            if (unit != null) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = unit,
                    style = TpmsText.MonoTag,
                    color = Muted,
                    modifier = Modifier.padding(bottom = 2.dp),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = TpmsText.OverlineTiny,
            color = Dim,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(30.dp)
            .background(Stroke)
    )
}
