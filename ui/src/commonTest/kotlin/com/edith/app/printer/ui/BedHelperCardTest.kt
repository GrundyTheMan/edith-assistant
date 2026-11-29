package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.CalibrationAnswer
import com.edith.app.printer.feed.CalibrationScrew
import com.edith.app.printer.feed.CalibrationScrews
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.LevelCheck
import com.edith.app.printer.feed.PrintInfo
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterCommand
import com.edith.app.printer.feed.PrinterScreenState
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.printer.ui.cards.CalibrationCard
import com.edith.app.printer.ui.cards.ControlsCtx
import com.edith.app.ui.theme.EdithTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan B1: the bed-leveling helper on the Calibration card: the button, the per-screw turns, the history, and when it is not offered. */
@OptIn(ExperimentalTestApi::class)
class BedHelperCardTest {
    private val now = 1_800_000_000_000L

    private fun ui(print: PrintInfo = PrintInfo()) =
        PrinterUi(PrinterScreenState.Live(StateAnswer(rev = 1, state = PrinterState(connection = Connections.READY, print = print)), now, 0), "AD5X", emptySet(), null, now, kotlinx.datetime.TimeZone.UTC)

    private fun ctx(armed: Boolean = true, may: Boolean = true, print: PrintInfo = PrintInfo(), sent: MutableList<PrinterCommand> = mutableListOf()) =
        ControlsCtx(ui(print), ControlUi(mayControl = may, armed = armed)) { sent += it }

    private val screws = CalibrationScrews(
        maxDeviation = 0.2,
        screws = listOf(CalibrationScrew("front_left", "base", 1.0, isBase = true), CalibrationScrew("front_right", "CW 00:15", 1.2), CalibrationScrew("rear", "CCW 00:02", 1.0)),
    )
    private fun cal(checks: List<LevelCheck> = emptyList(), checking: Boolean = false, withScrews: CalibrationScrews? = screws) =
        CalibrationUi(answer = CalibrationAnswer(PrinterCalibration(screws = withScrews)), checks = checks, checking = checking)

    @Test fun theButtonSendsTheMacroWhenControlsAreOn() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        val c = ctx(sent = sent)
        setContent { EdithTheme { CalibrationCard(cal(), {}, c) } }
        onNodeWithTag("level-check").performClick()
        assertEquals(listOf<PrinterCommand>(PrinterCommand.Macro("SCREWS_TILT_CALCULATE")), sent)
    }

    @Test fun eachScrewShowsItsTurnAndTheBaseAndTinyOnesAreLeftAlone() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(cal(), {}, ctx()) } }
        assertEquals(1, onAllNodesWithTag("screw-turn").fetchSemanticsNodes().size)
        assertEquals(2, onAllNodesWithTag("screw-leave").fetchSemanticsNodes().size)
        onNodeWithTag("level-words").assertIsDisplayed()
    }

    @Test fun withControlsOffTheButtonIsDisabledAndSaysWhy() = runComposeUiTest {
        val sent = mutableListOf<PrinterCommand>()
        setContent { EdithTheme { CalibrationCard(cal(), {}, ctx(armed = false, sent = sent)) } }
        onNodeWithTag("level-check").assertIsNotEnabled()
        onNodeWithTag("why-off").assertIsDisplayed()
        assertEquals(0, sent.size)
    }

    @Test fun whileAPrintRunsTheButtonIsDisabledWithTheReason() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(cal(), {}, ctx(print = PrintInfo(state = "printing"))) } }
        onNodeWithTag("level-check").assertIsNotEnabled()
        onNodeWithTag("level-printing").assertIsDisplayed()
    }

    @Test fun aCheckInProgressSaysSoAndCannotBeStartedAgain() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(cal(checking = true), {}, ctx()) } }
        onNodeWithTag("level-check").assertIsNotEnabled()
        onNodeWithTag("level-checking").assertIsDisplayed()
    }

    @Test fun aLookOnlyPhoneSeesTheTurnsButNoButton() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(cal(), {}, ctx(may = false)) } }
        assertEquals(0, onAllNodesWithTag("level-check").fetchSemanticsNodes().size)
        onNodeWithTag("level-words").assertIsDisplayed()
    }

    @Test fun theHistoryAppearsFromTwoChecksAndTheWordsCompare() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(cal(checks = listOf(LevelCheck(1, 0.4), LevelCheck(2, 0.2))), {}, ctx()) } }
        onNodeWithTag("level-history").assertIsDisplayed()
    }

    @Test fun aPrinterWithNoScrewReadingStillOffersTheCheck() = runComposeUiTest {
        setContent { EdithTheme { CalibrationCard(cal(withScrews = null), {}, ctx()) } }
        onNodeWithTag("level-check").assertIsDisplayed()
        onNodeWithTag("level-none").assertIsDisplayed()
    }
}
