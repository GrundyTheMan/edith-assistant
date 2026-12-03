package com.edith.app.printer.ui

import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.MemoryPrinterPrefs
import com.edith.app.printer.PrinterCards
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterSession
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.SharedPrinter
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.printer.feed.WatchReview
import com.edith.app.printer.feed.WatchReviewsAnswer
import com.edith.app.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Print watch card (spec 16.10): the review history is read when the card opens, the newest pictures at once and the rest on a tap; an old Jarvis is a note, not an error. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterWatchDataTest {
    private val clock = FakeClock()
    private class Rig(val routes: FakePrinterRoutes, val data: PrinterCardData)

    private fun TestScope.rig(): Rig {
        val routes = FakePrinterRoutes()
        val session = PrinterSession(FakePrinterFeed(PrinterAccess.Ready(routes, SharedPrinter(name = "AD5X"))), clock, backgroundScope as CoroutineScope)
        val data = PrinterCardData(session, MemoryPrinterPrefs(), backgroundScope as CoroutineScope)
        session.attach(); runCurrent()
        routes.say(StateAnswer(rev = 1, epoch = 1, state = PrinterState(connection = Connections.READY))); runCurrent()
        return Rig(routes, data)
    }

    private fun review(seq: Long, picture: String?) = WatchReview(seq = seq, at = 1_000_000 + seq, status = if (seq == 3L) "problem" else "ok", reason = "r$seq", picture = picture)

    @Test fun `opening the card reads the reviews and the pictures of the newest four`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.watchReviewsAnswer = FeedResult.Ok(WatchReviewsAnswer(seq = 6, reviews = (1L..6L).map { review(it, "p$it") }))
        r.data.visible(PrinterCards.WATCH, true); runCurrent()
        val ui = r.data.ui.value.watch
        assertEquals(6, ui.reviews?.size)
        assertEquals(setOf("p6", "p5", "p4", "p3"), ui.pictures.keys)
        assertFalse(ui.loading)
    }

    @Test fun `a review's picture is read when it is tapped, once`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.watchReviewsAnswer = FeedResult.Ok(WatchReviewsAnswer(reviews = (1L..6L).map { review(it, "p$it") }))
        r.data.visible(PrinterCards.WATCH, true); runCurrent()
        r.data.loadWatchPicture("p1"); runCurrent()
        r.data.loadWatchPicture("p1"); runCurrent()
        assertTrue("p1" in r.data.ui.value.watch.pictures)
        assertEquals(1, r.routes.pictureIds.count { it == "p1" })
    }

    @Test fun `a Jarvis without the history is a note and not an error`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.watchReviewsAnswer = FeedResult.Err(404, "NOT_FOUND", "No such route.", "")
        r.data.visible(PrinterCards.WATCH, true); runCurrent()
        val ui = r.data.ui.value.watch
        assertTrue(ui.notServed)
        assertNull(ui.error)
    }

    @Test fun `a Jarvis that cannot be reached says so`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        r.routes.watchReviewsAnswer = FeedResult.Unreachable
        r.data.visible(PrinterCards.WATCH, true); runCurrent()
        assertNotNull(r.data.ui.value.watch.error)
        assertFalse(r.data.ui.value.watch.notServed)
    }
}
