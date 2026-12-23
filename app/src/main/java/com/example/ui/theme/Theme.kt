package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AlertFoldDarkColorScheme = darkColorScheme(
    primary = SignalAmber,
    onPrimary = OnSignalAmber,
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    secondary = ClearEmerald,
    onSecondary = ObsidianCanvas,
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = OnEmeraldContainer,
    tertiary = InfoSky,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = InfoSkyContainer,
    onTertiaryContainer = FrostWhite,
    background = ObsidianCanvas,
    onBackground = FrostWhite,
    surface = ObsidianCanvas,
    onSurface = FrostWhite,
    surfaceVariant = GraphiteContainer,
    onSurfaceVariant = CoolSteel,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = GraphiteContainer,
    surfaceContainerHighest = ElevatedContainer,
    outline = SoftHairline,
    outlineVariant = SteelBorder,
    error = AlertCoral,
    onError = ObsidianCanvas,
    errorContainer = CoralContainer,
    onErrorContainer = OnCoralContainer
)

val AlertFoldShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun AlertFoldTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AlertFoldDarkColorScheme,
        typography = AlertFoldTypography,
        shapes = AlertFoldShapes,
        content = content
    )
}
