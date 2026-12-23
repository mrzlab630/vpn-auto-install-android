package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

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
    sortMenu: @Composable () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
        OutlinedTextField(
            search, onSearch, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                Box {
                    TextButton(onClick = onSort) { Text(sortLabel) }
                    sortMenu()
                }
            },
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap),
        ) {
            filters.forEach { option ->
                FilterChip(selected == option, { onFilter(option) }, label = { Text(label(option)) })
            }
        }
    }
}
