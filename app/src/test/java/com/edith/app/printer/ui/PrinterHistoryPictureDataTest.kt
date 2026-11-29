package com.edith.app.printer.ui

import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.MemoryPrinterPrefs
import com.edith.app.printer.PrinterCards
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.EventsAnswer
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.FeedEvent
import com.edith.app.printer.feed.HistoryAnswer
import com.edith.app.printer.feed.HistoryJob
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterSession
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.SharedPrinter
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plan B4: History rows get the picture Jarvis kept for the print, found through its events, fetched only when asked and never kept. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterHistoryPictureDataTest {
    private val clock = FakeClock()
    private class Rig(val routes: FakePrinterRoutes, val data: PrinterCardData)

    private fun TestScope.rig(): Rig {
        val routes = FakePrinterRoutes()
        val session = PrinterSession(FakePrinterFeed(PrinterAccess.Ready(routes, SharedPrinter(name = "AD5X"))), clock, backgroundScope as CoroutineScope)
        val data = PrinterCardData(session, MemoryPrinterPrefs(), backgroundScope as CoroutineScope)
        session.attach(); runCurrent()
        routes.say(StateAnswer(rev = 1, epoch = 1, state = PrinterState(connection = Connections.READY))); runCurrent()
        routes.historyAnswer = { FeedResult.Ok(HistoryAnswer(jobs = listOf(HistoryJob(id = "a", title = "Cube", end = 1_000_000), HistoryJob(id = "b", title = "Old", end = 9_000_000_000)))) }
        routes.eventsAnswer = { _, _ -> FeedResult.Ok(EventsAnswer(events = listOf(FeedEvent(seq = 1, time = 1_060_000, kind = "finished", picture = "41")))) }
        return Rig(routes, data)
    }

    @Test fun `opening History finds the pictures of the jobs that have one`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        assertEquals(mapOf("a" to "41"), r.data.ui.value.history.pictures)
        assertEquals("the events are read whole and without waiting", listOf<Pair<Long?, Int>>(null to 0), r.routes.eventsAsked)
        assertTrue("no picture is fetched until asked", r.routes.pictureIds.isEmpty())
    }

    @Test fun `asking for a picture fetches it and closing drops it`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.pictureAnswer = { FeedResult.Ok(byteArrayOf(1, 2, 3)) }
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        r.data.showHistoryPicture("a"); runCurrent()
        assertEquals(listOf("41"), r.routes.pictureIds)
        val shown = r.data.ui.value.history.shown!!
        assertEquals("Cube", shown.title)
        assertArrayEquals(byteArrayOf(1, 2, 3), shown.bytes)
        assertFalse(shown.loading)
        r.data.closeHistoryPicture()
        assertNull(r.data.ui.value.history.shown)
    }

    @Test fun `a picture Jarvis no longer keeps says so`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.pictureAnswer = { FeedResult.Err(404, "NOT_FOUND", "That picture isn't kept.", "") }
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        r.data.showHistoryPicture("a"); runCurrent()
        assertEquals("Jarvis no longer keeps this picture.", r.data.ui.value.history.shown?.error)
        assertNull(r.data.ui.value.history.shown?.bytes)
    }

    @Test fun `a job without a picture asks for nothing`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        r.data.showHistoryPicture("b"); runCurrent()
        assertNull(r.data.ui.value.history.shown)
        assertTrue(r.routes.pictureIds.isEmpty())
    }

    @Test fun `events that cannot be read only mean no pictures and the history stays`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.eventsAnswer = { _, _ -> FeedResult.Err(502, "PRINTER_UNREACHABLE", "x", "") }
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        assertEquals(2, r.data.ui.value.history.jobs.size)
        assertTrue(r.data.ui.value.history.pictures.isEmpty())
        assertNull(r.data.ui.value.history.error)
    }

    @Test fun `leaving the page closes an open picture`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        r.data.showHistoryPicture("a"); runCurrent()
        assertNotNull(r.data.ui.value.history.shown)
        r.data.detached()
        assertNull(r.data.ui.value.history.shown)
    }
}
