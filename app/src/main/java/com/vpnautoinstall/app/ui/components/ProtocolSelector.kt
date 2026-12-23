package com.vpnautoinstall.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.vpnautoinstall.core.model.VpnProtocol
import com.vpnautoinstall.core.util.displayLabel

@Composable
internal fun ProtocolSelector(value: VpnProtocol, onSelect: (VpnProtocol) -> Unit) {
    SectionHeader("Протокол VPN")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
        VpnProtocol.entries.forEach { protocol ->
            val selected = value == protocol
            ObsidianCard(
                modifier = Modifier.clip(KitTokens.CardShape)
                    .selectable(selected, role = Role.RadioButton) { if (!selected) onSelect(protocol) },
                high = selected,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
                    RadioButton(selected, onClick = null)
                    Text(protocol.displayLabel, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
