package com.edith.app.printer.ui

import com.edith.app.jarvis.FeedResult
import com.edith.app.printer.MemoryPrinterPrefs
import com.edith.app.printer.PrinterCards
import com.edith.app.printer.feed.CalibrationAnswer
import com.edith.app.printer.feed.Insights
import com.edith.app.printer.feed.MaintenanceStatus
import com.edith.app.printer.feed.PrinterCosts
import com.edith.app.printer.feed.TrackingAnswer
import com.edith.app.printer.feed.TrackingRequest
import com.edith.app.printer.feed.CalibrationMcu
import com.edith.app.printer.feed.ChecksAnswer
import com.edith.app.printer.feed.Connections
import com.edith.app.printer.feed.PrintInfo
import com.edith.app.printer.feed.PrinterCalibration
import com.edith.app.printer.feed.PrinterCheck
import com.edith.app.printer.feed.ConsoleAnswer
import com.edith.app.printer.feed.ConsoleLine
import com.edith.app.printer.feed.FakePrinterFeed
import com.edith.app.printer.feed.FakePrinterRoutes
import com.edith.app.printer.feed.FilesAnswer
import com.edith.app.printer.feed.HistoryAnswer
import com.edith.app.printer.feed.HistoryJob
import com.edith.app.printer.feed.HistoryTotals
import com.edith.app.printer.feed.PrinterAccess
import com.edith.app.printer.feed.PrinterCamera
import com.edith.app.printer.feed.PrinterFile
import com.edith.app.printer.feed.PrinterSession
import com.edith.app.printer.feed.PrinterState
import com.edith.app.printer.feed.SharedPrinter
import com.edith.app.printer.feed.StateAnswer
import com.edith.app.printer.feed.TempSeries
import com.edith.app.printer.feed.Heater
import com.edith.app.testing.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C39 E5: what the cards read from Jarvis, and when. The file list is never asked for before Load files; the camera only while open. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterCardDataTest {
    private val clock = FakeClock()
    private val cameras = listOf(PrinterCamera("video", "Camera"), PrinterCamera("screen", "Printer screen"))

    private class Rig(val routes: FakePrinterRoutes, val session: PrinterSession, val data: PrinterCardData)

    private fun TestScope.rig(prefs: MemoryPrinterPrefs = MemoryPrinterPrefs()): Rig {
        val routes = FakePrinterRoutes()
        val session = PrinterSession(FakePrinterFeed(PrinterAccess.Ready(routes, SharedPrinter(name = "AD5X"))), clock, backgroundScope as CoroutineScope)
        val data = PrinterCardData(session, prefs, backgroundScope as CoroutineScope)
        session.attach()
        return Rig(routes, session, data)
    }

    private fun printerState(connection: String = Connections.READY) = PrinterState(
        connection = connection, cameras = cameras, heaters = listOf(Heater("extruder", "Nozzle", 24.0, 0.0)),
    )

    private fun say(r: Rig, rev: Long, consoleSeq: Long = 0, state: PrinterState = printerState()) {
        r.routes.say(StateAnswer(rev = rev, epoch = 1, state = state, consoleSeq = consoleSeq))
    }

    private fun TestScope.ready(r: Rig, consoleSeq: Long = 0): Rig { runCurrent(); say(r, 1, consoleSeq); runCurrent(); return r }

    // --- Files: nothing until asked ---------------------------------------------------------------------------------

    @Test fun `no file list is requested until Load files, however many cards are open`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        for (card in PrinterCards.ALL) r.data.visible(card, true)
        runCurrent(); advanceTimeBy(30_000)
        assertTrue("no file list was asked for", r.routes.filesFresh.isEmpty())
        assertNull(r.data.ui.value.files.files)
        r.data.detached()
    }

    @Test fun `Load files asks once, and Refresh asks for a fresh list`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.filesAnswer = FeedResult.Ok(FilesAnswer(listOf(PrinterFile("a.gcode", 1, 5, "A", "gcode", true)), cachedAt = 99))
        r.data.loadFiles(fresh = false); runCurrent()
        assertEquals(listOf(false), r.routes.filesFresh)
        assertEquals(1, r.data.ui.value.files.files?.size)
        assertEquals(99L, r.data.ui.value.files.cachedAt)
        r.data.loadFiles(fresh = true); runCurrent()
        assertEquals(listOf(false, true), r.routes.filesFresh)
        r.data.detached()
    }

    @Test fun `a refused listing shows Jarvis's words and leaves the list unset`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.filesAnswer = FeedResult.Err(422, "REFUSED", "Not while printing: the printer would stop answering for several seconds.", "")
        r.data.loadFiles(false); runCurrent()
        assertEquals("Not while printing: the printer would stop answering for several seconds.", r.data.ui.value.files.error)
        assertNull(r.data.ui.value.files.files)
        assertFalse(r.data.ui.value.files.loading)
        r.data.detached()
    }

    @Test fun `opening a file asks for its detail, and closing forgets it`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.data.openFile("a.gcode"); runCurrent()
        assertEquals(listOf("a.gcode"), r.routes.detailPaths)
        assertEquals("a.gcode", r.data.ui.value.files.detailOf)
        r.data.closeFile()
        assertNull(r.data.ui.value.files.detailOf)
        r.data.detached()
    }

    @Test fun `search and the printed-before switch are kept`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.data.setFileQuery("benchy"); r.data.setPrintedOnly(false)
        assertEquals("benchy", r.data.ui.value.files.query)
        assertFalse(r.data.ui.value.files.printedOnly)
        r.data.detached()
    }

    // --- Temperatures, history, console: loaded when opened ----------------------------------------------------------

    @Test fun `the chart is read once when Temperatures opens and then grows with the live answers`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.temperaturesAnswer = FeedResult.Ok(listOf(TempSeries("extruder", "Nozzle", listOf(20.0, 21.0, 22.0))))
        assertEquals("nothing is read before the card opens", 0, r.routes.temperaturesCalls)
        r.data.visible(PrinterCards.TEMPERATURES, true); runCurrent()
        assertEquals(1, r.routes.temperaturesCalls)
        assertEquals(listOf(20.0, 21.0, 22.0), r.data.ui.value.chart.single { it.id == "extruder" }.values)
        r.data.visible(PrinterCards.TEMPERATURES, false); r.data.visible(PrinterCards.TEMPERATURES, true); runCurrent()
        assertEquals("scrolling away and back does not read it again", 1, r.routes.temperaturesCalls)
        say(r, 2); runCurrent()
        assertEquals(4, r.data.ui.value.chart.single { it.id == "extruder" }.values.size)
        r.data.detached()
    }

    @Test fun `after leaving the page the chart is read again, because it has a gap`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.data.visible(PrinterCards.TEMPERATURES, true); runCurrent()
        r.data.detached(); r.data.attached(); runCurrent()
        assertEquals(2, r.routes.temperaturesCalls)
        r.data.detached()
    }

    @Test fun `a legend tap hides a line and another shows it`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.data.toggleSeries("extruder")
        assertEquals(setOf("extruder"), r.data.ui.value.chartHidden)
        r.data.toggleSeries("extruder")
        assertTrue(r.data.ui.value.chartHidden.isEmpty())
        r.data.detached()
    }

    private fun job(n: Int) = HistoryJob("j$n", "f$n.gcode", "Job $n", "completed", start = n.toLong())

    @Test fun `history loads the first 50 when it opens, and More asks for the next page`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.historyAnswer = { start -> FeedResult.Ok(HistoryAnswer((start until start + 50).map(::job), HistoryTotals(jobs = 966))) }
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        assertEquals(listOf(0), r.routes.historyStarts)
        assertEquals(50, r.data.ui.value.history.jobs.size)
        assertTrue(r.data.ui.value.history.more)
        r.data.moreHistory(); runCurrent()
        assertEquals(listOf(0, 50), r.routes.historyStarts)
        assertEquals(100, r.data.ui.value.history.jobs.size)
        assertEquals(966, r.data.ui.value.history.totals?.jobs)
        r.data.detached()
    }

    @Test fun `a short last page means no More`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.historyAnswer = { FeedResult.Ok(HistoryAnswer((0 until 3).map(::job))) }
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        assertFalse(r.data.ui.value.history.more)
        r.data.detached()
    }

    private fun line(seq: Long, text: String) = ConsoleLine(seq, seq, text, "response")

    @Test fun `the console reads 200 lines when it opens and then only the new ones when Jarvis says there are`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig(), consoleSeq = 5)
        r.routes.consoleAnswer = { after -> if (after == null) FeedResult.Ok(ConsoleAnswer((1L..5L).map { line(it, "l$it") }, 5)) else FeedResult.Ok(ConsoleAnswer(listOf(line(6, "l6"), line(7, "l7")), 7)) }
        r.data.visible(PrinterCards.CONSOLE, true); runCurrent()
        assertEquals(listOf<Long?>(null), r.routes.consoleAfters)
        assertEquals(5, r.data.ui.value.console.lines.size)
        advanceTimeBy(60_000); runCurrent()
        assertEquals("no polling: nothing new was announced", listOf<Long?>(null), r.routes.consoleAfters)
        say(r, 2, consoleSeq = 7); runCurrent()
        assertEquals(listOf<Long?>(null, 5L), r.routes.consoleAfters)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L), r.data.ui.value.console.lines.map { it.seq })
        r.data.detached()
    }

    @Test fun `Clear empties the view only and the hide-values switch is remembered`() = runTest(UnconfinedTestDispatcher()) {
        val prefs = MemoryPrinterPrefs()
        val r = ready(rig(prefs), consoleSeq = 1)
        r.routes.consoleAnswer = { FeedResult.Ok(ConsoleAnswer(listOf(line(1, "x")), 1)) }
        r.data.visible(PrinterCards.CONSOLE, true); runCurrent()
        r.data.clearConsole()
        assertTrue(r.data.ui.value.console.lines.isEmpty())
        assertTrue(r.data.ui.value.console.hideValues)
        r.data.setHideValues(false); runCurrent()
        assertFalse(r.data.ui.value.console.hideValues)
        r.data.detached()
    }

    // --- The camera -------------------------------------------------------------------------------------------------

    @Test fun `the camera is asked for every FRAME_MS while its card is open, and not at all before or after`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        advanceTimeBy(5_000); runCurrent()
        assertTrue("closed card: no pictures", r.routes.snapshotIds.isEmpty())
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        assertEquals(1, r.routes.snapshotIds.size)
        advanceTimeBy(3_000); runCurrent()
        assertEquals("the first picture at once, then one every FRAME_MS", 1 + 3_000 / PrinterCardData.FRAME_MS.toInt(), r.routes.snapshotIds.size)
        assertTrue("faster than once a second", PrinterCardData.FRAME_MS < 1_000)
        assertTrue("not faster than Jarvis's 500 ms picture cache and 120 requests a minute allow", PrinterCardData.FRAME_MS >= 600)
        assertEquals(listOf("video"), r.routes.snapshotIds.distinct())
        assertNotNull(r.data.ui.value.camera.frame)
        r.data.visible(PrinterCards.CAMERA, false); runCurrent()
        val after = r.routes.snapshotIds.size
        advanceTimeBy(10_000); runCurrent()
        assertEquals("folding stops it", after, r.routes.snapshotIds.size)
        r.data.detached()
    }

    @Test fun `leaving the page stops the camera too`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        r.data.detached()
        val n = r.routes.snapshotIds.size
        advanceTimeBy(10_000); runCurrent()
        assertEquals(n, r.routes.snapshotIds.size)
    }

    @Test fun `two failed pictures in a row say the camera is offline, and one good one clears it`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        var good = false
        r.routes.snapshotAnswer = { if (good) FeedResult.Ok(byteArrayOf(9)) else FeedResult.Unreachable }
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        assertFalse("one failure is not enough", r.data.ui.value.camera.offline)
        advanceTimeBy(1_000); runCurrent()
        assertTrue(r.data.ui.value.camera.offline)
        good = true
        advanceTimeBy(1_000); runCurrent()
        assertFalse(r.data.ui.value.camera.offline)
        r.data.visible(PrinterCards.CAMERA, false); r.data.detached()
    }

    @Test fun `no pictures are asked for while the printer is not ready`() = runTest(UnconfinedTestDispatcher()) {
        val r = rig()
        runCurrent(); say(r, 1, state = printerState(Connections.UNREACHABLE)); runCurrent()
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        advanceTimeBy(5_000); runCurrent()
        assertTrue(r.routes.snapshotIds.isEmpty())
        r.data.visible(PrinterCards.CAMERA, false); r.data.detached()
    }

    @Test fun `the camera the owner chose is used, and is remembered`() = runTest(UnconfinedTestDispatcher()) {
        val prefs = MemoryPrinterPrefs()
        val r = ready(rig(prefs))
        r.data.chooseCamera("screen"); runCurrent()
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        assertEquals("screen", r.routes.snapshotIds.last())
        assertEquals("screen", r.data.ui.value.camera.cameraId)
        r.data.visible(PrinterCards.CAMERA, false); r.data.detached()
    }

    // --- Calibration and checks (plan B1 and B2) ---------------------------------------------------------------------

    @Test fun `the Calibration card reads once when it opens and keeps what Jarvis said`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.calibrationAnswer = { FeedResult.Ok(CalibrationAnswer(PrinterCalibration(unsaved = listOf("probe z_offset")), cachedAt = 3)) }
        r.data.visible(PrinterCards.CALIBRATION, true); runCurrent()
        assertEquals(listOf(false), r.routes.calibrationForce)
        assertEquals(listOf("probe z_offset"), r.data.ui.value.calibration.answer?.calibration?.unsaved)
        assertEquals(3L, r.data.ui.value.calibration.answer?.cachedAt)
        assertNull(r.data.ui.value.calibration.error)
        r.data.visible(PrinterCards.CALIBRATION, false); r.data.visible(PrinterCards.CALIBRATION, true); runCurrent()
        assertEquals("opening it again does not read again", 1, r.routes.calibrationForce.size)
        r.data.detached()
    }

    @Test fun `Jarvis refusing while a print runs is shown and Read anyway asks with force`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.calibrationAnswer = { force ->
            if (force) FeedResult.Ok(CalibrationAnswer(PrinterCalibration(mcus = listOf(CalibrationMcu("Main board", load = 0.1)))))
            else FeedResult.Err(422, "REFUSED", "Not while printing: the printer would stop answering for several seconds.", "")
        }
        r.data.loadCalibration(force = false); runCurrent()
        assertTrue(r.data.ui.value.calibration.refused)
        assertTrue(r.data.ui.value.calibration.error!!.contains("Not while printing"))
        assertNull(r.data.ui.value.calibration.answer)
        r.data.loadCalibration(force = true); runCurrent()
        assertEquals(listOf(false, true), r.routes.calibrationForce)
        assertFalse(r.data.ui.value.calibration.refused)
        assertNull(r.data.ui.value.calibration.error)
        assertEquals("Main board", r.data.ui.value.calibration.answer?.calibration?.mcus?.single()?.name)
    }

    @Test fun `a printer that does not answer shows the words and no card data`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.calibrationAnswer = { FeedResult.Err(502, "PRINTER_UNREACHABLE", "x", "") }
        r.data.loadCalibration(force = false); runCurrent()
        assertNotNull(r.data.ui.value.calibration.error)
        assertFalse(r.data.ui.value.calibration.refused)
        assertFalse(r.data.ui.value.calibration.loading)
    }

    @Test fun `Jarvis's notes are read when Status opens and again when a print ends`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.checksAnswer = FeedResult.Ok(ChecksAnswer(listOf(PrinterCheck("warn", "The filament sensor is off.")), "A restart forgets the live Z offset."))
        r.data.visible(PrinterCards.STATUS, true); runCurrent()
        assertEquals(1, r.routes.checksCalls)
        assertEquals("The filament sensor is off.", r.data.ui.value.checks.checks.single().text)
        assertEquals("A restart forgets the live Z offset.", r.data.ui.value.checks.restartNote)
        say(r, 2, state = printerState().copy(print = PrintInfo(state = "printing"))); runCurrent()
        assertTrue("none are kept while a print runs", r.data.ui.value.checks.checks.isEmpty())
        say(r, 3, state = printerState().copy(print = PrintInfo(state = "complete"))); runCurrent()
        assertEquals("asked again when the print ended", 2, r.routes.checksCalls)
        assertEquals(1, r.data.ui.value.checks.checks.size)
        r.data.detached()
    }

    @Test fun `a failed checks read leaves the page without notes and says nothing`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.checksAnswer = FeedResult.Unreachable
        r.data.visible(PrinterCards.STATUS, true); runCurrent()
        assertEquals(ChecksUi(), r.data.ui.value.checks)
        r.data.detached()
    }

    // --- Maintenance, prices and outcomes (plan B3) --------------------------------------------------------------------

    private val upkeep = TrackingAnswer(
        maintenance = listOf(MaintenanceStatus("nozzle", "Nozzle", "Clean it", 200.0, "ok", 1.0, 199.0), MaintenanceStatus("bed", "Print bed", "Wash it", 100.0, "new")),
        insights = Insights(finished = 3, rate = 0.67),
    )

    @Test fun `Maintenance and History each read the tracking once`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.trackingAnswer = FeedResult.Ok(upkeep)
        r.data.visible(PrinterCards.MAINTENANCE, true); runCurrent()
        assertEquals(1, r.routes.trackingCalls)
        assertEquals(listOf("ok", "new"), r.data.ui.value.tracking.answer?.maintenance?.map { it.state })
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        assertEquals("History reuses what Maintenance read", 1, r.routes.trackingCalls)
        r.data.detached()
    }

    @Test fun `History alone reads the tracking for its insights`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.trackingAnswer = FeedResult.Ok(upkeep)
        r.data.visible(PrinterCards.HISTORY, true); runCurrent()
        assertEquals(1, r.routes.trackingCalls)
        assertEquals(3, r.data.ui.value.tracking.answer?.insights?.finished)
        r.data.detached()
    }

    @Test fun `Done sends only the job and keeps what Jarvis answers`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.setTrackingAnswer = { FeedResult.Ok(upkeep.copy(maintenance = upkeep.maintenance.map { m -> if (m.id == "bed") m.copy(state = "ok", hoursLeft = 100.0) else m })) }
        r.data.markMaintenanceDone("bed"); runCurrent()
        assertEquals(listOf(TrackingRequest(markDone = "bed")), r.routes.trackingRequests)
        assertEquals("ok", r.data.ui.value.tracking.answer?.maintenance?.last()?.state)
        assertEquals(1, r.data.ui.value.tracking.saved)
        assertFalse(r.data.ui.value.tracking.saving)
    }

    // --- The live stream (spec 6.9) -----------------------------------------------------------------------------------

    @Test fun `the live stream feeds the camera and the snapshots wait while it runs`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.streamFrames = listOf(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3))
        r.routes.streamEnd = FeedResult.Ok(Unit)
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        assertEquals(listOf<Byte>(3), r.data.ui.value.camera.frame?.toList())
        assertEquals(3, r.data.ui.value.camera.number)
        assertTrue("no snapshot was asked for while the stream gave pictures", r.routes.snapshotIds.isEmpty())
        r.data.visible(PrinterCards.CAMERA, false); runCurrent()
    }

    @Test fun `a refused stream falls back to pictures and tries the stream again after a while`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        // The default fake answers the stream with 429 TOO_MANY, as Jarvis does when two views are already open.
        r.data.visible(PrinterCards.CAMERA, true); runCurrent()
        assertEquals(1, r.routes.streamIds.size)
        assertEquals("one picture came the old way at once", 1, r.routes.snapshotIds.size)
        advanceTimeBy(PrinterCardData.FRAME_MS * 10); runCurrent()
        assertEquals("the stream is not asked for on every loop", 1, r.routes.streamIds.size)
        assertTrue(r.routes.snapshotIds.size > 5)
        advanceTimeBy(PrinterCardData.FRAME_MS * (PrinterCardData.STREAM_RETRY_LOOPS + 2)); runCurrent()
        assertTrue("then it is tried again", r.routes.streamIds.size >= 2)
        r.data.visible(PrinterCards.CAMERA, false); runCurrent()
    }

    // --- Recordings (spec 6.11) ---------------------------------------------------------------------------------------

    private val timelapse = com.edith.app.printer.feed.Recording("timelapse/cube.mp4", "cube.mp4", "Cube", size = 48_000_000, time = 1_000)
    private val frameSet = com.edith.app.printer.feed.Recording("camera/jpeg/vase", "vase", "Vase", size = 1_000, time = 500, frames = 120)

    @Test fun `opening Recordings lists them then reads each picture and length except a frame set`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.recordingsAnswer = FeedResult.Ok(com.edith.app.printer.feed.RecordingList(recordings = listOf(timelapse, frameSet)))
        r.routes.recordingInfoAnswer = { FeedResult.Ok(com.edith.app.printer.feed.RecordingInfo("data:image/jpeg;base64,AAAA", 95.0)) }
        r.data.visible(PrinterCards.RECORDINGS, true); runCurrent()
        assertEquals(2, r.data.ui.value.recordings.list?.recordings?.size)
        assertEquals(listOf("timelapse/cube.mp4"), r.routes.recordingInfoPaths)
        assertEquals(95.0, r.data.ui.value.recordings.info.getValue("timelapse/cube.mp4").duration ?: 0.0, 0.0)
        assertTrue("no video is downloaded by opening the card", r.routes.recordingVideoPaths.isEmpty())
        r.data.detached()
    }

    @Test fun `a list that cannot be read is Jarvis words and a second ask can work`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.recordingsAnswer = FeedResult.Unreachable
        r.data.visible(PrinterCards.RECORDINGS, true); runCurrent()
        assertNotNull(r.data.ui.value.recordings.error)
        r.routes.recordingsAnswer = FeedResult.Ok(com.edith.app.printer.feed.RecordingList(sshError = "Recordings are not set up."))
        r.data.loadRecordings(); runCurrent()
        assertNull(r.data.ui.value.recordings.error)
        assertEquals("Recordings are not set up.", r.data.ui.value.recordings.list?.sshError)
        r.data.detached()
    }

    @Test fun `Save downloads the one video and hands it to the phone under its own name`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.recordingsAnswer = FeedResult.Ok(com.edith.app.printer.feed.RecordingList(recordings = listOf(timelapse)))
        var name: String? = null
        var bytes: ByteArray? = null
        r.data.onRecordingReady = { n, b -> name = n; bytes = b; true }
        r.data.visible(PrinterCards.RECORDINGS, true); runCurrent()
        r.data.saveRecording("timelapse/cube.mp4"); runCurrent()
        assertEquals("cube.mp4", name)
        assertEquals(4, bytes?.size)
        assertEquals(listOf("timelapse/cube.mp4"), r.routes.recordingVideoPaths)
        assertEquals("cube.mp4", r.data.ui.value.recordings.saved)
        assertNull(r.data.ui.value.recordings.downloading)
        r.data.detached()
    }

    @Test fun `a frame set or an unknown path or a phone with nowhere to save downloads nothing`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.recordingsAnswer = FeedResult.Ok(com.edith.app.printer.feed.RecordingList(recordings = listOf(timelapse, frameSet)))
        r.data.visible(PrinterCards.RECORDINGS, true); runCurrent()
        r.data.onRecordingReady = { _, _ -> true }
        r.data.saveRecording("camera/jpeg/vase"); r.data.saveRecording("not/in/the/list.mp4"); runCurrent()
        r.data.onRecordingReady = null
        r.data.saveRecording("timelapse/cube.mp4"); runCurrent()
        assertTrue(r.routes.recordingVideoPaths.isEmpty())
        assertNotNull("the owner is told", r.data.ui.value.recordings.message)
        r.data.detached()
    }

    @Test fun `a failed download says so and the phone is not asked to save`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.recordingsAnswer = FeedResult.Ok(com.edith.app.printer.feed.RecordingList(recordings = listOf(timelapse)))
        r.routes.recordingVideoAnswer = { FeedResult.Unreachable }
        var asked = false
        r.data.onRecordingReady = { _, _ -> asked = true; true }
        r.data.visible(PrinterCards.RECORDINGS, true); runCurrent()
        r.data.saveRecording("timelapse/cube.mp4"); runCurrent()
        assertFalse(asked)
        assertNotNull(r.data.ui.value.recordings.message)
        assertNull(r.data.ui.value.recordings.saved)
        r.data.clearRecordingMessage()
        assertNull(r.data.ui.value.recordings.message)
        r.data.detached()
    }

    @Test fun `saving prices and intervals each send their own key`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.setTrackingAnswer = { FeedResult.Ok(upkeep) }
        r.data.saveCosts(PrinterCosts(rollPrice = 24.5)); runCurrent()
        r.data.saveIntervals(mapOf("nozzle" to 150.0)); runCurrent()
        assertEquals(listOf(TrackingRequest(costs = PrinterCosts(rollPrice = 24.5)), TrackingRequest(intervals = mapOf("nozzle" to 150.0))), r.routes.trackingRequests)
        assertEquals(2, r.data.ui.value.tracking.saved)
    }

    @Test fun `a refused change shows the reason and does not count as saved`() = runTest(UnconfinedTestDispatcher()) {
        val r = ready(rig())
        r.routes.trackingAnswer = FeedResult.Ok(upkeep)
        r.data.visible(PrinterCards.MAINTENANCE, true); runCurrent()
        r.routes.setTrackingAnswer = { FeedResult.Err(400, "BAD_REQUEST", "The roll price must be above 0 and at most 10000.", "") }
        r.data.saveCosts(PrinterCosts(rollPrice = 0.0)); runCurrent()
        assertNotNull(r.data.ui.value.tracking.error)
        assertEquals(0, r.data.ui.value.tracking.saved)
        assertFalse(r.data.ui.value.tracking.saving)
        assertNotNull("what was shown stays", r.data.ui.value.tracking.answer)
        r.data.clearTrackingError()
        assertNull(r.data.ui.value.tracking.error)
        r.data.detached()
    }
}
