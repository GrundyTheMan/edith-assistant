package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.CalibrationAnswer
import com.edith.app.printer.feed.CalibrationDriver
import com.edith.app.printer.feed.CalibrationEndstop
import com.edith.app.printer.feed.CalibrationGroup
import com.edith.app.printer.feed.CalibrationMcu
import com.edith.app.printer.feed.CalibrationProbe
import com.edith.app.printer.feed.CalibrationRow
import com.edith.app.printer.feed.CalibrationScrew
import com.edith.app.printer.feed.CalibrationScrews
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.PrintInfo
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterCheck
import com.edith.app.printer.feed.PrinterScreenState
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.PrinterStates
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.printer.ui.cards.CalibrationCard
import com.edith.app.printer.ui.cards.calNumber
import com.edith.app.printer.ui.cards.driverLine
import com.edith.app.printer.ui.cards.mcuLine
import com.edith.app.ui.theme.EdithTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan B1 and B2: the Calibration card and Jarvis's notes, drawn without a view model. */
@OptIn(ExperimentalTestApi::class)
class CalibrationContentTest {
    private val now = 1_800_000_000_000L

    private val calibration = PrinterCalibration(
        probe = CalibrationProbe(lastResult = 0.0125, lastTriggered = false, zOffset = -0.35),
        screws = CalibrationScrews(false, 0.1, listOf(CalibrationScrew("front left", "base", 0.0, true), CalibrationScrew("rear", "CW 01:15", 0.1, false))),
        drivers = listOf(CalibrationDriver("tmc2209 stepper_x", "X", 41.5, 0.8, 0.4, listOf("overtemperature"))),
        endstops = listOf(CalibrationEndstop("X", false), CalibrationEndstop("Y", true)),
        mcus = listOf(CalibrationMcu("Main board", "v0.12", 0.07)),
        unsaved = listOf("probe z_offset"),
        settings = listOf(CalibrationGroup("Motion", listOf(CalibrationRow("Velocity", "300")))),
    )

    @Test fun numbersAreTidy() {
        assertEquals("0.1", calNumber(0.10000000149))
        assertEquals("42", calNumber(41.5, 0))
        assertEquals("-0.35", calNumber(-0.35))
        assertEquals("7", calNumber(7.0))
        assertEquals("7", calNumber(0.07 * 100, 0))
    }

    @Test fun driverAndBoardLinesSayWhatWasRead() {
        assertEquals("42 °C · run 0.8 A · hold 0.4 A", driverLine(calibration.drivers.single()))
        assertEquals("no reading", driverLine(CalibrationDriver("x", "X")))
        assertEquals("v0.12 · 7% busy", mcuLine(calibration.mcus.single()))
    }

    @Test fun beforeAnyReadingItOffersRead() = runComposeUiTest {
        var asked: Boolean? = null
        setContent { EdithTheme { CalibrationCard(CalibrationUi(), onRead = { asked = it }) } }
        onNodeWithText("Read").performClick()
        assertEquals(false, asked)
    }

    @Test fun aReadingShowsEverySectionAndTheFaultInWords() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(CalibrationUi(answer = CalibrationAnswer(calibration)), onRead = {}) } }
        onNodeWithText("Read again").assertIsDisplayed()
        onNodeWithText("Waiting for SAVE_CONFIG: probe z_offset").assertIsDisplayed()
        onNodeWithText("Probe").assertIsDisplayed()
        onNodeWithText("-0.35 mm").assertIsDisplayed()
        onNodeWithText("Bed screws").assertIsDisplayed()
        // The raw "CW 01:15" is now said as the turn to make (plan B1).
        onNodeWithText("turn clockwise one full turn and a quarter turn", substring = true).assertIsDisplayed()
        onNodeWithText("Stepper drivers").assertIsDisplayed()
        onNodeWithText("X: overtemperature").assertIsDisplayed()
        onNodeWithText("triggered").assertIsDisplayed()
        onNodeWithText("Boards").assertIsDisplayed()
        onNodeWithText("Motion").assertIsDisplayed()
        onNodeWithText("300").assertIsDisplayed()
    }

    @Test fun aPrinterWithNothingToReportSaysSo() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(CalibrationUi(answer = CalibrationAnswer(PrinterCalibration())), onRead = {}) } }
        onNodeWithText("This printer reported nothing to show here.").assertIsDisplayed()
    }

    @Test fun refusedWhilePrintingOffersReadAnywayWhichForces() = runComposeUiTest {
        var asked: Boolean? = null
        val ui = CalibrationUi(error = "Not while printing: the printer would stop answering for several seconds.", refused = true)
        setContent { EdithTheme { CalibrationCard(ui, onRead = { asked = it }) } }
        onNodeWithTag("calibration-error").assertIsDisplayed()
        onNodeWithText("Read anyway").performClick()
        assertEquals(true, asked)
    }

    @Test fun anErrorThatIsNotARefusalOffersNoForce() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(CalibrationUi(error = "Jarvis can't reach the printer.", refused = false), onRead = {}) } }
        assertEquals(0, onAllNodesWithTag("calibration-force").fetchSemanticsNodes().size)
    }

    @Test fun whileReadingTheButtonWaits() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(CalibrationUi(loading = true), onRead = {}) } }
        onNodeWithTag("calibration-read").assertIsNotEnabled()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.page(state: PrinterState, checks: ChecksUi) = setContent {
        val ui = PrinterUi(PrinterScreenState.Live(StateAnswer(rev = 1, state = state), now, 0), "AD5X", emptySet(), null, now, TimeZone.UTC)
        EdithTheme { PrinterContent(ui, is24Hour = true, a = PrinterActions(), cards = CardsUi(checks = checks)) }
    }

    @Test fun anIdlePrinterShowsJarvisNotesWarningsMarked() = runComposeUiTest {
        page(PrinterState(connection = Connections.READY), ChecksUi(listOf(PrinterCheck("warn", "The filament sensor is off."), PrinterCheck("info", "No bed mesh is in use."))))
        onNodeWithText("Look first: The filament sensor is off.").assertIsDisplayed()
        onNodeWithText("No bed mesh is in use.").assertIsDisplayed()
    }

    @Test fun aPrintingPrinterShowsNoNotes() = runComposeUiTest {
        page(PrinterState(connection = Connections.READY, print = PrintInfo(PrinterStates.PRINTING, title = "Cube")), ChecksUi(listOf(PrinterCheck("warn", "The filament sensor is off."))))
        assertEquals(0, onAllNodesWithTag("printer-checks").fetchSemanticsNodes().size)
    }
}
