package com.edith.app.home

import com.edith.app.core.time.SystemClock
import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterFeedSource
import com.edith.app.printer.feed.PrinterFormat
import com.edith.app.printer.feed.PrinterWords
import com.edith.app.printer.feed.TrackingAnswer
import com.edith.app.printer.feed.TrackingInput
import com.edith.app.tools.framework.Tool
import com.edith.app.tools.framework.ToolArgs
import com.edith.app.tools.framework.ToolContext
import com.edith.app.tools.framework.ToolResult
import com.edith.app.tools.framework.ToolSpec

/** What a read-only printer tool needs from Jarvis: the routes, or the words that say why not. */
private suspend fun routesOrWhy(feed: PrinterFeedSource): Pair<com.edith.app.printer.feed.PrinterRoutes?, String> = when (val a = feed.access()) {
    PrinterAccess.NoJarvis -> null to "The owner hasn't paired Edith with Jarvis, so she can't reach the printer away from home."
    PrinterAccess.NotShared -> null to PrinterWords.NOT_SHARED
    is PrinterAccess.Away -> null to a.why
    is PrinterAccess.Ready -> a.api to ""
}

/**
 * `printer_history()` (plan B7): how the owner's recent prints ended and what they cost, and which upkeep jobs are due, all counted by Jarvis (spec 16.3). Read-only, through Jarvis,
 * so it works away from home. Offered only while the paired Jarvis shares the printer.
 */
class PrinterHistoryTool(
    private val feed: PrinterFeedSource,
    private val shared: () -> Boolean,
    private val zone: () -> kotlinx.datetime.TimeZone = { SystemClock.zone() },
    private val now: () -> Long = { SystemClock.now().toEpochMilliseconds() },
) : Tool {
    override val spec = ToolSpec(
        "printer_history",
        "The owner's recent 3D prints: how each ended, what it cost, how many completed, and which printer upkeep jobs (nozzle, bed, rods, belts, fans) are due. " +
            "Use it for \"how did my last print go?\", \"how much did that cost?\" or \"is any maintenance due?\".",
        emptyList(),
    )
    override val statusLabel = "Looking at the print history…"
    override val displayName = "printer"
    override fun offered(): Boolean = shared()

    override suspend fun execute(args: ToolArgs, ctx: ToolContext): ToolResult {
        val (routes, why) = routesOrWhy(feed)
        routes ?: return ToolResult.Error(why)
        val history = when (val h = routes.history(0)) {
            is FeedResult.Ok -> h.value
            else -> return ToolResult.Error(PrinterWords.forFailure(h))
        }
        val tracking = (routes.tracking() as? FeedResult.Ok)?.value   // older Jarvis: no costs or upkeep, the history still answers
        val currency = tracking?.tracking?.costs?.currency
        val lines = buildList {
            history.totals?.let { add("In total: ${it.jobs} prints, ${PrinterFormat.duration(it.printTime)} of printing, ${PrinterFormat.filament(it.filamentUsed)} of filament.") }
            val z = zone()
            val t = now()
            val recent = history.jobs.take(RECENT)
            if (recent.isEmpty()) add("No prints yet.")
            recent.forEach { j ->
                val cost = j.cost?.let { ", cost ${TrackingInput.money(it, currency)}" }.orEmpty()
                add("- ${j.title.ifBlank { j.filename }}: ${j.status.replace('_', ' ')}, ${PrinterFormat.age(j.start, t, z)}, ${PrinterFormat.duration(j.printDuration)}$cost")
            }
            tracking?.let { addAll(insightLines(it)); addAll(upkeepLines(it)) }
        }
        return ToolResult.Ok(lines.joinToString("\n"))
    }

    private fun insightLines(t: TrackingAnswer): List<String> {
        val i = t.insights
        val rate = i.rate ?: return emptyList()
        return listOf("Of the ${i.finished} prints that ended, ${PrinterFormat.percent(rate)} completed.") +
            i.lost.take(3).map { "Did not complete: ${it.title.ifBlank { it.filename }} (${it.status.replace('_', ' ')})." }
    }

    private fun upkeepLines(t: TrackingAnswer): List<String> {
        val needing = t.maintenance.filter { it.state == "due" || it.state == "soon" }
        if (needing.isEmpty()) return listOf("No upkeep is due.")
        return needing.map { m ->
            val left = m.hoursLeft ?: 0.0
            if (m.state == "due") "Upkeep due: ${m.label} (${kotlin.math.abs(left).toLong()} print hours overdue)." else "Upkeep soon: ${m.label} (${left.toLong()} print hours left)."
        }
    }

    companion object { const val RECENT = 8 }
}

/**
 * `printer_calibration()` (plan B7): the printer's probe, bed screws, stepper drivers and Jarvis's notes before a print, read through Jarvis (spec 16.1 and 16.2). Read-only. Jarvis refuses it
 * while a print runs; the tool says so and does not force it (reading the drivers costs the printer a little).
 */
class PrinterCalibrationTool(private val feed: PrinterFeedSource, private val shared: () -> Boolean) : Tool {
    override val spec = ToolSpec(
        "printer_calibration",
        "The 3D printer's calibration as Jarvis reads it: the probe and Z offset, bed screw adjustments, stepper driver faults, changes waiting for SAVE_CONFIG, and Jarvis's notes to check before a print. " +
            "Read-only. Not available while a print is running.",
        emptyList(),
    )
    override val statusLabel = "Reading the printer's calibration…"
    override val displayName = "printer"
    override fun offered(): Boolean = shared()

    override suspend fun execute(args: ToolArgs, ctx: ToolContext): ToolResult {
        val (routes, why) = routesOrWhy(feed)
        routes ?: return ToolResult.Error(why)
        val c = when (val r = routes.calibration(force = false)) {
            is FeedResult.Ok -> r.value.calibration
            else -> return ToolResult.Error(PrinterWords.forFailure(r))
        }
        val checks = (routes.checks(false) as? FeedResult.Ok)?.value
        val lines = summary(c) + checks?.checks?.map { (if (it.isWarning) "Check: " else "Note: ") + it.text }.orEmpty() + listOfNotNull(checks?.restartNote)
        return ToolResult.Ok(lines.ifEmpty { listOf("The printer reported nothing to show.") }.joinToString("\n"))
    }

    internal fun summary(c: PrinterCalibration): List<String> = buildList {
        c.probe?.let { p ->
            val parts = listOfNotNull(p.zOffset?.let { "Z offset ${it} mm" }, p.lastResult?.let { "last probe $it mm" })
            if (parts.isNotEmpty()) add("Probe: ${parts.joinToString(", ")}.")
        }
        c.screws?.let { s ->
            add(if (s.error) "The last bed check failed." else "Bed screws (worst difference ${s.maxDeviation ?: 0.0} mm): " + s.screws.joinToString("; ") { "${it.name} ${it.adjust}" } + ".")
        }
        c.drivers.filter { it.faults.isNotEmpty() }.forEach { add("Stepper driver ${it.label}: ${it.faults.joinToString(", ")}.") }
        if (c.drivers.isNotEmpty() && c.drivers.all { it.faults.isEmpty() }) add("No stepper driver reports a fault.")
        if (c.unsaved.isNotEmpty()) add("Waiting for SAVE_CONFIG: ${c.unsaved.joinToString(", ")}.")
    }
}
