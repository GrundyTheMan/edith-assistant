package com.edith.app.alerts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.alerts.PrinterAlert
import com.edith.app.alerts.PrinterAlertKind

/**
 * The 3D printer's alert switches (plan A4 and B4): one per kind, all off until switched on. Used by Android's Settings → Home and the iPhone's Settings.
 * [onTurnOn] runs when a switch goes on (Android asks for the notification permission there).
 */
@Composable
fun PrinterAlertSwitches(on: Set<PrinterAlertKind>, onChange: (PrinterAlertKind, Boolean) -> Unit, modifier: Modifier = Modifier, onTurnOn: () -> Unit = {}) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("3D printer alerts", style = MaterialTheme.typography.labelLarge)
        Text(
            "Jarvis tells Edith when the printer needs you. Needs the printer shared with this phone (Settings → Accounts → Work). All off until you switch them on.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrinterAlertKind.entries.forEach { kind ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(kind.label, style = MaterialTheme.typography.bodyMedium)
                    Text(kind.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = kind in on,
                    onCheckedChange = { v -> if (v) onTurnOn(); onChange(kind, v) },
                    modifier = Modifier.testTag(PRINTER_ALERT_TAG + kind.wire),
                )
            }
        }
    }
}

/** New printer alerts while the app is open (iPhone): one card each, with a way to the Printer page and a way to dismiss. */
@Composable
fun PrinterAlertBanners(alerts: List<PrinterAlert>, onOpenPrinter: () -> Unit, onDismiss: (PrinterAlert) -> Unit, modifier: Modifier = Modifier) {
    if (alerts.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        alerts.forEach { a ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth().testTag(PRINTER_BANNER_TAG)) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(a.title, style = MaterialTheme.typography.bodyMedium)
                        if (a.text.isNotBlank()) Text(a.text, style = MaterialTheme.typography.bodySmall)
                        Text(alertTime(a.at), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onOpenPrinter) { Text("Printer") }
                    TextButton(onClick = { onDismiss(a) }) { Text("Dismiss") }
                }
            }
        }
    }
}

const val PRINTER_ALERT_TAG = "printer-alert-"
const val PRINTER_BANNER_TAG = "printer-alert-banner"
