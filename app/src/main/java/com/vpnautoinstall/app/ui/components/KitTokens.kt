package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.config.AppConfig.Ui
import com.vpnautoinstall.app.ui.theme.Aurora

internal object KitTokens {
    val ScreenPadding = Ui.SCREEN_PADDING_DP.dp
    val SectionGap = Ui.SECTION_GAP_DP.dp
    val CardPadding = 16.dp
    val CardGap = 10.dp
    val ListGap = 11.dp
    val RowGap = 12.dp
    val CompactGap = 8.dp
    val IconSize = 24.dp
    val SmallIconSize = 18.dp
    val HeroIconSize = 36.dp
    val TouchTarget = 48.dp
    val IconButtonSize = 44.dp
    val ButtonMinHeight = 48.dp
    val FabHeight = 56.dp
    val FabClearance = 88.dp
    val Rule = Aurora.Rule
    val Border @Composable get() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val CardShape = RoundedCornerShape(24.dp)
    val PillShape = RoundedCornerShape(22.dp)
    val ButtonShape = RoundedCornerShape(30.dp)
    val FabShape = RoundedCornerShape(18.dp)
}

internal fun Modifier.screenWidth() = widthIn(max = Ui.CONTENT_MAX_WIDTH_DP.dp).fillMaxWidth()
