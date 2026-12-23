package com.vpnautoinstall.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.components.ErrorBanner
import com.vpnautoinstall.app.ui.components.KitTokens

@Composable
fun LockScreen(@StringRes error: Int?, onUnlock: () -> Unit, onSetup: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.lock_unlock_description)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(colors.background).drawBehind {
            drawRect(Brush.radialGradient(
                colors = listOf(colors.primaryContainer.copy(alpha = 0.45f), Color.Transparent),
                center = center,
                radius = size.maxDimension * 0.58f,
            ))
        }.safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxHeight < 500.dp
        val errorScroll = if (error == null) Modifier else Modifier.verticalScroll(rememberScrollState())
        Column(
            Modifier.widthIn(max = 440.dp).then(errorScroll).padding(KitTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
        ) {
            Surface(
                onClick = onUnlock,
                modifier = Modifier.testTag("lock_unlock_button")
                    .semantics { contentDescription = description; role = Role.Button }
                    .size(if (compact) 112.dp else 144.dp),
                shape = RoundedCornerShape(if (compact) 34.dp else 44.dp),
                color = colors.primaryContainer,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.22f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.ic_shield_launcher), null,
                        Modifier.size(if (compact) 64.dp else 82.dp))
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
