package com.vpnautoinstall.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object Aurora {
    val Success = Color(0xFF62E3AE)
    val SuccessContainer = Color(0xFF11372A)
    val Warning = Color(0xFFFFD07A)
    val WarningContainer = Color(0xFF3D2E14)
}

private val Obsidian = darkColorScheme(
    background = Color(0xFF0B1018),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF121A26),
    surfaceDim = Color(0xFF0B1018),
    surfaceBright = Color(0xFF202E41),
    surfaceContainerLowest = Color(0xFF0E141E),
    surfaceContainerLow = Color(0xFF121A26),
    surfaceContainer = Color(0xFF121A26),
    surfaceContainerHigh = Color(0xFF1A2535),
    surfaceContainerHighest = Color(0xFF202E41),
    surfaceVariant = Color(0xFF202E41),
    onSurface = Color(0xFFE6EDF7),
    onSurfaceVariant = Color(0xFF96A6BC),
    primary = Color(0xFF73D5FF),
    onPrimary = Color(0xFF003549),
    primaryContainer = Color(0xFF13344A),
    onPrimaryContainer = Color(0xFF73D5FF),
    secondary = Color(0xFFC4ACFF),
    onSecondary = Color(0xFF2C2246),
    secondaryContainer = Color(0xFF2C2246),
    onSecondaryContainer = Color(0xFFC4ACFF),
    tertiary = Aurora.Success,
    onTertiary = Aurora.SuccessContainer,
    tertiaryContainer = Aurora.SuccessContainer,
    onTertiaryContainer = Aurora.Success,
    error = Color(0xFFFF918E),
    onError = Color(0xFF431E22),
    errorContainer = Color(0xFF431E22),
    onErrorContainer = Color(0xFFFF918E),
    outline = Color(0xFF3A495F),
    outlineVariant = Color(0xFF253245),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ObsidianAuroraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Obsidian, shapes = Corners, content = content)
}
