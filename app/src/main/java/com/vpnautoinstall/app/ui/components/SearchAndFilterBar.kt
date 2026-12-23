package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun <T> SearchAndFilterBar(
    search: String,
    onSearch: (String) -> Unit,
    placeholder: String,
    filters: List<T>,
    selected: T,
    label: (T) -> String,
    onFilter: (T) -> Unit,
    sortLabel: String,
    onSort: () -> Unit,
    columns: Int = 3,
    sortMenu: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(32.dp))
                .padding(start = 18.dp, end = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, tint = colors.onSurfaceVariant)
            BasicTextField(
                value = search,
                onValueChange = onSearch,
                modifier = Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = placeholder },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                singleLine = true,
                decorationBox = { input ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (search.isEmpty()) {
                            Text(placeholder, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        input()
                    }
                },
            )
            Box {
                IconButton(onClick = onSort, modifier = Modifier.size(KitTokens.IconButtonSize)) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, "Сортировка: $sortLabel", tint = colors.onSurfaceVariant)
                }
                sortMenu()
            }
        }
        val shape = RoundedCornerShape(12.dp)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            filters.chunked(columns).forEach { options ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    options.forEach { option ->
                        val active = option == selected
                        val tint = if (active) colors.primary else colors.onSurface
                        val background = if (active) Modifier.background(colors.primaryContainer)
                            else Modifier.border(KitTokens.Border, shape)
                        Row(
                            Modifier.weight(1f).fillMaxHeight().heightIn(min = 38.dp).clip(shape).then(background)
                                .selectable(active, role = Role.RadioButton, onClick = { onFilter(option) })
                                .padding(horizontal = 3.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (active) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint)
                            Text(label(option), color = tint, style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(columns - options.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
