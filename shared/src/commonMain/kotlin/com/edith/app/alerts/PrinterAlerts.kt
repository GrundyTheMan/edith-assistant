package com.edith.app.alerts

import com.edith.app.core.time.Clock
import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.feed.FeedEvent
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterFeedSource
import com.edith.app.printer.feed.PrinterRoutes

/**
 * What the 3D printer can tell the phone (plan A4 and B4, spec 6.10 and 16.4). Jarvis decides when each happens; Edith only lists them, words them and lets the owner switch
 * each on. [wire] is Jarvis's `kind` in the events list and, after `printer:`, the kind in the push registration (spec 16.6).
 */
enum class PrinterAlertKind(val wire: String, val label: String, val about: String, val channelId: String, val urgent: Boolean) {
    Finished("finished", "Print finished", "A print finished.", "printer_finished", false),
    Failed("failed", "Print failed", "A print failed.", "printer_failed", true),
    Paused("paused", "Print paused", "A print paused itself.", "printer_paused", false),
    KlipperStopped("klipper-stopped", "Klipper stopped", "Klipper shut down or stopped.", "printer_klipper", true),
    Error("error", "Printer error", "The printer reported an error.", "printer_error", true),
    BedCool("bed-cool", "Bed cooled", "The bed cooled down after a print.", "printer_bed_cool", false),
    Driver("driver", "Stepper driver trouble", "A stepper driver reported a fault.", "printer_driver", false),
    WatchProblem("watch-problem", "Print watch saw a problem", "The print watch thinks something looks wrong.", "printer_watch", true),
    QueueReminder("queue-reminder", "Queue reminder", "It is time to start the print queue.", "printer_queue", false),
    ;

    /** The kind as the push registration spells it. */
    val pushKind: String get() = "printer:$wire"

    companion object {
        fun of(wire: String): PrinterAlertKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** One printer notification to show. [seq] is Jarvis's counter (unique while Jarvis runs); [picture] is the id of a kept picture, if there is one. */
data class PrinterAlert(val seq: Long, val kind: PrinterAlertKind, val title: String, val text: String, val at: Long, val picture: String? = null) {
    /** The id notifications are keyed by, the same one the push uses, so a push and the watcher never show the same event twice. */
    val key: String get() = "printer:$seq"
}

/**
 * Asks Jarvis for new printer events, one look at a time (the Android service and the iPhone's foreground loop call [check] in a loop).
 *
 * - The first good look only **learns** where the counter is; nothing old is announced. A counter that goes backwards (Jarvis restarted with a clock that moved) is learned again.
 * - Events of a kind that is off still move the counter on, so switching a kind on later does not announce the past.
 * - At most [MAX_PER_LOOK] alerts per look (the newest); the rest are dropped.
 * - A look that fails waits 5 s, then twice as long each time, up to 5 minutes, and starts again after a good one. Jarvis holds a good look for up to [WAIT_S] seconds
 *   until something happens, so a loop that calls [check] straight away is not a busy loop.
 */
class PrinterAlertWatcher(
    private val source: PrinterFeedSource,
    private val clock: Clock,
    private val waitS: Int = WAIT_S,
) {
    private var last: Long? = null
    private var failures = 0
    private var routes: PrinterRoutes? = null
    private var routesAt = 0L

    /** [alerts] to show now (oldest first) and how long to wait before the next look. */
    data class Round(val alerts: List<PrinterAlert>, val nextInMs: Long)

    /** Forget where the counter was (the owner switched every printer alert off): switching on again learns afresh. */
    fun reset() {
        last = null
        failures = 0
        routes = null
    }

    suspend fun check(on: Set<PrinterAlertKind>): Round {
        val api = routes(clock.now().toEpochMilliseconds()) ?: return failed()
        val after = last
        return when (val r = api.events(after, if (after == null) 0 else waitS)) {
            is FeedResult.Ok -> {
                failures = 0
                val answer = r.value
                if (after == null || answer.seq < after) {
                    last = answer.seq
                    Round(emptyList(), PAUSE_MS)
                } else {
                    val fresh = answer.events.filter { it.seq > after }
                    last = maxOf(answer.seq, fresh.maxOfOrNull { it.seq } ?: after)
                    Round(fresh.mapNotNull { alert(it, on) }.takeLast(MAX_PER_LOOK), PAUSE_MS)
                }
            }
            else -> { routes = null; failed() }
        }
    }

    /** The kept picture of an event (a notification shows it a moment after the text), or null when Jarvis no longer has it or can't be asked. */
    suspend fun picture(id: String): ByteArray? =
        (routes(clock.now().toEpochMilliseconds())?.picture(id) as? FeedResult.Ok)?.value?.takeIf { it.isNotEmpty() }

    private fun alert(e: FeedEvent, on: Set<PrinterAlertKind>): PrinterAlert? {
        val kind = PrinterAlertKind.of(e.kind)?.takeIf { it in on } ?: return null
        return PrinterAlert(e.seq, kind, e.title.ifBlank { kind.label }, e.text, e.time, e.picture?.takeIf { it.isNotBlank() })
    }

    /** The routes of the paired Jarvis, asked for again every [REASK_MS] and after any failure. Null when there is no printer to ask. */
    private suspend fun routes(now: Long): PrinterRoutes? {
        routes?.takeIf { now - routesAt < REASK_MS }?.let { return it }
        return when (val a = source.access()) {
            is PrinterAccess.Ready -> a.api.also { routes = it; routesAt = now }
            else -> { routes = null; null }
        }
    }

    private fun failed(): Round {
        failures++
        return Round(emptyList(), minOf(FIRST_BACKOFF_MS shl minOf(failures - 1, 10), MAX_BACKOFF_MS))
    }

    companion object {
        /** How long Jarvis may hold a look (its limit is 25). */
        const val WAIT_S = 20
        const val PAUSE_MS = 1_000L
        const val FIRST_BACKOFF_MS = 5_000L
        const val MAX_BACKOFF_MS = 5 * 60_000L
        const val MAX_PER_LOOK = 5
        private const val REASK_MS = 10 * 60_000L
    }
}
