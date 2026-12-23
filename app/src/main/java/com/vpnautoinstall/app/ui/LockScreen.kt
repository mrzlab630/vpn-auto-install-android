package com.vpnautoinstall.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.components.ErrorBanner
import com.vpnautoinstall.app.ui.components.KitTokens

@Composable
fun LockScreen(@StringRes error: Int?, onUnlock: () -> Unit, onSetup: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Canvas(Modifier.matchParentSize()) {
            val spread = size.minDimension
            val left = Offset(center.x - spread * 0.32f, size.height * 0.25f)
            val right = Offset(center.x + spread * 0.4f, size.height * 0.34f)
            drawRect(Brush.radialGradient(
                listOf(colors.primary.copy(alpha = 0.14f), Color.Transparent), left, spread * 0.9f,
            ))
            drawRect(Brush.radialGradient(
                listOf(colors.secondary.copy(alpha = 0.10f), Color.Transparent), right, spread * 0.85f,
            ))
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            val gap = if (maxHeight < 600.dp) 12.dp else 24.dp
            val emblemSize = if (maxHeight < 500.dp) 112.dp else 156.dp
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxSize()
                    .verticalScroll(rememberScrollState()).padding(horizontal = KitTokens.ScreenPadding, vertical = gap),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh.copy(alpha = 0.75f),
                    border = KitTokens.Border,
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Shield, null, Modifier.size(16.dp), tint = colors.primary)
                        Text("TINK · ANDROID KEYSTORE", style = type.labelSmall, letterSpacing = 1.sp,
                            color = colors.onBackground)
                    }
                }
                Spacer(Modifier.height(gap))
                VaultEmblem(Modifier.size(emblemSize))
                Spacer(Modifier.height(gap))
                Text(
                    stringResource(R.string.app_name), style = type.headlineMedium,
                    color = colors.onBackground, fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.lock_title), style = type.titleMedium,
                    color = colors.primary, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.lock_description), style = type.bodyMedium,
                    color = colors.onSurfaceVariant, lineHeight = 21.sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(gap + 8.dp))
                Button(
                    onClick = onUnlock,
                    modifier = Modifier.testTag("lock_unlock_button").fillMaxWidth().heightIn(min = 58.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Icon(Icons.Outlined.Fingerprint, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.unlock), style = type.titleMedium)
                }
                if (error != null) {
                    Spacer(Modifier.height(KitTokens.RowGap))
                    ErrorBanner(stringResource(error))
                    if (error == R.string.auth_setup) {
                        TextButton(onClick = onSetup) { Text(stringResource(R.string.security_settings)) }
                    }
                }
                Spacer(Modifier.height(gap))
                SecurityFooter()
            }
        }
    }
}

@Composable
private fun VaultEmblem(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2
            val aurora = Brush.linearGradient(listOf(colors.primary, colors.secondary))
            drawCircle(Brush.radialGradient(listOf(colors.primary.copy(alpha = 0.28f), Color.Transparent)))
            drawCircle(aurora, radius * 0.99f, alpha = 0.22f, style = Stroke(1.dp.toPx()))
            repeat(48) { index ->
                rotate(index * 7.5f) {
                    val major = index % 4 == 0
                    drawLine(
                        colors.onBackground.copy(alpha = if (major) 0.55f else 0.2f),
                        Offset(center.x, radius * 0.06f),
                        Offset(center.x, radius * if (major) 0.14f else 0.1f),
                        strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round,
                    )
                }
            }
            val ring = radius * 0.79f
            drawCircle(aurora, ring, alpha = 0.14f, style = Stroke(8.dp.toPx()))
            repeat(4) { quadrant ->
                drawArc(
                    aurora, quadrant * 90f + 4f, 82f, useCenter = false,
                    topLeft = Offset(radius - ring, radius - ring), size = Size(ring * 2, ring * 2),
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxSize(0.69f), shape = CircleShape,
            color = colors.surfaceContainerHigh.copy(alpha = 0.9f),
            border = BorderStroke(1.dp, colors.onBackground.copy(alpha = 0.15f)),
            shadowElevation = 6.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_shield_launcher), null, Modifier.size(88.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecurityFooter() {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (label in listOf("AES-256-GCM", "StrongBox / TEE", "FLAG_SECURE")) {
            Surface(
                shape = CircleShape, color = colors.surfaceContainerHighest.copy(alpha = 0.6f),
                border = KitTokens.Border,
            ) {
                Text(
                    label, Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
