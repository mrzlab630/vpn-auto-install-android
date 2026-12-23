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
    val SuccessContainer = Color(0xFF10382F)
    val Warning = Color(0xFFFFD07A)
    val WarningContainer = Color(0xFF3B2E19)
    val Rule = Color(0xFF29384D)
}

private val Obsidian = darkColorScheme(
    background = Color(0xFF0B1018),
    onBackground = Color(0xFFEAF1FA),
    surface = Color(0xFF121A26),
    surfaceDim = Color(0xFF0B1018),
    surfaceBright = Color(0xFF29394E),
    surfaceContainerLowest = Color(0xFF080D14),
    surfaceContainerLow = Color(0xFF121A26),
    surfaceContainer = Color(0xFF121A26),
    surfaceContainerHigh = Color(0xFF1A2535),
    surfaceContainerHighest = Color(0xFF202E41),
    surfaceVariant = Color(0xFF202E41),
    onSurface = Color(0xFFEAF1FA),
    onSurfaceVariant = Color(0xFFA0B1C7),
    primary = Color(0xFF73D5FF),
    onPrimary = Color(0xFF003548),
    primaryContainer = Color(0xFF16374A),
    onPrimaryContainer = Color(0xFF73D5FF),
    secondary = Color(0xFFC4ACFF),
    onSecondary = Color(0xFF30274B),
    secondaryContainer = Color(0xFF30274B),
    onSecondaryContainer = Color(0xFFC4ACFF),
    tertiary = Aurora.Success,
    onTertiary = Aurora.SuccessContainer,
    tertiaryContainer = Aurora.SuccessContainer,
    onTertiaryContainer = Aurora.Success,
    error = Color(0xFFFF918E),
    onError = Color(0xFF430006),
    errorContainer = Color(0xFF42242C),
    onErrorContainer = Color(0xFFFF918E),
    outline = Color(0xFF687F9B),
    outlineVariant = Color(0xFF35465D),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ObsidianAuroraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Obsidian, shapes = Corners, content = content)
}
