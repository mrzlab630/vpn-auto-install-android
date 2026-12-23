package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.config.AppConfig.Ui

internal object KitTokens {
    val ScreenPadding = Ui.SCREEN_PADDING_DP.dp
    val SectionGap = Ui.SECTION_GAP_DP.dp
    val CardPadding = 16.dp
    val RowGap = 12.dp
    val CompactGap = 8.dp
    val IconSize = 24.dp
    val SmallIconSize = 18.dp
    val HeroIconSize = 36.dp
    val TouchTarget = 48.dp
    val Border @Composable get() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val CardShape @Composable get() = MaterialTheme.shapes.medium
    val PillShape @Composable get() = MaterialTheme.shapes.small
}

internal fun Modifier.screenWidth() = widthIn(max = Ui.CONTENT_MAX_WIDTH_DP.dp).fillMaxWidth()
