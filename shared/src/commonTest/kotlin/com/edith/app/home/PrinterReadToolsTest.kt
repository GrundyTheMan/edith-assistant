package com.edith.app.home

import com.edith.app.core.dispatchers.AppDispatchers
import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.feed.CalibrationAnswer
import com.edith.app.printer.feed.CalibrationDriver
import com.edith.app.printer.feed.CalibrationScrew
import com.edith.app.printer.feed.CalibrationScrews
import com.edith.app.printer.feed.ChecksAnswer
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.HistoryAnswer
import com.edith.app.printer.feed.HistoryJob
import com.edith.app.printer.feed.HistoryTotals
import com.edith.app.printer.feed.Insights
import com.edith.app.printer.feed.MaintenanceStatus
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterCheck
import com.edith.app.printer.feed.PrinterCosts
import com.edith.app.printer.feed.PrinterTracking
import com.edith.app.printer.feed.PrinterWords
import com.edith.app.printer.feed.SharedPrinter
import com.edith.app.printer.feed.TrackingAnswer
import com.edith.app.settings.Settings
import com.edith.app.testing.FakeClock
import com.edith.app.tools.framework.ToolArgs
import com.edith.app.tools.framework.ToolContext
import com.edith.app.tools.framework.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Plan B7: `printer_history` and `printer_calibration`, read-only through Jarvis. */
class PrinterReadToolsTest {
    private val ctx = ToolContext(FakeClock(), Settings(), AppDispatchers(Dispatchers.Unconfined, Dispatchers.Unconfined, Dispatchers.Unconfined))
    private val routes = FakePrinterRoutes()
    private val ready = PrinterAccess.Ready(routes, SharedPrinter(name = "AD5X"))
    private val now = 10_000_000L

    private fun history(feed: PrinterAccess = ready, shared: Boolean = true) = PrinterHistoryTool(FakePrinterFeed(feed), { shared }, { TimeZone.UTC }, { now })
    private fun calibration(feed: PrinterAccess = ready) = PrinterCalibrationTool(FakePrinterFeed(feed)) { true }
    private fun noArgs(t: com.edith.app.tools.framework.Tool) = ToolArgs(buildJsonObject { }, t.spec)
    private fun ok(r: ToolResult) = (r as ToolResult.Ok).text
    private fun err(r: ToolResult) = (r as ToolResult.Error).text

    private val jobs = listOf(
        HistoryJob("1", "cube.gcode", "Cube", "completed", now - 3_600_000, null, 1800.0, 12_000.0, "completed", 1.5),
        HistoryJob("2", "vase.gcode", "", "cancelled", now - 7_200_000, null, 60.0, 100.0, "cancelled"),
    )

    @Test fun `history says how each print ended and what it cost`() = runTest {
        routes.historyAnswer = { FeedResult.Ok(HistoryAnswer(jobs, HistoryTotals(2, 7200.0, 12_100.0, 1800.0))) }
        routes.trackingAnswer = FeedResult.Ok(
            TrackingAnswer(tracking = PrinterTracking(costs = PrinterCosts(rollPrice = 24.0, currency = "€")), insights = Insights(finished = 2, rate = 0.5, lost = listOf(jobs[1]))),
        )
        val text = ok(history().execute(noArgs(history()), ctx))
        assertTrue(text.contains("- Cube: completed"), text)
        assertTrue(text.contains("cost €1.50"), text)
        assertTrue(text.contains("- vase.gcode: cancelled"), text)
        assertTrue(text.contains("50 % completed"), text)
        assertTrue(text.contains("Did not complete: vase.gcode (cancelled)."), text)
        assertTrue(text.contains("No upkeep is due."), text)
    }

    @Test fun `history names the upkeep that is due or near`() = runTest {
        routes.historyAnswer = { FeedResult.Ok(HistoryAnswer(jobs)) }
        routes.trackingAnswer = FeedResult.Ok(
            TrackingAnswer(
                maintenance = listOf(
                    MaintenanceStatus("bed", "Print bed", "", 100.0, "due", 112.0, -12.0),
                    MaintenanceStatus("belts", "Belts", "", 500.0, "soon", 460.0, 40.0),
                    MaintenanceStatus("nozzle", "Nozzle", "", 200.0, "ok", 10.0, 190.0),
                    MaintenanceStatus("rods", "Rods", "", 200.0, "new"),
                ),
            ),
        )
        val text = ok(history().execute(noArgs(history()), ctx))
        assertTrue(text.contains("Upkeep due: Print bed (12 print hours overdue)."), text)
        assertTrue(text.contains("Upkeep soon: Belts (40 print hours left)."), text)
        assertFalse(text.contains("Nozzle"), text)
        assertFalse(text.contains("Rods"), text)
    }

    @Test fun `history still answers when Jarvis has no tracking yet`() = runTest {
        routes.historyAnswer = { FeedResult.Ok(HistoryAnswer(jobs)) }
        routes.trackingAnswer = FeedResult.Err(404, "NOT_FOUND", "x", "")
        val text = ok(history().execute(noArgs(history()), ctx))
        assertTrue(text.contains("- Cube: completed"), text)
        assertFalse(text.contains("upkeep", ignoreCase = true), text)
    }

    @Test fun `history with no prints says so`() = runTest {
        assertTrue(ok(history().execute(noArgs(history()), ctx)).contains("No prints yet."))
    }

    @Test fun `no Jarvis or an unshared printer or a Jarvis that is away are told in words`() = runTest {
        assertTrue(err(history(PrinterAccess.NoJarvis).execute(noArgs(history()), ctx)).contains("hasn't paired"))
        assertEquals(PrinterWords.NOT_SHARED, err(history(PrinterAccess.NotShared).execute(noArgs(history()), ctx)))
        assertEquals("Jarvis is off.", err(calibration(PrinterAccess.Away("Jarvis is off.")).execute(noArgs(calibration()), ctx)))
    }

    @Test fun `a failing history read is Jarvis's words`() = runTest {
        routes.historyAnswer = { FeedResult.Unreachable }
        assertEquals(PrinterWords.UNREACHABLE, err(history().execute(noArgs(history()), ctx)))
    }

    @Test fun `the tools are offered only while Jarvis shares the printer`() {
        assertFalse(history(shared = false).offered())
        assertTrue(history().offered())
        assertEquals("printer_history", history().spec.name)
        assertEquals("printer_calibration", calibration().spec.name)
    }

    @Test fun `calibration summarises the probe and screws and drivers and Jarvis notes`() = runTest {
        routes.calibrationAnswer = FeedResult.Ok(
            CalibrationAnswer(
                PrinterCalibration(
                    probe = com.edith.app.printer.feed.CalibrationProbe(zOffset = -0.35),
                    screws = CalibrationScrews(false, 0.1, listOf(CalibrationScrew("rear", "CW 01:15", 0.1, false))),
                    drivers = listOf(CalibrationDriver("tmc2209 stepper_x", "X", faults = listOf("overtemperature"))),
                    unsaved = listOf("probe z_offset"),
                ),
            ),
        )
        routes.checksAnswer = FeedResult.Ok(ChecksAnswer(listOf(PrinterCheck("warn", "The filament sensor is off.")), "A restart forgets the live Z offset."))
        val text = ok(calibration().execute(noArgs(calibration()), ctx))
        assertTrue(text.contains("Probe: Z offset -0.35 mm."), text)
        assertTrue(text.contains("rear CW 01:15"), text)
        assertTrue(text.contains("Stepper driver X: overtemperature."), text)
        assertTrue(text.contains("Waiting for SAVE_CONFIG: probe z_offset."), text)
        assertTrue(text.contains("Check: The filament sensor is off."), text)
        assertTrue(text.contains("A restart forgets the live Z offset."), text)
    }

    @Test fun `calibration refused while a print runs is Jarvis's reason and never forced`() = runTest {
        var forced = false
        routes.calibrationAnswer = FeedResult.Err(422, "REFUSED", "Not while printing: the printer would stop answering for several seconds.", "")
        val t = calibration()
        val r = err(t.execute(noArgs(t), ctx))
        assertTrue(r.contains("Not while printing"), r)
        assertFalse(forced)
    }

    @Test fun `calibration with no faults says so`() = runTest {
        routes.calibrationAnswer = FeedResult.Ok(CalibrationAnswer(PrinterCalibration(drivers = listOf(CalibrationDriver("tmc2209 stepper_x", "X")))))
        val t = calibration()
        assertTrue(ok(t.execute(noArgs(t), ctx)).contains("No stepper driver reports a fault."))
    }
}
