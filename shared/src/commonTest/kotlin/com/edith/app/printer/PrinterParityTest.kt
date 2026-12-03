package com.edith.app.printer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The standing parity check (plan C1): "if Jarvis's Printer page can do it, Edith can". Jarvis lists every channel the page calls in `printerChannels`
 * (`src/shared/channels/printer.ts`) and classifies each in `src/main/feed/printerParity.ts`. This table is Edith's side of the same list: for each channel,
 * where in Edith it lives. Edith cannot read Jarvis's source from a test, so **when Jarvis adds a channel its PR classifies it there, and the matching Edith
 * change adds a line here** (`docs/design/printer-parity-plan.md`, part "Keeping parity"). A line that names a card Edith does not have, a card nothing claims,
 * or a channel claimed as PC-only without being on the agreed list fails this test.
 */
class PrinterParityTest {
    private sealed interface Way {
        /** Edith does it on this Printer-page card. */
        data class Card(val id: String, val route: String) : Way
        /** Edith does it somewhere that is not one card (the Controls bar, the alerts watcher, the shared entry). */
        data class Feature(val name: String, val route: String) : Way
        /** Nothing is sent to Jarvis: a preference, or saving a file to the phone. */
        data class PhoneLocal(val where: String) : Way
        /** The PC's own setup, deliberately not reachable from a phone. */
        data object PcOnly : Way
    }

    /** Jarvis's `printerChannels` as of 29 November 2026 (Jarvis `origin/main` through PR 58), plus `watchReviews` (spec 16.10, not built on the Jarvis side yet), each with how Edith does it. */
    private val table: Map<String, Way> = mapOf(
        "config" to Way.Feature("shared entry", "GET /v1/shared"),
        "setConfig" to Way.Card(PrinterCards.TEMPERATURES, "POST /v1/printer/settings"),
        "forget" to Way.PcOnly,
        "setCamera" to Way.PhoneLocal(PrinterCards.CAMERA),
        "setAlerts" to Way.PhoneLocal("Settings, printer alerts"),
        "setTracking" to Way.Card(PrinterCards.MAINTENANCE, "POST /v1/printer/tracking"),
        "setWatchSettings" to Way.PcOnly,
        "watchView" to Way.PcOnly,
        "watchNow" to Way.PcOnly,
        "test" to Way.PcOnly,
        "watch" to Way.Card(PrinterCards.STATUS, "GET /v1/printer/state"),
        "state" to Way.Card(PrinterCards.STATUS, "GET /v1/printer/state"),
        "arm" to Way.Feature("controls", "POST /v1/printer/controls"),
        "disarm" to Way.Feature("controls", "POST /v1/printer/controls"),
        "armState" to Way.Feature("controls", "GET /v1/printer/state"),
        "command" to Way.Feature("controls", "POST /v1/printer/command"),
        "files" to Way.Card(PrinterCards.FILES, "GET /v1/printer/files"),
        "fileDetail" to Way.Card(PrinterCards.FILES, "GET /v1/printer/files/detail"),
        "history" to Way.Card(PrinterCards.HISTORY, "GET /v1/printer/history"),
        "macros" to Way.Card(PrinterCards.MACROS, "GET /v1/printer/macros"),
        "calibration" to Way.Card(PrinterCards.CALIBRATION, "GET /v1/printer/calibration"),
        "console" to Way.Card(PrinterCards.CONSOLE, "GET /v1/printer/console"),
        "temperatures" to Way.Card(PrinterCards.TEMPERATURES, "GET /v1/printer/temperatures"),
        "finalPicture" to Way.Card(PrinterCards.HISTORY, "GET /v1/printer/pictures/{id}"),
        "visionModels" to Way.PcOnly,
        "startCamera" to Way.Card(PrinterCards.CAMERA, "GET /v1/printer/camera/{id}/stream"),
        "stopCamera" to Way.Card(PrinterCards.CAMERA, "GET /v1/printer/camera/{id}/stream"),
        "snapshot" to Way.Card(PrinterCards.CAMERA, "GET /v1/printer/camera/{id}/snapshot"),
        "saveSnapshot" to Way.PhoneLocal(PrinterCards.CAMERA),
        "upload" to Way.Card(PrinterCards.FILES, "POST /v1/printer/files/upload"),
        "recordings" to Way.Card(PrinterCards.RECORDINGS, "GET /v1/printer/recordings"),
        "recordingInfo" to Way.Card(PrinterCards.RECORDINGS, "GET /v1/printer/recordings/info"),
        "recordingVideo" to Way.Card(PrinterCards.RECORDINGS, "GET /v1/printer/recordings/video"),
        "saveRecording" to Way.PhoneLocal(PrinterCards.RECORDINGS),
        "recordingSsh" to Way.PcOnly,
        "recordingSshKey" to Way.PcOnly,
        "recordingSshTest" to Way.PcOnly,
        "watchReviews" to Way.Card(PrinterCards.WATCH, "GET /v1/printer/watch/reviews"),
    )

    /** Cards Edith has that no single Jarvis channel names: they draw the live state, or are built from several reads. */
    private val cardsWithoutOwnChannel = setOf(
        PrinterCards.TOOLHEAD, PrinterCards.FANS, PrinterCards.LIMITS, PrinterCards.SENSORS, PrinterCards.SLOTS, PrinterCards.OBJECTS,
        PrinterCards.QUEUE, PrinterCards.MESH, PrinterCards.SYSTEM,
    )

    /** What is PC-only is a decision of the owner and Jarvis's spec (part 5 of the plan), not something to grow by accident. */
    private val agreedPcOnly = setOf("forget", "setWatchSettings", "watchView", "watchNow", "test", "visionModels", "recordingSsh", "recordingSshKey", "recordingSshTest")

    /** Copied from Jarvis's `printerChannels`; a Jarvis PR that adds or removes one changes this list in the matching Edith PR. */
    private val jarvisChannels = (
        "arm armState calibration command config console disarm fileDetail files finalPicture forget history macros recordingInfo recordingSsh recordingSshKey recordingSshTest " +
            "recordingVideo recordings saveRecording saveSnapshot setAlerts setCamera setConfig setTracking setWatchSettings snapshot startCamera state stopCamera temperatures test " +
            "upload visionModels watch watchNow watchReviews watchView"
        ).split(' ').toSet()

    @Test fun `every channel Jarvis lists is classified in Edith and nothing else is`() {
        assertEquals(38, jarvisChannels.size)
        assertEquals(jarvisChannels, table.keys)
    }

    @Test fun `each card a channel names is a card Edith has`() {
        val cards = table.values.mapNotNull { (it as? Way.Card)?.id } + table.values.mapNotNull { (it as? Way.PhoneLocal)?.where }.filter { it in PrinterCards.ALL }
        for (c in cards) assertTrue(c in PrinterCards.ALL, "$c is not one of the Printer page's cards")
    }

    @Test fun `every card is either claimed by a channel or on the list of cards drawn from the live state`() {
        val claimed = table.values.mapNotNull { (it as? Way.Card)?.id }.toSet() + table.values.mapNotNull { (it as? Way.PhoneLocal)?.where }.toSet()
        for (c in PrinterCards.ALL) assertTrue(c in claimed || c in cardsWithoutOwnChannel, "card $c is not claimed by any Jarvis channel and not listed as drawn from the live state")
        for (c in cardsWithoutOwnChannel) assertTrue(c in PrinterCards.ALL, "$c is listed but is not a card")
        for (c in cardsWithoutOwnChannel) assertTrue(c !in claimed, "$c is claimed by a channel and so should not be in the list of unclaimed cards")
    }

    @Test fun `only the agreed channels are PC-only`() {
        val pcOnly = table.filterValues { it == Way.PcOnly }.keys
        assertEquals(agreedPcOnly, pcOnly)
    }

    @Test fun `every route a channel names is a printer or shared route of the feed`() {
        for ((name, way) in table) {
            val route = (way as? Way.Card)?.route ?: (way as? Way.Feature)?.route ?: continue
            val (method, path) = route.split(' ').let { it[0] to it[1] }
            assertTrue(method == "GET" || method == "POST", "$name: $route")
            assertTrue(path.startsWith("/v1/printer/") || path == "/v1/shared", "$name: $route")
        }
    }
}
