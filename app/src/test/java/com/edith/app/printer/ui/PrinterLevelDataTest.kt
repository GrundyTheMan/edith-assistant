package com.edith.app.printer.ui

import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.MemoryPrinterPrefs
import com.edith.app.printer.feed.CalibrationAnswer
import com.edith.app.printer.feed.CalibrationScrew
import com.edith.app.printer.feed.CalibrationScrews
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.LevelCheck
import com.edith.app.printer.feed.PrintInfo
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterCommand
import com.edith.app.printer.feed.PrinterSession
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.SharedPrinter
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan B1: a bed check the phone started is read when the printer stops being busy, kept in the history, and never read twice. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterLevelDataTest {
    private val clock = FakeClock()

    private class Rig(val routes: FakePrinterRoutes, val data: PrinterCardData, val prefs: MemoryPrinterPrefs)

    private fun TestScope.rig(): Rig {
        val routes = FakePrinterRoutes()
        val prefs = MemoryPrinterPrefs()
        val session = PrinterSession(FakePrinterFeed(PrinterAccess.Ready(routes, SharedPrinter(name = "AD5X"))), clock, backgroundScope as CoroutineScope)
        val data = PrinterCardData(session, prefs, backgroundScope as CoroutineScope, nowMs = { 5_000_000L })
        session.attach()
        runCurrent()
        return Rig(routes, data, prefs).also { say(it, 1, busy = false) }
    }

    private fun TestScope.say(r: Rig, rev: Long, busy: Boolean) {
        r.routes.say(StateAnswer(rev = rev, epoch = 1, state = PrinterState(connection = Connections.READY, print = PrintInfo(busy = busy))))
        runCurrent()
    }

    private fun screws(z2: Double, cached: Long? = null) = FeedResult.Ok(
        CalibrationAnswer(
            PrinterCalibration(screws = CalibrationScrews(screws = listOf(CalibrationScrew("front_left", "base", 1.0, isBase = true), CalibrationScrew("front_right", "CW 00:15", z2)))),
            cachedAt = cached,
        ),
    )

    private val check = PrinterCommand.Macro("SCREWS_TILT_CALCULATE")

    @Test fun `a check is read when the printer stops being busy and its spread is kept`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.calibrationAnswer = { screws(1.2) }
        r.data.commandSent(check)
        assertTrue(r.data.ui.value.calibration.checking)
        say(r, 2, busy = true)
        assertTrue("still probing", r.data.ui.value.calibration.checking)
        assertEquals(0, r.routes.calibrationForce.size)
        say(r, 3, busy = false)
        assertFalse(r.data.ui.value.calibration.checking)
        assertEquals(listOf(false), r.routes.calibrationForce)
        assertEquals(listOf(LevelCheck(5_000_000L, 0.2)), r.prefs.levelChecks.first())
        assertEquals(listOf(LevelCheck(5_000_000L, 0.2)), r.data.ui.value.calibration.checks)
    }

    @Test fun `a check that never looked busy is read after a wait`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.calibrationAnswer = { screws(1.1) }
        r.data.commandSent(check)
        advanceTimeBy(PrinterCardData.LEVEL_WAIT_MS - 1); runCurrent()
        assertTrue(r.data.ui.value.calibration.checking)
        advanceTimeBy(2); runCurrent()
        assertFalse(r.data.ui.value.calibration.checking)
        assertEquals(1, r.prefs.levelChecks.first().size)
    }

    @Test fun `a kept earlier reading is shown but not recorded as a result`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.calibrationAnswer = { screws(1.3, cached = 4) }
        r.data.commandSent(check)
        say(r, 2, busy = true); say(r, 3, busy = false)
        assertEquals(emptyList<LevelCheck>(), r.prefs.levelChecks.first())
        assertEquals(1, r.data.ui.value.calibration.answer?.calibration?.screws?.screws?.count { it.isBase })
    }

    @Test fun `another macro does not start a check and a plain read is never recorded`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.calibrationAnswer = { screws(1.2) }
        r.data.commandSent(PrinterCommand.Macro("CLEAN_NOZZLE"))
        assertFalse(r.data.ui.value.calibration.checking)
        r.data.loadCalibration(force = false); runCurrent()
        assertEquals(emptyList<LevelCheck>(), r.prefs.levelChecks.first())
    }

    @Test fun `leaving the page ends a check in progress`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.data.commandSent(check)
        r.data.detached()
        assertFalse(r.data.ui.value.calibration.checking)
    }
}
