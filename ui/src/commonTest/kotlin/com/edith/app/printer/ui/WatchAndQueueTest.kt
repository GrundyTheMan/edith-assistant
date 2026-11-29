package com.edith.app.printer.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.JobQueue
import com.edith.app.printer.feed.PrinterScreenState
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.PrinterWatch
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.printer.feed.WatchLook
import com.edith.app.printer.ui.cards.QueueCard
import com.edith.app.printer.ui.cards.watchWords
import com.edith.app.ui.theme.EdithTheme
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Plan B5 and B6: the print watch line on Status and the queue reminder on the Queue card. */
@OptIn(ExperimentalTestApi::class)
class WatchAndQueueTest {
    private val now = 1_800_000_000_000L

    @Test fun anOlderJarvisSaysNothingAboutTheWatch() = assertNull(watchWords(null, now, TimeZone.UTC))

    @Test fun anOffWatchSaysWhereToSwitchItOn() {
        val w = watchWords(PrinterWatch(on = false), now, TimeZone.UTC)!!
        assertEquals("Print watch is off. Switch it on in Jarvis on the PC.", w.text)
        assertEquals(false, w.problem)
    }

    @Test fun anOnWatchThatHasNotLookedSaysSo() {
        assertEquals("Print watch is on (llava). It has not looked yet.", watchWords(PrinterWatch(true, "llava", null), now, TimeZone.UTC)!!.text)
    }

    @Test fun aLookIsToldWithItsAgeAndReason() {
        val ok = watchWords(PrinterWatch(true, null, WatchLook(now - 5 * 60_000, "ok", "")), now, TimeZone.UTC)!!
        assertEquals(false, ok.problem)
        assertEquals(true, ok.text.contains("all looked fine"), ok.text)
        val bad = watchWords(PrinterWatch(true, "llava", WatchLook(now - 60_000, "problem", "Spaghetti on the bed.")), now, TimeZone.UTC)!!
        assertEquals(true, bad.problem)
        assertEquals(true, bad.text.contains("saw a problem: Spaghetti on the bed."), bad.text)
        assertEquals(true, watchWords(PrinterWatch(true, null, WatchLook(now, "unsure", "")), now, TimeZone.UTC)!!.text.contains("was not sure"))
    }

    private fun page(watch: PrinterWatch?) = PrinterUi(
        PrinterScreenState.Live(StateAnswer(rev = 1, state = PrinterState(connection = Connections.READY)), now, 0), "AD5X", emptySet(), null, now, TimeZone.UTC, watch = watch,
    )

    @Test fun theStatusCardShowsTheWatchLine() = runComposeUiTest {
        setContent { EdithTheme { PrinterContent(page(PrinterWatch(false)), is24Hour = true, a = PrinterActions()) } }
        onNodeWithTag("watch-line").assertIsDisplayed()
        onNodeWithText("Print watch is off. Switch it on in Jarvis on the PC.").assertIsDisplayed()
    }

    @Test fun noWatchInformationShowsNoLine() = runComposeUiTest {
        setContent { EdithTheme { PrinterContent(page(null), is24Hour = true, a = PrinterActions()) } }
        assertEquals(0, onAllNodesWithTag("watch-line").fetchSemanticsNodes().size)
    }

    private val queued = PrinterState(connection = Connections.READY, queue = JobQueue("ready"))

    @Test fun aFutureQueueReminderIsShownAsSetOnThePc() = runComposeUiTest {
        setContent { EdithTheme { QueueCard(queued, now, TimeZone.UTC, null, reminderAt = now + 3_600_000) } }
        onNodeWithTag("queue-reminder").assertIsDisplayed()
    }

    @Test fun aReminderThatIsPastOrAbsentIsNotShown() = runComposeUiTest {
        setContent { EdithTheme { QueueCard(queued, now, TimeZone.UTC, null, reminderAt = now - 1) } }
        assertEquals(0, onAllNodesWithTag("queue-reminder").fetchSemanticsNodes().size)
    }
}
