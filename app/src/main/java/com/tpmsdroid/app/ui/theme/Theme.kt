package com.tpmsdroid.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TpmsColorScheme = darkColorScheme(
    primary = Signal,
    onPrimary = Ink,
    primaryContainer = Signal,
    onPrimaryContainer = Ink,
    secondary = Live,
    onSecondary = Ink,
    background = Ink,
    onBackground = Paper,
    surface = Card,
    onSurface = Paper,
    surfaceVariant = CardHigh,
    onSurfaceVariant = Muted,
    outline = Stroke,
    error = Alert,
    onError = Ink,
)

private val TpmsShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun TpmsDroidTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TpmsColorScheme,
        typography = TpmsTypography,
        shapes = TpmsShapes,
        content = content,
    )
}
