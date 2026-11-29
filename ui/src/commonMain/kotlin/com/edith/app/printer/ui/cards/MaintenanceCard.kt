package com.edith.app.printer.ui.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.printer.feed.MaintenanceStatus
import com.edith.app.printer.feed.TrackingInput
import com.edith.app.printer.ui.TrackingUi

/** The words for one upkeep job's standing, as the PC page says them (print hours, not days). */
internal fun maintenanceWords(m: MaintenanceStatus): String = when (m.state) {
    "new" -> "Not tracked yet: press Done after the next time you do it, and Jarvis starts counting print hours (every ${calNumber(m.everyHours, 0)} h)."
    "due" -> "Due: ${calNumber(-(m.hoursLeft ?: 0.0), 0)} print hours overdue (every ${calNumber(m.everyHours, 0)} h)."
    "soon" -> "Due soon: ${calNumber(m.hoursLeft ?: 0.0, 0)} print hours left (every ${calNumber(m.everyHours, 0)} h)."
    else -> "${calNumber(m.hoursLeft ?: 0.0, 0)} print hours left (every ${calNumber(m.everyHours, 0)} h)."
}

/**
 * The Maintenance card (plan B3, Jarvis spec 16.3): upkeep jobs counted in print hours, with Done, and the prices behind the cost of each print. Jarvis counts and keeps everything;
 * a phone Jarvis lets control may press Done and change prices and intervals (the owner's decision, 28 November). Nothing here moves or heats the printer.
 */
@Composable
internal fun MaintenanceCard(tracking: TrackingUi, mayEdit: Boolean, onDone: (String) -> Unit, onSaveCosts: (com.edith.app.printer.feed.PrinterCosts) -> Unit, onSaveIntervals: (Map<String, Double>) -> Unit, onClearError: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val answer = tracking.answer
    // The editor closes when a save worked.
    LaunchedEffect(tracking.saved) { if (tracking.saved > 0) editing = false }
    Column(Modifier.testTag("maintenance-card"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (answer == null) {
            if (tracking.loading) CircularProgressIndicator(strokeWidth = 2.dp)
            tracking.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("maintenance-error")) }
            return@Column
        }
        answer.maintenance.forEach { m ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.testTag("maintenance-${m.id}")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (mayEdit) OutlinedButton(onClick = { onDone(m.id) }, enabled = !tracking.saving, modifier = Modifier.testTag("maintenance-done-${m.id}")) { Text("Done") }
                }
                Text(m.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    maintenanceWords(m), style = MaterialTheme.typography.bodySmall,
                    color = when (m.state) { "due" -> MaterialTheme.colorScheme.error; "soon" -> MaterialTheme.colorScheme.tertiary; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                )
            }
        }
        val costs = answer.tracking.costs
        val rollPrice = costs?.rollPrice
        Text(
            if (costs != null && rollPrice != null) "A roll costs ${TrackingInput.price(rollPrice, costs.currency)}${costs.kwhPrice?.let { ", electricity ${TrackingInput.price(it, costs.currency)} a kWh" }.orEmpty()}."
            else "No prices set: prints show no cost.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("maintenance-prices"),
        )
        answer.tracking.queueReminderAt?.let { Text("Queue reminder set on the PC.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (!mayEdit) Text("This phone may only look. To change prices or press Done, allow it to control the printer in Jarvis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        tracking.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("maintenance-error")) }
        if (mayEdit) OutlinedButton(onClick = { editing = true }, modifier = Modifier.testTag("maintenance-edit")) { Text("Prices and intervals") }
    }
    if (editing && answer != null) {
        TrackingEditor(tracking, onSaveCosts, onSaveIntervals, onClose = { editing = false; onClearError() })
    }
}

/** One dialog for the prices and the hours between jobs; each is saved on its own so a mistake in one never blocks the other. */
@Composable
private fun TrackingEditor(tracking: TrackingUi, onSaveCosts: (com.edith.app.printer.feed.PrinterCosts) -> Unit, onSaveIntervals: (Map<String, Double>) -> Unit, onClose: () -> Unit) {
    val answer = checkNotNull(tracking.answer)
    var form by remember { mutableStateOf(TrackingInput.form(answer.tracking.costs)) }
    val hours = remember { answer.maintenance.associate { it.id to mutableStateOf(calNumber(it.everyHours, 0)) } }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Prices and intervals") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState()).testTag("tracking-editor")) {
                Text("Prices (leave a field empty to leave it unset)", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(form.rollPrice, { form = form.copy(rollPrice = it) }, label = { Text("Roll price") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("edit-roll-price"))
                OutlinedTextField(form.rollGrams, { form = form.copy(rollGrams = it) }, label = { Text("Roll weight (g)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("edit-roll-grams"))
                OutlinedTextField(form.watts, { form = form.copy(watts = it) }, label = { Text("Average power while printing (W)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("edit-watts"))
                OutlinedTextField(form.kwhPrice, { form = form.copy(kwhPrice = it) }, label = { Text("Electricity price per kWh") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("edit-kwh"))
                OutlinedTextField(form.currency, { form = form.copy(currency = it) }, label = { Text("Currency sign") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("edit-currency"))
                Button(
                    onClick = {
                        when (val p = TrackingInput.costs(form)) {
                            is TrackingInput.Parsed.Ok -> { problem = null; onSaveCosts(p.value) }
                            is TrackingInput.Parsed.Problem -> problem = p.words
                        }
                    },
                    enabled = !tracking.saving, modifier = Modifier.testTag("save-costs"),
                ) { Text("Save prices") }
                Text("Print hours between jobs", style = MaterialTheme.typography.labelLarge)
                answer.maintenance.forEach { m ->
                    val field = hours.getValue(m.id)
                    OutlinedTextField(field.value, { field.value = it }, label = { Text(m.label) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("edit-hours-${m.id}"))
                }
                Button(
                    onClick = {
                        val parsed = answer.maintenance.map { m -> m to TrackingInput.hours(hours.getValue(m.id).value, m.label) }
                        val bad = parsed.map { it.second }.filterIsInstance<TrackingInput.Parsed.Problem>().firstOrNull()
                        if (bad != null) { problem = bad.words; return@Button }
                        problem = null
                        onSaveIntervals(parsed.associate { (m, p) -> m.id to (p as TrackingInput.Parsed.Ok).value })
                    },
                    enabled = !tracking.saving, modifier = Modifier.testTag("save-hours"),
                ) {
                    if (tracking.saving) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                    Text("Save intervals")
                }
                (problem ?: tracking.error)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("tracking-problem")) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.testTag("tracking-close")) { Text("Close") } },
    )
}
