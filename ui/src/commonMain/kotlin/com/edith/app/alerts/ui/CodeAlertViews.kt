package com.edith.app.alerts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.alerts.CodeAlertKind

/**
 * Settings → Code alerts (C77, Remote Control): one switch per kind. Unlike the printer's, an approval and a question are on until
 * switched off — they wait for an answer now. These are the kinds Jarvis pushes for while Edith is closed.
 */
@Composable
fun CodeAlertSwitches(on: Set<CodeAlertKind>, onChange: (CodeAlertKind, Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Code alerts", style = MaterialTheme.typography.labelLarge)
        Text(
            "Jarvis tells Edith when the Code session on your PC needs you, while she is closed. Needs Code shared with this phone (Jarvis, Settings, Edith). An approval and a question are on until you switch them off.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CodeAlertKind.entries.forEach { kind ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(kind.label, style = MaterialTheme.typography.bodyMedium)
                    Text(kind.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = kind in on, onCheckedChange = { v -> onChange(kind, v) }, modifier = Modifier.testTag("code-alert-" + kind.wire))
            }
        }
    }
}
