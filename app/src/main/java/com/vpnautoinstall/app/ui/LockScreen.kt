package com.vpnautoinstall.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.components.*

@Composable
fun LockScreen(@StringRes error: Int?, onUnlock: () -> Unit, onSetup: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(KitTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap, Alignment.CenterVertically),
        ) {
            ObsidianCard {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
                ) {
                    Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val radius = size.minDimension / 2
                            drawCircle(Brush.radialGradient(listOf(colors.primaryContainer, Color.Transparent)))
                            for (scale in listOf(0.65f, 0.84f)) {
                                drawCircle(colors.primary.copy(alpha = 0.16f), radius * scale, style = Stroke(1.dp.toPx()))
                            }
                            drawCircle(colors.secondary, 3.dp.toPx(), center.copy(y = center.y - radius * 0.84f))
                            drawCircle(colors.primary, 3.dp.toPx(), center.copy(x = center.x + radius * 0.65f))
                        }
                        Image(painterResource(R.drawable.ic_shield_launcher), null, Modifier.size(96.dp))
                    }
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        letterSpacing = 1.5.sp,
                    )
                    Text(
                        stringResource(R.string.lock_title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        color = colors.onBackground,
                    )
                    Text(
                        stringResource(R.string.lock_description),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = colors.onSurfaceVariant,
                    )
                    Button(
                        onClick = onUnlock,
                        modifier = Modifier.testTag("lock_unlock_button").fillMaxWidth().heightIn(min = 56.dp),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Icon(Icons.Outlined.Fingerprint, null)
                        Spacer(Modifier.size(KitTokens.CompactGap))
                        Text(stringResource(R.string.unlock), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            if (error != null) {
                ErrorBanner(stringResource(error))
                if (error == R.string.auth_setup) {
                    TextButton(onClick = onSetup) { Text(stringResource(R.string.security_settings)) }
                }
            }
        }
    }
}
