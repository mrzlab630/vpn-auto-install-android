package com.vpnautoinstall.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
        ) {
            Image(
                painterResource(R.drawable.ic_shield_launcher),
                contentDescription = null,
                modifier = Modifier.size(if (compact) 84.dp else 104.dp)
                    .clearAndSetSemantics {}
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onUnlock,
                    ),
            )
            Spacer(Modifier.height(if (compact) 20.dp else 32.dp))
            Surface(
                onClick = onUnlock,
                modifier = Modifier.testTag("lock_unlock_button")
                    .semantics { contentDescription = description; role = Role.Button }
                    .size(if (compact) 60.dp else 72.dp),
                shape = CircleShape,
                color = colors.primaryContainer,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.28f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Fingerprint, null, Modifier.size(if (compact) 32.dp else 38.dp),
                        tint = colors.primary)
                }
            }
            if (error != null) {
                Spacer(Modifier.height(KitTokens.RowGap))
                ErrorBanner(stringResource(error))
                if (error == R.string.auth_setup) {
                    Spacer(Modifier.height(KitTokens.RowGap))
                    TextButton(onClick = onSetup) { Text(stringResource(R.string.security_settings)) }
                }
            }
        }
    }
}
