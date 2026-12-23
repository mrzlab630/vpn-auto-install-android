package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vpnautoinstall.app.R

@Composable
internal fun ConfirmActionDialog(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    destructive: Boolean = false,
    requireExactText: String? = null,
    enabled: Boolean = true,
    running: Boolean = false,
    dismissLabel: String = stringResource(R.string.cancel),
    alternativeAction: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // Never save the input or carry a prior confirmation across a change of target.
    var typed by remember(requireExactText) { mutableStateOf("") }
    val matches = requireExactText == null || (typed.isNotBlank() && typed == requireExactText)
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { SectionHeader(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
                if (running) {
                    CircularProgressIndicator()
                } else {
                    content()
                    if (requireExactText != null) {
                        Text(requireExactText, color = colors.error, style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(),
                            label = { Text("Имя хоста") }, singleLine = true)
                    }
                }
            }
        },
        confirmButton = {
            if (!running) {
                alternativeAction()
                Button(
                    onClick = { onConfirm(typed) },
                    enabled = enabled && matches,
                    colors = if (destructive) ButtonDefaults.buttonColors(
                        containerColor = colors.error, contentColor = colors.onError,
                    ) else ButtonDefaults.buttonColors(),
                ) { Text(confirmLabel) }
            }
        },
        dismissButton = {
            if (!running) TextButton(onClick = onDismiss) { Text(dismissLabel) }
        },
    )
}

/** Scrollable form/detail sheets share the same insets and title as confirmations. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FormSheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val toast = LocalAppToast.current
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        DisposableEffect(toast) {
            toast.sheetHosts++
            onDispose { toast.sheetHosts-- }
        }
        Box(Modifier.fillMaxWidth().imePadding()) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = KitTokens.ScreenPadding).padding(bottom = KitTokens.SectionGap),
                verticalArrangement = Arrangement.spacedBy(KitTokens.RowGap),
            ) {
                SectionHeader(title)
                content()
            }
            AppToastOverlay(
                toast, Modifier.matchParentSize().padding(horizontal = 20.dp, vertical = 16.dp),
                isSheetHost = true,
            )
        }
    }
}
