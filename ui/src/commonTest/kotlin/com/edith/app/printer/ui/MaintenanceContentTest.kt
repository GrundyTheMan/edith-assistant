package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.HistoryJob
import com.edith.app.printer.feed.Insights
import com.edith.app.printer.feed.InsightsMonth
import com.edith.app.printer.feed.MaintenanceStatus
import com.edith.app.printer.feed.PrinterCosts
import com.edith.app.printer.feed.PrinterTracking
import com.edith.app.printer.feed.TrackingAnswer
import com.edith.app.printer.ui.cards.HistoryCard
import com.edith.app.printer.ui.cards.MaintenanceCard
import com.edith.app.printer.ui.cards.maintenanceWords
import com.edith.app.ui.theme.EdithTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan B3: the Maintenance card and what History shows about how prints ended and what they cost. */
@OptIn(ExperimentalTestApi::class)
class MaintenanceContentTest {
    private val answer = TrackingAnswer(
        tracking = PrinterTracking(costs = PrinterCosts(rollPrice = 24.5, kwhPrice = 0.15, currency = "€"), queueReminderAt = 5),
        maintenance = listOf(
            MaintenanceStatus("nozzle", "Nozzle", "Clean it", 200.0, "ok", 80.0, 120.0),
            MaintenanceStatus("bed", "Print bed", "Wash it", 100.0, "due", 112.0, -12.0),
            MaintenanceStatus("belts", "Belts", "Check them", 500.0, "soon", 460.0, 40.0),
            MaintenanceStatus("rods", "Rods", "Wipe them", 200.0, "new"),
        ),
    )

    @Test fun jobsAreToldInPrintHours() {
        assertEquals("120 print hours left (every 200 h).", maintenanceWords(answer.maintenance[0]))
        assertEquals("Due: 12 print hours overdue (every 100 h).", maintenanceWords(answer.maintenance[1]))
        assertEquals("Due soon: 40 print hours left (every 500 h).", maintenanceWords(answer.maintenance[2]))
        assertEquals("Not tracked yet: press Done after the next time you do it, and Jarvis starts counting print hours (every 200 h).", maintenanceWords(answer.maintenance[3]))
    }

    @Test fun theCardListsEveryJobAndTheCostLine() = runComposeUiTest {
        setContent { EdithTheme { MaintenanceCard(TrackingUi(answer = answer), mayEdit = true, onDone = {}, onSaveCosts = {}, onSaveIntervals = {}, onClearError = {}) } }
        onNodeWithText("Nozzle").assertIsDisplayed()
        onNodeWithText("Due: 12 print hours overdue (every 100 h).").assertIsDisplayed()
        onNodeWithText("A roll costs €24.50, electricity €0.15 a kWh.").assertIsDisplayed()
        onNodeWithText("Queue reminder set on the PC.").assertIsDisplayed()
    }

    @Test fun doneIsAskedPerJob() = runComposeUiTest {
        var done: String? = null
        setContent { EdithTheme { MaintenanceCard(TrackingUi(answer = answer), mayEdit = true, onDone = { done = it }, onSaveCosts = {}, onSaveIntervals = {}, onClearError = {}) } }
        onNodeWithTag("maintenance-done-bed").performClick()
        assertEquals("bed", done)
    }

    @Test fun aLookOnlyPhoneHasNoButtonsAndSaysWhy() = runComposeUiTest {
        setContent { EdithTheme { MaintenanceCard(TrackingUi(answer = answer), mayEdit = false, onDone = {}, onSaveCosts = {}, onSaveIntervals = {}, onClearError = {}) } }
        assertEquals(0, onAllNodesWithTag("maintenance-done-bed").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithTag("maintenance-edit").fetchSemanticsNodes().size)
        onNodeWithText("This phone may only look", substring = true).assertIsDisplayed()
    }

    @Test fun nothingYetShowsTheReasonJarvisGave() = runComposeUiTest {
        setContent { EdithTheme { MaintenanceCard(TrackingUi(error = "Jarvis can't be reached."), mayEdit = true, onDone = {}, onSaveCosts = {}, onSaveIntervals = {}, onClearError = {}) } }
        onNodeWithText("Jarvis can't be reached.").assertIsDisplayed()
    }

    @Test fun theEditorSavesPricesAndTellsAWrongNumberBeforeSending() = runComposeUiTest {
        var saved: PrinterCosts? = null
        setContent { EdithTheme { MaintenanceCard(TrackingUi(answer = answer), mayEdit = true, onDone = {}, onSaveCosts = { saved = it }, onSaveIntervals = {}, onClearError = {}) } }
        onNodeWithTag("maintenance-edit").performClick()
        onNodeWithTag("edit-roll-price").performTextClearance()
        onNodeWithTag("edit-roll-price").performTextInput("0")
        onNodeWithTag("save-costs").performScrollTo().performClick()
        onNodeWithText("Roll price: use a number above 0 and up to 10000.").performScrollTo().assertIsDisplayed()
        assertEquals(null, saved)
        onNodeWithTag("edit-roll-price").performTextClearance()
        onNodeWithTag("edit-roll-price").performTextInput("30")
        onNodeWithTag("save-costs").performScrollTo().performClick()
        assertEquals(30.0, saved?.rollPrice)
        assertEquals("€", saved?.currency)
        assertEquals(0.15, saved?.kwhPrice)
    }

    @Test fun theEditorSavesTheIntervalsOfEveryJob() = runComposeUiTest {
        var saved: Map<String, Double>? = null
        setContent { EdithTheme { MaintenanceCard(TrackingUi(answer = answer), mayEdit = true, onDone = {}, onSaveCosts = {}, onSaveIntervals = { saved = it }, onClearError = {}) } }
        onNodeWithTag("maintenance-edit").performClick()
        onNodeWithTag("edit-hours-nozzle").performScrollTo().performTextClearance()
        onNodeWithTag("edit-hours-nozzle").performTextInput("150")
        onNodeWithTag("save-hours").performScrollTo().performClick()
        assertEquals(150.0, saved?.get("nozzle"))
        assertEquals(setOf("nozzle", "bed", "belts", "rods"), saved?.keys)
    }

    @Test fun historyShowsTheCostAndHowPrintsEnded() = runComposeUiTest {
        val job = HistoryJob("1", "a.gcode", "Cube", "completed", 1_000, null, 3600.0, 12_000.0, "completed", 1.5)
        val lost = HistoryJob("2", "b.gcode", "Vase", "cancelled", 500)
        val tracking = answer.copy(insights = Insights(9, 0.8889, listOf(InsightsMonth("2026-11", 9, 8)), emptyList(), listOf(lost)))
        setContent { EdithTheme { HistoryCard(HistoryUi(jobs = listOf(job)), 2_000, TimeZone.UTC, {}, tracking) } }
        onNodeWithText("9 prints ended, 89% completed").assertIsDisplayed()
        onNodeWithText("2026-11: 8 of 9 completed").assertIsDisplayed()
        onNodeWithText("Vase: cancelled").assertIsDisplayed()
        onNodeWithText("€1.50", substring = true).assertIsDisplayed()
    }

    @Test fun historyWithNoPricesShowsNoCost() = runComposeUiTest {
        val job = HistoryJob("1", "a.gcode", "Cube", "completed", 1_000, null, 3600.0, 12_000.0)
        setContent { EdithTheme { HistoryCard(HistoryUi(jobs = listOf(job)), 2_000, TimeZone.UTC, {}, null) } }
        assertEquals(0, onAllNodesWithTag("history-insights").fetchSemanticsNodes().size)
        onNodeWithText("Cube").assertIsDisplayed()
    }
}
