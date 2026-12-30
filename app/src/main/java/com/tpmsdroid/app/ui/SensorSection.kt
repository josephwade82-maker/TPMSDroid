package com.tpmsdroid.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tpmsdroid.app.model.LinkState
import com.tpmsdroid.app.model.ReceiverType
import com.tpmsdroid.app.model.SensorInfo
import com.tpmsdroid.app.protocol.TpmsProtocol
import com.tpmsdroid.app.ui.theme.Alert
import com.tpmsdroid.app.ui.theme.Card
import com.tpmsdroid.app.ui.theme.CardHigh
import com.tpmsdroid.app.ui.theme.Dim
import com.tpmsdroid.app.ui.theme.Ink
import com.tpmsdroid.app.ui.theme.Muted
import com.tpmsdroid.app.ui.theme.Paper
import com.tpmsdroid.app.ui.theme.Signal
import com.tpmsdroid.app.ui.theme.Stroke
import com.tpmsdroid.app.ui.theme.TpmsText
import java.util.Locale

@Composable
fun SensorHeader(count: Int, onClear: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("CAPTURED IDS", style = TpmsText.Overline, color = Muted)
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(CardHigh)
                .border(1.dp, Stroke, RoundedCornerShape(50))
                .padding(horizontal = 9.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = count.toString().padStart(2, '0'),
                style = TpmsText.MonoTag,
                color = Signal,
            )
        }
        Spacer(Modifier.weight(1f))
        if (count > 0) {
            TextButton(
                onClick = onClear,
                modifier = Modifier.height(36.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = Muted,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("Clear", style = TpmsText.LabelSmall, color = Muted)
            }
        }
    }
}

@Composable
fun EmptySensorCard(link: LinkState) {
    val title: String
    val body: String
    val active: Boolean
    when (link) {
        LinkState.Disconnected -> {
            title = "No sensor IDs yet"
            body = "Connect the ESP32 SDR above and start a scan. Each decoded 315 MHz sensor ID will show up here."
            active = false
        }

        is LinkState.Connecting -> {
            title = "Linking receiver"
            body = "Sensor IDs will appear here as soon as the link is live."
            active = true
        }

        is LinkState.Connected -> {
            when {
                !link.isScanning -> {
                    title = "Scan paused"
                    body = "No new IDs are being collected. Resume the scan to keep listening."
                    active = false
                }

                link.device.type == ReceiverType.DEMO -> {
                    title = "Starting demo stream"
                    body = "Simulated sensor IDs will start arriving now."
                    active = true
                }

                else -> {
                    title = "Listening for sensor broadcasts"
                    body = "Wake a sensor with a TPMS tool or a short drive. Decoded IDs will appear here as they arrive."
                    active = true
                }
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Card,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EmptySignalMark(active = active)
            Spacer(Modifier.height(14.dp))
            Text(
                text = title,
                style = TpmsText.Title,
                color = Paper,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                style = TpmsText.BodySmall,
                color = Muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }
    }
}

@Composable
private fun EmptySignalMark(active: Boolean) {
    val tint = if (active) Signal else Muted
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Ink)
            .border(1.dp, Stroke, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp)) {
            val minDim = this.size.minDimension
            val center = Offset(this.size.width / 2f, this.size.height * 0.62f)
            drawCircle(color = tint, radius = minDim * 0.07f, center = center)
            val stroke = Stroke(width = minDim * 0.085f, cap = StrokeCap.Round)
            listOf(0.26f, 0.44f).forEachIndexed { index, factor ->
                val radius = minDim * factor
                drawArc(
                    color = tint.copy(alpha = if (index == 0) 0.95f else 0.5f),
                    startAngle = 202f,
                    sweepAngle = 136f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = stroke,
                )
            }
        }
    }
}

@Composable
fun SensorCard(
    index: Int,
    sensor: SensorInfo,
    nowMs: Long,
    onCopy: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Card,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(
                        Brush.verticalGradient(
                            listOf(Signal, Signal.copy(alpha = 0.25f))
                        )
                    )
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 13.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = (index + 1).toString().padStart(2, '0'),
                        style = TpmsText.MonoSmall,
                        color = Dim,
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = TpmsProtocol.formatId(sensor.id),
                        style = idStyle(sensor.id),
                        color = Paper,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    CopyButton(
                        onClick = { onCopy(sensor.id) },
                        contentDescription = "Copy sensor ID ${sensor.id}",
                    )
                }
                Spacer(Modifier.height(10.dp))
                SensorChips(sensor)
                Spacer(Modifier.height(11.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("LAST HEARD", style = TpmsText.OverlineTiny, color = Dim)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = formatRelativeTime(sensor.lastSeenAt, nowMs),
                        style = TpmsText.BodySmall.copy(fontSize = 12.sp),
                        color = Muted,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (sensor.reads == 1) "1 read" else "${sensor.reads} reads",
                        style = TpmsText.BodySmall.copy(fontSize = 12.sp),
                        color = Muted,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SensorChips(sensor: SensorInfo) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        sensor.rssi?.let { rssi ->
            MetaChip(
                text = "$rssi dBm",
                leading = {
                    SignalBars(
                        level = rssiLevel(rssi),
                        modifier = Modifier.size(width = 13.dp, height = 10.dp),
                    )
                },
            )
        }
        MetaChip(text = formatFrequency(sensor.freqMhz ?: TpmsProtocol.FREQUENCY_MHZ))
        sensor.protocol?.let { MetaChip(text = it) }
        sensor.wheel?.let { MetaChip(text = it) }
        sensor.pressureKpa?.let { MetaChip(text = "${formatMeasure(it)} kPa") }
        sensor.tempC?.let { MetaChip(text = "${formatMeasure(it)}°C") }
        sensor.batteryOk?.let { ok ->
            MetaChip(text = if (ok) "batt OK" else "batt low", alert = !ok)
        }
    }
}

@Composable
private fun MetaChip(
    text: String,
    leading: (@Composable () -> Unit)? = null,
    alert: Boolean = false,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Ink)
            .border(
                width = 1.dp,
                color = if (alert) Alert.copy(alpha = 0.42f) else Stroke,
                shape = RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            style = TpmsText.MonoTag,
            color = if (alert) Alert else Paper.copy(alpha = 0.86f),
            maxLines = 1,
        )
    }
}

@Composable
fun FooterNote() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(Stroke.copy(alpha = 0.7f))
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "ESP32 SDR  →  ANDROID",
            style = TpmsText.MonoTag,
            color = Dim,
            maxLines = 1,
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(Stroke.copy(alpha = 0.7f))
        )
    }
}

private fun idStyle(id: String): TextStyle {
    return when {
        id.length <= 8 -> TpmsText.MonoId
        id.length <= 12 -> TpmsText.MonoId.copy(
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.4.sp,
        )

        else -> TpmsText.MonoId.copy(
            fontSize = 12.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.2.sp,
        )
    }
}

private fun rssiLevel(rssi: Int): Int {
    return when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -79 -> 2
        else -> 1
    }
}

private fun formatRelativeTime(thenMs: Long, nowMs: Long): String {
    val seconds = ((nowMs - thenMs).coerceAtLeast(0L)) / 1000L
    return when {
        seconds < 2L -> "just now"
        seconds < 60L -> "${seconds}s ago"
        seconds < 3600L -> "${seconds / 60L}m ago"
        else -> "${seconds / 3600L}h ago"
    }
}

private fun formatFrequency(mhz: Double): String {
    return "${formatMeasure(mhz)} MHz"
}

private fun formatMeasure(value: Double): String {
    val formatted = String.format(Locale.US, "%.1f", value)
    return if (formatted.endsWith(".0")) formatted.dropLast(2) else formatted
}
