package com.edith.app.printer.ui.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.edith.app.printer.feed.BedLeveling
import com.edith.app.printer.feed.PrinterCommand
import com.edith.app.printer.feed.CalibrationDriver
import com.edith.app.printer.feed.CalibrationMcu
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterCheck
import com.edith.app.printer.ui.CalibrationUi
import kotlin.math.roundToLong

/** Numbers as the page shows them: at most [places] decimals, none left over ("0.1", not "0.10000000149"). */
internal fun calNumber(v: Double, places: Int = 3): String {
    var scale = 1L
    repeat(places) { scale *= 10 }
    val r = (v * scale).roundToLong().toDouble() / scale
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}

/** One line for a stepper driver: its name, then what it reports; a fault comes first and in the error colour. */
internal fun driverLine(d: CalibrationDriver): String = buildList {
    d.temperature?.let { add("${calNumber(it, 0)} °C") }
    d.runCurrent?.let { add("run ${calNumber(it, 2)} A") }
    d.holdCurrent?.let { add("hold ${calNumber(it, 2)} A") }
}.joinToString(" · ").ifEmpty { "no reading" }

internal fun mcuLine(m: CalibrationMcu): String = buildList {
    m.version?.let { add(it) }
    m.load?.let { add("${calNumber(it * 100, 0)}% busy") }
}.joinToString(" · ").ifEmpty { "no reading" }

/**
 * The Calibration card (plan B1, Jarvis spec 16.1): the probe, the bed screws, the stepper drivers, the endstops, the boards and the tuning values as Jarvis read them from
 * the printer. Read-only; nothing here moves or changes the printer. It is read when the card opens and again on Read again; while a print runs Jarvis refuses (reading the
 * drivers costs the printer a little), and then Read anyway asks for it.
 */
@Composable
internal fun CalibrationCard(ui: CalibrationUi, onRead: (force: Boolean) -> Unit, ctx: ControlsCtx? = null) {
    Column(Modifier.testTag("calibration-card"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val answer = ui.answer
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { onRead(false) }, enabled = !ui.loading, modifier = Modifier.testTag("calibration-read")) { Text(if (answer == null) "Read" else "Read again") }
            if (ui.loading) CircularProgressIndicator(Modifier.padding(start = 4.dp), strokeWidth = 2.dp)
            if (answer?.cachedAt != null) Text("Kept reading, asked a moment ago", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ui.error?.let { why ->
            Text(why, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("calibration-error"))
            if (ui.refused) OutlinedButton(onClick = { onRead(true) }, enabled = !ui.loading, modifier = Modifier.testTag("calibration-force")) { Text("Read anyway") }
        }
        if (answer == null) {
            if (ui.error == null && !ui.loading) Text("Reads the probe, the bed screws, the stepper drivers and the tuning values from the printer.", style = MaterialTheme.typography.bodySmall)
        } else {
            CalibrationBody(answer.calibration, ui, ctx)
        }
        // The helper is offered even before a first reading or when the printer has not reported its screws yet: the check is what produces them.
        if (answer != null && answer.calibration.screws == null) Section("Bed screws") { BedHelper(null, ui, ctx) }
    }
}

@Composable
private fun CalibrationBody(c: PrinterCalibration, ui: CalibrationUi, ctx: ControlsCtx?) {
    val empty = c.probe == null && c.screws == null && c.drivers.isEmpty() && c.endstops.isEmpty() && c.mcus.isEmpty() && c.settings.isEmpty() && c.unsaved.isEmpty()
    if (empty) { Text("This printer reported nothing to show here.", style = MaterialTheme.typography.bodyMedium); return }
    if (c.unsaved.isNotEmpty()) {
        Text("Waiting for SAVE_CONFIG: ${c.unsaved.joinToString(", ")}", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("calibration-unsaved"))
    }
    c.probe?.let { p ->
        Section("Probe") {
            p.lastResult?.let { Line("Last probe", "${calNumber(it)} mm") }
            p.zOffset?.let { Line("Z offset", "${calNumber(it)} mm") }
            p.lastTriggered?.let { Line("Triggered now", if (it) "yes" else "no") }
            if (c.manualProbeActive) Line("Paper test", "running")
        }
    }
    c.screws?.let { s ->
        Section("Bed screws") {
            if (s.error) Text("The last bed check failed.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            s.maxDeviation?.let { Line("Worst difference", "${calNumber(it)} mm") }
            BedHelper(s, ui, ctx)
        }
    }
    if (c.drivers.isNotEmpty()) {
        Section("Stepper drivers") {
            c.drivers.forEach { d ->
                Line(d.label, driverLine(d))
                d.faults.forEach { Text("${d.label}: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("calibration-fault")) }
            }
        }
    }
    if (c.endstops.isNotEmpty()) Section("Endstops") { c.endstops.forEach { Line(it.axis, if (it.triggered) "triggered" else "open") } }
    if (c.mcus.isNotEmpty()) Section("Boards") { c.mcus.forEach { Line(it.name, mcuLine(it)) } }
    c.settings.forEach { g -> Section(g.title) { g.rows.forEach { Line(it.label, it.value) } } }
}

/**
 * The bed-leveling helper (plan B1, Jarvis part 14 PR H). "Check the bed screws" runs Klipper's `SCREWS_TILT_CALCULATE` through the macro command: the printer homes and
 * probes the bed, so Jarvis asks for a yes (the confirm sheet), Controls must be on, and not while printing. When the check ends the result is read and each screw gets its
 * turn in words; the worst spread of each check is kept on this phone (last 20) to show whether it is getting better. A look-only phone sees the turns but no button.
 */
@Composable
private fun BedHelper(screws: com.edith.app.printer.feed.CalibrationScrews?, ui: CalibrationUi, ctx: ControlsCtx?) {
    val steps = screws?.let { BedLeveling.steps(it.screws) }.orEmpty()
    val print = ctx?.ui?.state?.print
    val printing = print != null && (print.state == "printing" || print.state == "paused" || print.busy)
    Column(Modifier.testTag("bed-helper"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (ctx != null && ctx.mayControl) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CmdButton(
                    if (ui.checking) "Checking…" else "Check the bed screws",
                    PrinterCommand.Macro(BedLeveling.MACRO).takeUnless { printing || ui.checking }, ctx, tag = "level-check",
                )
                if (ui.checking) Text("The printer is probing the bed. The result shows when it has finished.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("level-checking"))
            }
            if (printing) Text("Not while a print is running.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("level-printing"))
            else WhyOff(ctx)
            Refusal(ctx, "macro:${BedLeveling.MACRO}")
            Text("The printer homes and probes the bed: keep the bed clear.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (screws == null || screws.screws.isEmpty()) {
            Text("Not checked yet.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("level-none"))
        } else {
            steps.forEach { s ->
                Line(s.name.replace('_', ' '), s.text, modifier = Modifier.testTag(if (s.turn) "screw-turn" else "screw-leave"), strong = s.turn)
            }
            Text(BedLeveling.words(ui.checks, steps), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("level-words"))
            if (ui.checks.size >= 2) {
                Text(
                    "Spread of the last checks: " + ui.checks.takeLast(5).joinToString(", ") { BedLeveling.num(it.spread) } + " mm",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("level-history"),
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        content()
    }
}

@Composable
private fun Line(label: String, value: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = if (strong) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(2f))
    }
}

/**
 * Jarvis's notes for an idle printer (plan B2, spec 16.2): warnings in the error colour, then plain notes. They only inform: Edith does not port the rules and nothing here
 * stops a command. [extra] is one more line, e.g. what a restart would throw away.
 */
@Composable
internal fun ChecksList(checks: List<PrinterCheck>, extra: String? = null, modifier: Modifier = Modifier) {
    if (checks.isEmpty() && extra == null) return
    Column(modifier.testTag("printer-checks"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        checks.forEach { c ->
            Text(
                (if (c.isWarning) "Look first: " else "") + c.text,
                style = MaterialTheme.typography.bodySmall,
                color = if (c.isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(if (c.isWarning) "check-warn" else "check-info"),
            )
        }
        extra?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.testTag("check-restart")) }
    }
}

/**
 * The print watch's line on the Status card (plan B5, spec 16.5): whether it is on and what it last saw. Turning it on or off, the model and the interval stay on the PC. Null from a
 * Jarvis that does not say. [problem] makes the line stand out when the last look found something.
 */
internal data class WatchWords(val text: String, val problem: Boolean)

internal fun watchWords(watch: com.edith.app.printer.feed.PrinterWatch?, nowMs: Long, zone: kotlinx.datetime.TimeZone): WatchWords? {
    watch ?: return null
    if (!watch.on) return WatchWords("Print watch is off. Switch it on in Jarvis on the PC.", false)
    val model = watch.model?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
    val look = watch.lastLook ?: return WatchWords("Print watch is on$model. It has not looked yet.", false)
    val ago = com.edith.app.printer.feed.PrinterFormat.age(look.at, nowMs, zone)
    val saw = when (look.status) {
        "ok" -> "all looked fine"
        "problem" -> "saw a problem"
        else -> "was not sure"
    }
    val reason = look.reason.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
    return WatchWords("Print watch is on$model. Last look $ago $saw$reason", look.status == "problem")
}

@Composable
internal fun WatchLine(watch: com.edith.app.printer.feed.PrinterWatch?, nowMs: Long, zone: kotlinx.datetime.TimeZone) {
    val w = watchWords(watch, nowMs, zone) ?: return
    Text(
        w.text, style = MaterialTheme.typography.bodySmall,
        color = if (w.problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag("watch-line"),
    )
}
