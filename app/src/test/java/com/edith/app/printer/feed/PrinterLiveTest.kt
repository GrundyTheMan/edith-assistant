package com.edith.app.printer.feed

import com.edith.app.jarvis.FeedResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Home tab's printer Camera button: live video through Jarvis, and what it says when Jarvis cannot give it. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrinterLiveTest {
    private val video = PrinterCamera("video", "Camera")
    private val screen = PrinterCamera("screen", "Printer screen")

    private fun routes(cameras: List<PrinterCamera> = listOf(video, screen)) = FakePrinterRoutes().also {
        it.say(StateAnswer(rev = 1, epoch = 1, state = PrinterState(connection = Connections.READY, cameras = cameras)))
    }
    private fun live(r: FakePrinterRoutes) = PrinterLive(FakePrinterFeed(PrinterAccess.Ready(r, SharedPrinter(name = "AD5X"))))

    @Test fun `without a paired Jarvis or a shared printer the caller may fall back to the single picture`() = runTest {
        val none = PrinterLive(FakePrinterFeed(PrinterAccess.NoJarvis)).open() as PrinterLive.Opened.No
        val unshared = PrinterLive(FakePrinterFeed(PrinterAccess.NotShared)).open() as PrinterLive.Opened.No
        assertTrue(none.notShared); assertTrue(unshared.notShared)
    }

    @Test fun `a Jarvis that cannot be reached is said in words and does not fall back`() = runTest {
        val no = PrinterLive(FakePrinterFeed(PrinterAccess.Away("it is asleep"))).open() as PrinterLive.Opened.No
        assertFalse(no.notShared)
        assertTrue(no.why, "it is asleep" in no.why)
    }

    @Test fun `the webcam is shown first and the printer screen only when picked`() = runTest {
        val first = live(routes()).open() as PrinterLive.Opened.Ready
        assertEquals("video", first.chosen.id)
        assertEquals(2, first.cameras.size)
        val picked = live(routes()).open("screen") as PrinterLive.Opened.Ready
        assertEquals("screen", picked.chosen.id)
    }

    @Test fun `a printer with no camera says so`() = runTest {
        val no = live(routes(cameras = emptyList())).open() as PrinterLive.Opened.No
        assertTrue(no.why, "no camera" in no.why)
    }

    @Test fun `Jarvis not answering the state read is a reason and not a crash`() = runTest {
        val r = FakePrinterRoutes().also { it.fail(FeedResult.Unreachable) }
        val no = live(r).open() as PrinterLive.Opened.No
        assertTrue(no.why, no.why.isNotBlank())
    }

    @Test fun `every picture of the stream reaches the viewer and the stream is opened again when it ends`() = runTest {
        val r = routes().also { it.streamFrames = listOf(byteArrayOf(1), byteArrayOf(2)); it.streamEnd = FeedResult.Ok(Unit) }
        val opened = live(r).open() as PrinterLive.Opened.Ready
        val frames = mutableListOf<Int>()
        val job = launch { live(r).run(opened, opened.chosen, {}) { frames += it[0].toInt() } }
        advanceTimeBy(PrinterLive.REOPEN_MS + 50)
        job.cancel()
        assertEquals(listOf(1, 2, 1, 2), frames)
        assertEquals(listOf("video", "video"), r.streamIds)
        assertTrue("the stream was used, not the pictures", r.snapshotIds.isEmpty())
    }

    @Test fun `when Jarvis refuses the stream the one-a-second pictures are used`() = runTest {
        val r = routes()   // the fake refuses the stream by default
        r.snapshotAnswer = { FeedResult.Ok(byteArrayOf(7)) }
        val opened = live(r).open() as PrinterLive.Opened.Ready
        val frames = mutableListOf<Int>()
        val job = launch { live(r).run(opened, opened.chosen, {}) { frames += it[0].toInt() } }
        runCurrent()
        advanceTimeBy(PrinterLive.PICTURE_MS * 2)
        job.cancel()
        assertTrue(frames.size >= 2)
        assertEquals("the stream is asked once, then left alone for a while", 1, r.streamIds.size)
    }

    @Test fun `two misses in a row say the camera is offline and a picture says it is back`() = runTest {
        val r = routes()
        var answer: FeedResult<ByteArray> = FeedResult.Unreachable
        r.snapshotAnswer = { answer }
        val opened = live(r).open() as PrinterLive.Opened.Ready
        val offline = mutableListOf<Boolean>()
        val job = launch { live(r).run(opened, opened.chosen, { offline += it }) {} }
        runCurrent()
        advanceTimeBy(PrinterLive.PICTURE_MS + 50)
        assertEquals(listOf(true), offline)
        answer = FeedResult.Ok(byteArrayOf(1))
        advanceTimeBy(PrinterLive.PICTURE_MS)
        job.cancel()
        assertEquals(listOf(true, false), offline)
    }
}
