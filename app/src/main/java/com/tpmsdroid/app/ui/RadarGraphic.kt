package com.tpmsdroid.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.tpmsdroid.app.ui.theme.Live
import com.tpmsdroid.app.ui.theme.Signal
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A small radar scope. It sweeps while [active] is true and shows one blip per captured sensor.
 */
@Composable
fun RadarGraphic(
    active: Boolean,
    blipCount: Int,
    modifier: Modifier = Modifier.size(150.dp),
    accent: Color = Signal,
    blipColor: Color = Live,
) {
    val transition = rememberInfiniteTransition(label = "radar")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep",
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )

    Canvas(modifier) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val outerRadius = radius * 0.94f
        val unit = radius / 75f

        // Scope glass.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF222E23), Color(0xFF0A0F0B)),
                center = center,
                radius = radius,
            ),
            radius = outerRadius,
            center = center,
        )
        drawCircle(
            color = accent.copy(alpha = 0.24f),
            radius = outerRadius,
            center = center,
            style = Stroke(width = 1.2f * unit),
        )

        // Range rings and crosshair.
        drawCircle(
            color = accent.copy(alpha = 0.18f),
            radius = outerRadius * 0.72f,
            center = center,
            style = Stroke(width = 1f * unit),
        )
        drawCircle(
            color = accent.copy(alpha = 0.12f),
            radius = outerRadius * 0.44f,
            center = center,
            style = Stroke(width = 1f * unit),
        )
        drawLine(
            color = accent.copy(alpha = 0.10f),
            start = Offset(center.x - outerRadius * 0.72f, center.y),
            end = Offset(center.x + outerRadius * 0.72f, center.y),
            strokeWidth = 1f * unit,
        )
        drawLine(
            color = accent.copy(alpha = 0.10f),
            start = Offset(center.x, center.y - outerRadius * 0.72f),
            end = Offset(center.x, center.y + outerRadius * 0.72f),
            strokeWidth = 1f * unit,
        )

        // Bearing ticks around the rim.
        for (angle in 0 until 360 step 30) {
            val radians = angle * PI / 180.0
            val cosValue = cos(radians).toFloat()
            val sinValue = sin(radians).toFloat()
            drawLine(
                color = accent.copy(alpha = 0.26f),
                start = Offset(
                    center.x + cosValue * outerRadius * 0.90f,
                    center.y + sinValue * outerRadius * 0.90f,
                ),
                end = Offset(
                    center.x + cosValue * outerRadius * 0.97f,
                    center.y + sinValue * outerRadius * 0.97f,
                ),
                strokeWidth = 1.2f * unit,
                cap = StrokeCap.Round,
            )
        }

        // Expanding pulse ring.
        if (active) {
            val pulseRadius = outerRadius * (0.2f + pulse * 0.72f)
            drawCircle(
                color = accent.copy(alpha = (1f - pulse) * 0.28f),
                radius = pulseRadius,
                center = center,
                style = Stroke(width = 1.6f * unit),
            )
        }

        // Rotating sweep wedge with a bright leading edge.
        if (active) {
            rotate(degrees = sweep, pivot = center) {
                val sweepRadius = outerRadius * 0.86f
                val wedge = Path().apply {
                    moveTo(center.x, center.y)
                    arcTo(
                        rect = Rect(
                            left = center.x - sweepRadius,
                            top = center.y - sweepRadius,
                            right = center.x + sweepRadius,
                            bottom = center.y + sweepRadius,
                        ),
                        startAngleDegrees = -54f,
                        sweepAngleDegrees = 54f,
                        forceMoveTo = false,
                    )
                    close()
                }
                drawPath(
                    path = wedge,
                    brush = Brush.sweepGradient(
                        0.0f to accent.copy(alpha = 0.30f),
                        0.15f to accent.copy(alpha = 0.0f),
                        0.85f to accent.copy(alpha = 0.0f),
                        0.99f to accent.copy(alpha = 0.24f),
                        1.0f to accent.copy(alpha = 0.30f),
                        center = center,
                    ),
                )
                drawLine(
                    color = accent.copy(alpha = 0.85f),
                    start = center,
                    end = Offset(center.x + sweepRadius, center.y),
                    strokeWidth = 1.6f * unit,
                    cap = StrokeCap.Round,
                )
            }
        }

        // Sensor blips.
        val shownBlips = blipCount.coerceIn(0, 8)
        for (index in 0 until shownBlips) {
            val angleDegrees = 28f + index * 59f
            val ringFactor = 0.50f + (index % 3) * 0.13f
            val radians = angleDegrees * PI / 180.0
            val position = Offset(
                center.x + cos(radians).toFloat() * outerRadius * ringFactor,
                center.y + sin(radians).toFloat() * outerRadius * ringFactor,
            )
            val glowAlpha = if (active) 0.15f + (1f - pulse) * 0.20f else 0.12f
            drawCircle(
                color = blipColor.copy(alpha = glowAlpha),
                radius = 8.5f * unit,
                center = position,
            )
            drawCircle(
                color = blipColor.copy(alpha = if (active) 1f else 0.62f),
                radius = 3.3f * unit,
                center = position,
            )
        }

        // Center hub.
        drawCircle(color = Color(0xFF0A0E0B), radius = outerRadius * 0.14f, center = center)
        drawCircle(
            color = accent.copy(alpha = 0.30f),
            radius = outerRadius * 0.14f,
            center = center,
            style = Stroke(width = 1.4f * unit),
        )
        val coreScale = if (active) 1f + 0.12f * sin(pulse * PI).toFloat() else 1f
        drawCircle(color = accent, radius = outerRadius * 0.055f * coreScale, center = center)
        if (active) {
            drawCircle(
                color = accent.copy(alpha = 0.08f + (1f - pulse) * 0.22f),
                radius = outerRadius * (0.12f + 0.14f * pulse),
                center = center,
                style = Stroke(width = 1.2f * unit),
            )
        }
    }
}
