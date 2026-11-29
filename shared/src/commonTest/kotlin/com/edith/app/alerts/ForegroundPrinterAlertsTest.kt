package com.edith.app.alerts

import com.edith.app.core.time.Clock
import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.feed.EventsAnswer
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.FeedEvent
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.SharedPrinter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** Printer alerts while the iPhone app is open (plan A4): nothing before a kind is on, nothing old, then banners. */
@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundPrinterAlertsTest {
    private object FixedClock : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000_000L)
        override fun zone(): TimeZone = TimeZone.UTC
    }

    private val routes = FakePrinterRoutes()
    private val prefs = MemoryAlertPrefs()
    private fun event(seq: Long, kind: String) = FeedEvent(seq = seq, time = seq, kind = kind, title = "T$seq")

    @Test fun `nothing is asked while no printer alert is on`() = runTest {
        val alerts = ForegroundPrinterAlerts(PrinterAlertWatcher(FakePrinterFeed(PrinterAccess.Ready(routes, SharedPrinter())), FixedClock), prefs, backgroundScope)
        alerts.start()
        runCurrent()
        assertEquals(emptyList(), routes.eventsAsked)
        assertEquals(emptyList(), alerts.banners.value)
    }

    @Test fun `a new event becomes a banner and an old one does not`() = runTest {
        var seq = 10L
        var fresh = emptyList<FeedEvent>()
        routes.eventsAnswer = { _, _ -> FeedResult.Ok(EventsAnswer(seq, fresh)) }
        prefs.setPrinter(PrinterAlertKind.Finished, true)
        val alerts = ForegroundPrinterAlerts(PrinterAlertWatcher(FakePrinterFeed(PrinterAccess.Ready(routes, SharedPrinter())), FixedClock), prefs, backgroundScope)
        alerts.start()
        runCurrent()
        assertEquals(emptyList(), alerts.banners.value, "the first look only learns")
        seq = 11L
        fresh = listOf(event(11, "finished"), event(11, "failed"))   // a failed print is not switched on
        advanceTimeBy(PrinterAlertWatcher.PAUSE_MS + 1)
        runCurrent()
        assertEquals(listOf(11L), alerts.banners.value.map { it.seq })
        alerts.dismissAll()
        assertEquals(emptyList(), alerts.banners.value)
    }
}
