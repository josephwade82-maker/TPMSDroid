package com.tpmsdroid.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tpmsdroid.app.model.DiscoveryState
import com.tpmsdroid.app.model.ReceiverDevice
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.ui.theme.CardHigh
import com.tpmsdroid.app.ui.theme.Dim
import com.tpmsdroid.app.ui.theme.Ink
import com.tpmsdroid.app.ui.theme.Muted
import com.tpmsdroid.app.ui.theme.Paper
import com.tpmsdroid.app.ui.theme.Signal
import com.tpmsdroid.app.ui.theme.Stroke
import com.tpmsdroid.app.ui.theme.TpmsText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiverSheet(
    discovery: DiscoveryState,
    onSelect: (ReceiverDevice) -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isUsb = discovery.type == ReceiverType.USB

    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = sheetState,
        containerColor = CardHigh,
        contentColor = Paper,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Stroke, width = 40.dp) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, bottom = 26.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Signal.copy(alpha = 0.12f))
                        .border(1.dp, Signal.copy(alpha = 0.28f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isUsb) Icons.Rounded.Usb else Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = Signal,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Choose a receiver",
                        style = TpmsText.DisplaySmall.copy(fontSize = 25.sp),
                        color = Paper,
                    )
                    Text(
                        text = if (isUsb) {
                            "USB serial · 115200 baud"
                        } else {
                            "Bluetooth LE · TPMS UART service"
                        },
                        style = TpmsText.BodySmall,
                        color = Muted,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            when {
                discovery.devices.isNotEmpty() -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 328.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(discovery.devices, key = { it.id }) { device ->
                            ReceiverRow(device = device, onClick = { onSelect(device) })
                        }
                    }
                    if (discovery.isScanning) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Signal,
                                strokeWidth = 2.dp,
                                trackColor = Stroke,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Still looking for more receivers…",
                                style = TpmsText.BodySmall,
                                color = Muted,
                            )
                        }
                    }
                }

                discovery.isScanning -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        RadarGraphic(
                            active = true,
                            blipCount = 0,
                            modifier = Modifier.size(126.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text("Searching for receivers", style = TpmsText.Title, color = Paper)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Keep the ESP32 powered and nearby.",
                            style = TpmsText.BodySmall,
                            color = Muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                else -> {
                    val message = discovery.error
                        ?: "No receivers found. Keep the ESP32 powered and nearby, then scan again."
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Signal.copy(alpha = 0.09f))
                                .border(1.dp, Signal.copy(alpha = 0.22f), RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = Signal,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (discovery.error != null) {
                                "Could not find a receiver"
                            } else {
                                "No receivers found"
                            },
                            style = TpmsText.Title,
                            color = Paper,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = message,
                            style = TpmsText.BodySmall,
                            color = Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!discovery.isScanning) {
                    OutlinedButton(
                        onClick = onRetry,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Stroke),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Ink,
                            contentColor = Paper,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Scan again", style = TpmsText.LabelSmall, color = Paper)
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("Close", style = TpmsText.LabelSmall, color = Muted)
                }
            }
        }
    }
}

@Composable
private fun ReceiverRow(device: ReceiverDevice, onClick: () -> Unit) {
    val isUsb = device.type == ReceiverType.USB
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink)
            .border(1.dp, Stroke, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(CardHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isUsb) Icons.Rounded.Usb else Icons.Rounded.Bluetooth,
                contentDescription = null,
                tint = Signal,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = device.name,
                style = TpmsText.TitleSmall,
                color = Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = device.detail,
                style = TpmsText.BodySmall.copy(fontSize = 12.sp),
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        val rssi = device.rssi
        if (rssi != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = rssi.toString(),
                    style = TpmsText.MonoSmall,
                    color = Paper,
                    maxLines = 1,
                )
                Text(
                    text = "dBm",
                    style = TpmsText.MonoTag,
                    color = Dim,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            contentDescription = null,
            tint = Muted,
            modifier = Modifier.size(18.dp),
        )
    }
}
