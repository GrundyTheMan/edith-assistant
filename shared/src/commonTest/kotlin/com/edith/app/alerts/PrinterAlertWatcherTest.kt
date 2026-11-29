package com.edith.app.alerts

import com.edith.app.core.time.Clock
import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.feed.EventsAnswer
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.FeedEvent
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.SharedPrinter
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Plan A4: which of Jarvis's printer events become alerts, and when the next look is due. */
class PrinterAlertWatcherTest {
    private class FakeClock(var ms: Long = 1_000_000_000L) : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(ms)
        override fun zone(): TimeZone = TimeZone.UTC
    }

    private val routes = FakePrinterRoutes()
    private val clock = FakeClock()
    private val ready = PrinterAccess.Ready(routes, SharedPrinter(name = "AD5X", control = true))
    private fun watcher(feed: FakePrinterFeed = FakePrinterFeed(ready)) = PrinterAlertWatcher(feed, clock)
    private fun event(seq: Long, kind: String = "finished", title: String = "Print finished", text: String = "", picture: String? = null) =
        FeedEvent(seq = seq, time = 5_000 + seq, kind = kind, title = title, text = text, picture = picture)
    private fun says(seq: Long, vararg e: FeedEvent) { routes.eventsAnswer = { _, _ -> FeedResult.Ok(EventsAnswer(seq, e.toList())) } }
    private val all = PrinterAlertKind.entries.toSet()

    @Test fun `the first look only learns where the counter is`() = runTest {
        says(40, event(38), event(40))
        val round = watcher().check(all)
        assertEquals(emptyList(), round.alerts)
        assertEquals(listOf<Pair<Long?, Int>>(null to 0), routes.eventsAsked)
    }

    @Test fun `later looks ask after the counter and hold for Jarvis`() = runTest {
        val w = watcher()
        says(40)
        w.check(all)
        says(41, event(41, "failed", "Print failed", "Cube failed after 5m."))
        val round = w.check(all)
        assertEquals(40L to PrinterAlertWatcher.WAIT_S, routes.eventsAsked.last())
        assertEquals(1, round.alerts.size)
        val a = round.alerts.single()
        assertEquals(PrinterAlertKind.Failed, a.kind)
        assertEquals("Print failed", a.title)
        assertEquals("Cube failed after 5m.", a.text)
        assertEquals("printer:41", a.key)
    }

    @Test fun `an event is announced once`() = runTest {
        val w = watcher()
        says(40)
        w.check(all)
        says(41, event(41))
        assertEquals(1, w.check(all).alerts.size)
        says(41, event(41))   // Jarvis answers with the same event again
        assertEquals(0, w.check(all).alerts.size)
    }

    @Test fun `a kind that is off is not announced but the counter moves on`() = runTest {
        val w = watcher()
        says(40)
        w.check(setOf(PrinterAlertKind.Failed))
        says(41, event(41, "finished"))
        assertEquals(0, w.check(setOf(PrinterAlertKind.Failed)).alerts.size)
        says(41, event(41, "finished"))
        assertEquals(0, w.check(all).alerts.size, "switching it on later does not announce the past")
        assertEquals(41L, routes.eventsAsked.last().first)
    }

    @Test fun `every kind of Jarvis is known and unknown ones are ignored`() = runTest {
        val w = watcher()
        says(0)
        w.check(all)
        PrinterAlertKind.entries.forEachIndexed { i, k ->
            says(i + 1L, event(i + 1L, k.wire))
            assertEquals(listOf(k), w.check(all).alerts.map { it.kind })
        }
        says(99, event(99, "something-new"))
        assertEquals(emptyList(), w.check(all).alerts)
    }

    @Test fun `a picture id and a missing title come through`() = runTest {
        val w = watcher()
        says(0)
        w.check(all)
        says(2, event(1, "watch-problem", title = "", picture = "12"), event(2, "finished", picture = ""))
        val alerts = w.check(all).alerts
        assertEquals("Print watch saw a problem", alerts[0].title)
        assertEquals("12", alerts[0].picture)
        assertNull(alerts[1].picture, "a blank picture is none")
    }

    @Test fun `at most five alerts per look and they are the newest`() = runTest {
        val w = watcher()
        says(0)
        w.check(all)
        says(8, *(1L..8L).map { event(it) }.toTypedArray())
        assertEquals(listOf(4L, 5L, 6L, 7L, 8L), w.check(all).alerts.map { it.seq })
    }

    @Test fun `a counter that goes backwards is learned again`() = runTest {
        val w = watcher()
        says(5000)
        w.check(all)
        says(10, event(9), event(10))   // Jarvis restarted with a smaller counter
        assertEquals(0, w.check(all).alerts.size)
        says(11, event(11))
        assertEquals(1, w.check(all).alerts.size)
    }

    @Test fun `a failed look waits longer each time and a good one starts again`() = runTest {
        val w = watcher()
        routes.eventsAnswer = { _, _ -> FeedResult.Unreachable }
        val waits = (1..8).map { w.check(all).nextInMs }
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 80_000L, 160_000L, 300_000L, 300_000L), waits)
        says(1)
        assertEquals(PrinterAlertWatcher.PAUSE_MS, w.check(all).nextInMs)
        routes.eventsAnswer = { _, _ -> FeedResult.Unreachable }
        assertEquals(5_000L, w.check(all).nextInMs)
    }

    @Test fun `with no printer to ask it waits and backs off`() = runTest {
        val w = watcher(FakePrinterFeed(PrinterAccess.NotShared))
        val round = w.check(all)
        assertEquals(emptyList(), round.alerts)
        assertEquals(5_000L, round.nextInMs)
        assertEquals(10_000L, w.check(all).nextInMs)
        assertTrue(routes.eventsAsked.isEmpty())
    }

    @Test fun `Jarvis is asked about the printer again only now and then`() = runTest {
        val feed = FakePrinterFeed(ready)
        val w = watcher(feed)
        says(1)
        w.check(all)
        w.check(all)
        assertEquals(1, feed.calls)
        clock.ms += 11 * 60_000L
        w.check(all)
        assertEquals(2, feed.calls)
    }

    @Test fun `the kept picture is fetched by its id`() = runTest {
        val w = watcher()
        says(1)
        w.check(all)
        assertEquals(listOf<Byte>(7, 7), w.picture("12")?.toList())
        assertEquals(listOf("12"), routes.pictureIds)
        routes.pictureAnswer = { FeedResult.Err(404, "NOT_FOUND", "gone", "") }
        assertNull(w.picture("13"))
    }

    @Test fun `every kind has its own channel and wire name`() {
        assertEquals(PrinterAlertKind.entries.size, PrinterAlertKind.entries.map { it.channelId }.toSet().size)
        assertEquals(PrinterAlertKind.entries.size, PrinterAlertKind.entries.map { it.wire }.toSet().size)
        assertEquals("printer:bed-cool", PrinterAlertKind.BedCool.pushKind)
        assertEquals(PrinterAlertKind.QueueReminder, PrinterAlertKind.of("queue-reminder"))
        assertNull(PrinterAlertKind.of("nope"))
    }
}
